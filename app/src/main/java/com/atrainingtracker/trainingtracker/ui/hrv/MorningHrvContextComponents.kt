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

package com.atrainingtracker.trainingtracker.ui.hrv

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.hrv.HrvContextTagCodec
import com.atrainingtracker.trainingtracker.database.hrv.ParsedHrvContextTag
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Shared localized formatter for morning HRV readiness context tags (`REQ-HRV-054`).
 *
 * Maps canonical tag keys (`Sick`, `Alcohol`, `Travel`, `Rest`) to localized string resources,
 * appends quantified alcohol portion readouts (e.g. `Alcohol (2)`, `Alkohol (4+)`), and cleanly
 * preserves legacy plain `"Alcohol"` and custom historical tag names.
 */
object HrvContextTagFormatter {

    /**
     * Formats a single [ParsedHrvContextTag] using localized resources from [context].
     */
    fun formatTag(tag: ParsedHrvContextTag, context: Context): String {
        val formattedCount = tag.formattedCount
        return when {
            tag.key.equals(HrvContextTagCodec.TAG_SICK, ignoreCase = true) ->
                context.getString(R.string.morning_hrv_tag_sick)
            tag.key.equals(HrvContextTagCodec.TAG_ALCOHOL, ignoreCase = true) -> {
                if (formattedCount != null) {
                    context.getString(R.string.morning_hrv_tag_alcohol_with_portions, formattedCount)
                } else {
                    context.getString(R.string.morning_hrv_tag_alcohol)
                }
            }
            tag.key.equals(HrvContextTagCodec.TAG_TRAVEL, ignoreCase = true) ->
                context.getString(R.string.morning_hrv_tag_travel)
            tag.key.equals(HrvContextTagCodec.TAG_REST, ignoreCase = true) ->
                context.getString(R.string.morning_hrv_tag_rest)
            formattedCount != null -> "${tag.key} ($formattedCount)"
            else -> tag.key
        }
    }

    /**
     * Formats a comma-separated `contextTags` persistence string into a localized summary string
     * (e.g. `"Alkohol (2), Reise"`), or returns `null` when no valid tags are present.
     */
    fun formatSummary(rawContextTags: String?, context: Context): String? {
        val parsed = HrvContextTagCodec.parse(rawContextTags)
        if (parsed.isEmpty()) return null
        return parsed.joinToString(", ") { formatTag(it, context) }
    }
}

/**
 * Compact wrapping badge row rendering localized morning readiness context tags — including
 * alcohol portion counts when recorded — for HRV history entries and result summaries (`REQ-HRV-054`).
 */
@Composable
fun HrvContextTagBadgesRow(
    contextTags: String?,
    modifier: Modifier = Modifier
) {
    val parsedTags = HrvContextTagCodec.parse(contextTags)
    if (parsedTags.isEmpty()) return

    val context = LocalContext.current
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        parsedTags.forEach { tag ->
            val label = HrvContextTagFormatter.formatTag(tag, context)
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
    }
}

/**
 * Interactive subjective sleep and morning wellness input card (`REQ-HRV-038`, `REQ-HRV-040`,
 * `REQ-HRV-041`, `REQ-HRV-054`), extracted from `MorningHrvCheckScreen.kt` to keep the host
 * screen modular and well under the monolith ceiling.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MorningWellnessInputCard(
    uiState: MorningHrvUiState,
    onSleepDurationChange: (Int) -> Unit,
    onSleepQualityChange: (Int) -> Unit,
    onMorningEnergyChange: (Int) -> Unit,
    onMuscleSorenessChange: (Int) -> Unit,
    onToggleContextTag: (String) -> Unit,
    onAlcoholPortionsChange: (Int) -> Unit = {},
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = stringResource(R.string.morning_hrv_wellness_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            val hasAnyDimensionEnabled = uiState.enableSleepDurationAndQuality ||
                uiState.enableMorningEnergy ||
                uiState.enableMuscleSoreness ||
                uiState.enableContextTags
            if (!hasAnyDimensionEnabled) {
                Text(
                    text = stringResource(R.string.morning_hrv_wellness_empty_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("morning_hrv_wellness_empty_hint")
                )
            }

            // Sleep Duration & Quality
            if (uiState.enableSleepDurationAndQuality) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val hours = uiState.sleepDurationMinutes / 60
                    val mins = uiState.sleepDurationMinutes % 60
                    val locale = LocalConfiguration.current.locales[0]
                    val durationText = String.format(locale, "%dh %02dm", hours, mins)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.morning_hrv_sleep_duration_label, durationText),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Slider(
                        value = uiState.sleepDurationMinutes.toFloat(),
                        onValueChange = { onSleepDurationChange(it.toInt()) },
                        valueRange = 180f..720f,
                        steps = 35
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.morning_hrv_sleep_quality_label, uiState.sleepQuality1To5),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        (1..5).forEachIndexed { index, score ->
                            SegmentedButton(
                                selected = uiState.sleepQuality1To5 == score,
                                onClick = { onSleepQualityChange(score) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = 5)
                            ) {
                                Text("$score")
                            }
                        }
                    }
                }
            }

            // Morning Energy / Feel
            if (uiState.enableMorningEnergy) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.morning_hrv_morning_energy_label, uiState.morningEnergy1To5),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        (1..5).forEachIndexed { index, score ->
                            SegmentedButton(
                                selected = uiState.morningEnergy1To5 == score,
                                onClick = { onMorningEnergyChange(score) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = 5)
                            ) {
                                Text("$score")
                            }
                        }
                    }
                }
            }

            // Muscle Soreness (optional)
            if (uiState.enableMuscleSoreness) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.morning_hrv_muscle_soreness_label, uiState.muscleSoreness1To5),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        (1..5).forEachIndexed { index, score ->
                            SegmentedButton(
                                selected = uiState.muscleSoreness1To5 == score,
                                onClick = { onMuscleSorenessChange(score) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = 5)
                            ) {
                                Text("$score")
                            }
                        }
                    }
                }
            }

            // Context Tags (optional) + progressive inline Alcohol portion selector (REQ-HRV-054)
            if (uiState.enableContextTags) {
                val isAlcoholSelected = HrvContextTagCodec.TAG_ALCOHOL in uiState.selectedContextTags
                val effectivePortions = uiState.effectiveAlcoholPortions ?: HrvContextTagCodec.DEFAULT_ALCOHOL_PORTIONS

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.morning_hrv_context_tags_label),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("morning_hrv_context_tags_flow_row")
                    ) {
                        val tags = listOf(
                            HrvContextTagCodec.TAG_SICK to R.string.morning_hrv_tag_sick,
                            HrvContextTagCodec.TAG_ALCOHOL to R.string.morning_hrv_tag_alcohol,
                            HrvContextTagCodec.TAG_TRAVEL to R.string.morning_hrv_tag_travel,
                            HrvContextTagCodec.TAG_REST to R.string.morning_hrv_tag_rest
                        )
                        for ((tagKey, strRes) in tags) {
                            val isSelected = uiState.selectedContextTags.contains(tagKey)
                            val labelText = if (tagKey == HrvContextTagCodec.TAG_ALCOHOL && isSelected) {
                                stringResource(
                                    R.string.morning_hrv_tag_alcohol_with_portions,
                                    HrvContextTagCodec.formatPortionValue(effectivePortions)
                                )
                            } else {
                                stringResource(strRes)
                            }
                            FilterChip(
                                selected = isSelected,
                                onClick = { onToggleContextTag(tagKey) },
                                label = {
                                    Text(
                                        text = labelText,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                },
                                modifier = Modifier.testTag("morning_hrv_context_tag_$tagKey")
                            )
                        }
                    }

                    AnimatedVisibility(visible = isAlcoholSelected) {
                        AlcoholPortionSelector(
                            selectedPortions = effectivePortions,
                            onSelectPortions = onAlcoholPortionsChange
                        )
                    }
                }
            }
        }
    }
}

/**
 * Compact inline Material 3 `SingleChoiceSegmentedButtonRow` (`1 / 2 / 3 / 4+`) revealed strictly
 * when the `Alcohol` context tag is selected (`REQ-HRV-054`, `design_guidelines.md §1.4`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AlcoholPortionSelector(
    selectedPortions: Int,
    onSelectPortions: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .testTag("morning_hrv_alcohol_portions_container")
    ) {
        Text(
            text = stringResource(R.string.morning_hrv_alcohol_portions_label),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("morning_hrv_alcohol_portions_label")
        )
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .testTag("morning_hrv_alcohol_portions_selector")
        ) {
            val options = HrvContextTagCodec.ALCOHOL_PORTION_OPTIONS
            options.forEachIndexed { index, option ->
                val isSelected = selectedPortions == option
                SegmentedButton(
                    selected = isSelected,
                    onClick = { onSelectPortions(option) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    icon = {},
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.testTag("morning_hrv_alcohol_portion_$option")
                ) {
                    Text(
                        text = HrvContextTagCodec.formatPortionValue(option),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Preview(name = "Wellness Alcohol Portions - Light", showBackground = true)
@Composable
private fun MorningWellnessAlcoholPortionsPreviewLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        MorningWellnessInputCard(
            uiState = MorningHrvUiState(
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true,
                enableMuscleSoreness = true,
                enableContextTags = true,
                selectedContextTags = setOf(HrvContextTagCodec.TAG_ALCOHOL, HrvContextTagCodec.TAG_TRAVEL),
                alcoholPortions = 2
            ),
            onSleepDurationChange = {},
            onSleepQualityChange = {},
            onMorningEnergyChange = {},
            onMuscleSorenessChange = {},
            onToggleContextTag = {},
            onAlcoholPortionsChange = {}
        )
    }
}

@Preview(name = "Wellness Alcohol Portions - Dark", showBackground = true)
@Composable
private fun MorningWellnessAlcoholPortionsPreviewDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        MorningWellnessInputCard(
            uiState = MorningHrvUiState(
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = false,
                enableMorningEnergy = false,
                enableMuscleSoreness = false,
                enableContextTags = true,
                selectedContextTags = setOf(HrvContextTagCodec.TAG_ALCOHOL),
                alcoholPortions = 4
            ),
            onSleepDurationChange = {},
            onSleepQualityChange = {},
            onMorningEnergyChange = {},
            onMuscleSorenessChange = {},
            onToggleContextTag = {},
            onAlcoholPortionsChange = {}
        )
    }
}

@Preview(name = "Wellness Alcohol Portions - AMOLED", showBackground = true)
@Composable
private fun MorningWellnessAlcoholPortionsPreviewAmoled() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HrvContextTagBadgesRow(contextTags = "Alcohol:2,Travel")
                HrvContextTagBadgesRow(contextTags = "Alcohol,Rest")
            }
        }
    }
}
