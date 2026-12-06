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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
 * Compact wrapping pill strip rendering populated Swim/T1/Bike/T2/Run splits across Workout Detail,
 * Standalone Race Cards, Linked Race Showcase Cards, and History & Trends (`REQ-REV-027.3`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TriathlonSplitsDisplayStrip(
    splits: TriathlonSplits,
    modifier: Modifier = Modifier
) {
    if (!splits.hasAnySplit()) return
    val pills = buildTriathlonSplitPills(splits)
    if (pills.isEmpty()) return

    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .testTag(TriathlonSplitsTestTags.DISPLAY_STRIP),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        pills.forEach { (key, text) ->
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .semantics(mergeDescendants = true) {}
                    .testTag(TriathlonSplitsTestTags.displayPill(key))
            ) {
                Text(
                    text = text,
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
    }
}

@Composable
private fun buildTriathlonSplitPills(splits: TriathlonSplits): List<Pair<String, String>> = buildList {
    splits.swimTimeMs?.takeIf { it > 0L }?.let { ms ->
        val label = stringResource(R.string.race_result_split_swim)
        add("swim" to "$label ${RaceResultFormatting.formatOfficialTime(ms)}")
    }
    splits.t1TimeMs?.takeIf { it > 0L }?.let { ms ->
        val label = stringResource(R.string.race_result_split_t1)
        add("t1" to "$label ${RaceResultFormatting.formatOfficialTime(ms)}")
    }
    splits.bikeTimeMs?.takeIf { it > 0L }?.let { ms ->
        val label = stringResource(R.string.race_result_split_bike)
        add("bike" to "$label ${RaceResultFormatting.formatOfficialTime(ms)}")
    }
    splits.t2TimeMs?.takeIf { it > 0L }?.let { ms ->
        val label = stringResource(R.string.race_result_split_t2)
        add("t2" to "$label ${RaceResultFormatting.formatOfficialTime(ms)}")
    }
    splits.runTimeMs?.takeIf { it > 0L }?.let { ms ->
        val label = stringResource(R.string.race_result_split_run)
        add("run" to "$label ${RaceResultFormatting.formatOfficialTime(ms)}")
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
