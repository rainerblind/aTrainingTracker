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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.hrv.HrvContextTagCodec
import com.atrainingtracker.trainingtracker.database.hrv.ParsedHrvContextTag
import com.atrainingtracker.trainingtracker.database.hrv.StructuredHrvTagDetails
import com.atrainingtracker.trainingtracker.settings.SleepInputMode
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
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
                formatHealthTag(
                    baseLabel = context.getString(R.string.morning_hrv_tag_sick),
                    severity = tag.severity,
                    context = context
                )
            tag.key.equals(HrvContextTagCodec.TAG_INJURED, ignoreCase = true) ->
                formatHealthTag(
                    baseLabel = context.getString(R.string.morning_hrv_tag_injured),
                    severity = tag.severity,
                    context = context
                )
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

    private fun formatHealthTag(baseLabel: String, severity: Int?, context: Context): String =
        if (severity != null) {
            val severityLabel = context.getString(hrvTagSeverityLabelRes(severity))
            context.getString(R.string.morning_hrv_tag_with_severity, baseLabel, severityLabel)
        } else {
            baseLabel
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
 * Shared UI state model driving [MorningWellnessInputFields] across both [MorningWellnessInputCard]
 * and Athlete Profile HRV History editing (`REQ-HRV-040`, `REQ-HRV-041`, `coding_standards.md §1.1`).
 */
internal data class MorningWellnessInputState(
    val enableSleepDurationAndQuality: Boolean,
    val sleepInputMode: SleepInputMode,
    val sleepDurationMinutes: Int,
    val sleepBedtimeMinutes: Int,
    val sleepWakeMinutes: Int,
    val sleepQuality1To5: Int,
    val enableMorningEnergy: Boolean,
    val morningEnergy1To5: Int,
    val enableMuscleSoreness: Boolean,
    val muscleFeel1To5: Int,
    val enableContextTags: Boolean,
    val selectedContextTags: Set<String>,
    val effectiveAlcoholPortions: Int,
    val effectiveInjuredDetails: StructuredHrvTagDetails = StructuredHrvTagDetails(),
    val effectiveSickDetails: StructuredHrvTagDetails = StructuredHrvTagDetails()
)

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
    onMuscleFeelChange: (Int) -> Unit,
    onToggleContextTag: (String) -> Unit,
    onAlcoholPortionsChange: (Int) -> Unit = {},
    onSleepBedtimeChange: (Int) -> Unit = {},
    onSleepWakeChange: (Int) -> Unit = {},
    modifier: Modifier = Modifier,
    onStructuredTagDetailsChange: (String, StructuredHrvTagDetails) -> Unit = { _, _ -> }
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
            MorningWellnessInputFields(
                state = MorningWellnessInputState(
                    enableSleepDurationAndQuality = uiState.enableSleepDurationAndQuality,
                    sleepInputMode = uiState.sleepInputMode,
                    sleepDurationMinutes = uiState.sleepDurationMinutes,
                    sleepBedtimeMinutes = uiState.sleepBedtimeMinutes,
                    sleepWakeMinutes = uiState.sleepWakeMinutes,
                    sleepQuality1To5 = uiState.sleepQuality1To5,
                    enableMorningEnergy = uiState.enableMorningEnergy,
                    morningEnergy1To5 = uiState.morningEnergy1To5,
                    enableMuscleSoreness = uiState.enableMuscleSoreness,
                    muscleFeel1To5 = uiState.muscleFeel1To5,
                    enableContextTags = uiState.enableContextTags,
                    selectedContextTags = uiState.selectedContextTags,
                    effectiveAlcoholPortions = uiState.effectiveAlcoholPortions
                        ?: HrvContextTagCodec.DEFAULT_ALCOHOL_PORTIONS,
                    effectiveInjuredDetails = uiState.effectiveInjuredDetails ?: StructuredHrvTagDetails(),
                    effectiveSickDetails = uiState.effectiveSickDetails ?: StructuredHrvTagDetails()
                ),
                onSleepDurationChange = onSleepDurationChange,
                onSleepQualityChange = onSleepQualityChange,
                onMorningEnergyChange = onMorningEnergyChange,
                onMuscleFeelChange = onMuscleFeelChange,
                onToggleContextTag = onToggleContextTag,
                onAlcoholPortionsChange = onAlcoholPortionsChange,
                onSleepBedtimeChange = onSleepBedtimeChange,
                onSleepWakeChange = onSleepWakeChange,
                onStructuredTagDetailsChange = onStructuredTagDetailsChange
            )
        }
    }
}

/**
 * Reusable interactive subjective sleep & morning wellness controls respecting active
 * `TuningPreferencesDataStore` sub-toggles and `SleepInputMode` (`REQ-HRV-040`, `REQ-HRV-041`).
 */
@Composable
internal fun MorningWellnessInputFields(
    state: MorningWellnessInputState,
    onSleepDurationChange: (Int) -> Unit,
    onSleepQualityChange: (Int) -> Unit,
    onMorningEnergyChange: (Int) -> Unit,
    onMuscleFeelChange: (Int) -> Unit,
    onToggleContextTag: (String) -> Unit,
    onAlcoholPortionsChange: (Int) -> Unit = {},
    onSleepBedtimeChange: (Int) -> Unit = {},
    onSleepWakeChange: (Int) -> Unit = {},
    onStructuredTagDetailsChange: (String, StructuredHrvTagDetails) -> Unit = { _, _ -> }
) {
    val hasAnyDimensionEnabled = state.enableSleepDurationAndQuality ||
        state.enableMorningEnergy ||
        state.enableMuscleSoreness ||
        state.enableContextTags
    if (!hasAnyDimensionEnabled) {
        Text(
            text = stringResource(R.string.morning_hrv_wellness_empty_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("morning_hrv_wellness_empty_hint")
        )
    }
    if (state.enableSleepDurationAndQuality) {
        MorningSleepInputBlock(
            sleepInputMode = state.sleepInputMode,
            sleepDurationMinutes = state.sleepDurationMinutes,
            sleepBedtimeMinutes = state.sleepBedtimeMinutes,
            sleepWakeMinutes = state.sleepWakeMinutes,
            onSleepDurationChange = onSleepDurationChange,
            onSleepBedtimeChange = onSleepBedtimeChange,
            onSleepWakeChange = onSleepWakeChange
        )
    }
    MorningWellnessRatingsBlock(
        state = state,
        onSleepQualityChange = onSleepQualityChange,
        onMorningEnergyChange = onMorningEnergyChange,
        onMuscleFeelChange = onMuscleFeelChange
    )
    if (state.enableContextTags) {
        MorningContextTagsSection(
            selectedContextTags = state.selectedContextTags,
            effectivePortions = state.effectiveAlcoholPortions,
            effectiveInjuredDetails = state.effectiveInjuredDetails,
            effectiveSickDetails = state.effectiveSickDetails,
            onToggleContextTag = onToggleContextTag,
            onAlcoholPortionsChange = onAlcoholPortionsChange,
            onStructuredTagDetailsChange = onStructuredTagDetailsChange
        )
    }
}

@Composable
private fun MorningWellnessRatingsBlock(
    state: MorningWellnessInputState,
    onSleepQualityChange: (Int) -> Unit,
    onMorningEnergyChange: (Int) -> Unit,
    onMuscleFeelChange: (Int) -> Unit
) {
    if (state.enableSleepDurationAndQuality) {
        MorningRatingSegmentedRow(
            label = stringResource(R.string.morning_hrv_sleep_quality_label, state.sleepQuality1To5),
            selectedScore = state.sleepQuality1To5,
            onScoreSelected = onSleepQualityChange,
            tagPrefix = "morning_hrv_sleep_quality",
            lowLabel = stringResource(R.string.morning_hrv_sleep_quality_low),
            highLabel = stringResource(R.string.morning_hrv_sleep_quality_high)
        )
    }
    if (state.enableMorningEnergy) {
        MorningRatingSegmentedRow(
            label = stringResource(R.string.morning_hrv_morning_energy_label, state.morningEnergy1To5),
            selectedScore = state.morningEnergy1To5,
            onScoreSelected = onMorningEnergyChange,
            tagPrefix = "morning_hrv_morning_energy",
            lowLabel = stringResource(R.string.morning_hrv_morning_energy_low),
            highLabel = stringResource(R.string.morning_hrv_morning_energy_high)
        )
    }
    if (state.enableMuscleSoreness) {
        MorningRatingSegmentedRow(
            label = stringResource(R.string.morning_hrv_muscle_soreness_label, state.muscleFeel1To5),
            selectedScore = state.muscleFeel1To5,
            onScoreSelected = onMuscleFeelChange,
            tagPrefix = "morning_hrv_muscle_soreness",
            lowLabel = stringResource(R.string.morning_hrv_muscle_feel_low),
            highLabel = stringResource(R.string.morning_hrv_muscle_feel_high)
        )
    }
}

@Composable
private fun MorningSleepInputBlock(
    sleepInputMode: SleepInputMode,
    sleepDurationMinutes: Int,
    sleepBedtimeMinutes: Int,
    sleepWakeMinutes: Int,
    onSleepDurationChange: (Int) -> Unit,
    onSleepBedtimeChange: (Int) -> Unit,
    onSleepWakeChange: (Int) -> Unit
) {
    if (sleepInputMode == SleepInputMode.BEDTIME_AND_WAKE) {
        SleepBedtimeWakeInputSection(
            bedtimeMinutes = sleepBedtimeMinutes,
            wakeMinutes = sleepWakeMinutes,
            durationMinutes = sleepDurationMinutes,
            onBedtimeChange = onSleepBedtimeChange,
            onWakeChange = onSleepWakeChange
        )
    } else {
        val minMin = SleepScheduleMath.SLIDER_MIN_MINUTES
        val maxMin = SleepScheduleMath.SLIDER_MAX_MINUTES
        val clampedDurationMin = sleepDurationMinutes.coerceIn(minMin, maxMin)
        val locale = LocalConfiguration.current.safePrimaryLocale()
        val durationText = SleepScheduleMath.formatDuration(clampedDurationMin, locale)
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.testTag("morning_hrv_sleep_slider_section")
        ) {
            Text(
                text = stringResource(R.string.morning_hrv_sleep_duration_label, durationText),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.testTag("morning_hrv_sleep_duration_header")
            )
            Slider(
                value = clampedDurationMin.toFloat(),
                onValueChange = { onSleepDurationChange(it.toInt()) },
                valueRange = minMin.toFloat()..maxMin.toFloat(),
                steps = 35,
                modifier = Modifier.testTag("morning_hrv_sleep_duration_slider")
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
private const val RATING_SCALE_MAX = 5

@Composable
private fun MorningRatingSegmentedRow(
    label: String,
    selectedScore: Int,
    onScoreSelected: (Int) -> Unit,
    tagPrefix: String,
    lowLabel: String,
    highLabel: String
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.testTag("${tagPrefix}_section")
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
        ) {
            (1..RATING_SCALE_MAX).forEachIndexed { index, score ->
                val isSelected = selectedScore == score
                SegmentedButton(
                    selected = isSelected,
                    onClick = { onScoreSelected(score) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = RATING_SCALE_MAX),
                    icon = {},
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("${tagPrefix}_$score")
                ) {
                    Text(
                        text = "$score",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        MorningRatingAnchorsRow(
            lowLabel = lowLabel,
            highLabel = highLabel,
            tagPrefix = tagPrefix
        )
    }
}

@Composable
private fun MorningRatingAnchorsRow(
    lowLabel: String,
    highLabel: String,
    tagPrefix: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp)
            .testTag("${tagPrefix}_anchors"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = lowLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Start,
            modifier = Modifier
                .weight(1f, fill = false)
                .padding(end = 8.dp)
                .testTag("${tagPrefix}_anchor_low")
        )
        Text(
            text = highLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.testTag("${tagPrefix}_anchor_high")
        )
    }
}

@Composable
private fun MorningContextTagsSection(
    selectedContextTags: Set<String>,
    effectivePortions: Int,
    effectiveInjuredDetails: StructuredHrvTagDetails,
    effectiveSickDetails: StructuredHrvTagDetails,
    onToggleContextTag: (String) -> Unit,
    onAlcoholPortionsChange: (Int) -> Unit,
    onStructuredTagDetailsChange: (String, StructuredHrvTagDetails) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.morning_hrv_context_tags_label),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        MorningContextTagsChipRow(
            selectedContextTags = selectedContextTags,
            effectivePortions = effectivePortions,
            effectiveInjuredDetails = effectiveInjuredDetails,
            effectiveSickDetails = effectiveSickDetails,
            onToggleContextTag = onToggleContextTag
        )
        AnimatedVisibility(visible = HrvContextTagCodec.TAG_INJURED in selectedContextTags) {
            StructuredContextTagDetailPanel(
                tagKey = HrvContextTagCodec.TAG_INJURED,
                details = effectiveInjuredDetails,
                onDetailsChange = { updated ->
                    onStructuredTagDetailsChange(HrvContextTagCodec.TAG_INJURED, updated)
                }
            )
        }
        AnimatedVisibility(visible = HrvContextTagCodec.TAG_SICK in selectedContextTags) {
            StructuredContextTagDetailPanel(
                tagKey = HrvContextTagCodec.TAG_SICK,
                details = effectiveSickDetails,
                onDetailsChange = { updated ->
                    onStructuredTagDetailsChange(HrvContextTagCodec.TAG_SICK, updated)
                }
            )
        }
        AnimatedVisibility(visible = HrvContextTagCodec.TAG_ALCOHOL in selectedContextTags) {
            AlcoholPortionSelector(
                selectedPortions = effectivePortions,
                onSelectPortions = onAlcoholPortionsChange
            )
        }
    }
}

@Composable
private fun MorningContextTagsChipRow(
    selectedContextTags: Set<String>,
    effectivePortions: Int,
    effectiveInjuredDetails: StructuredHrvTagDetails,
    effectiveSickDetails: StructuredHrvTagDetails,
    onToggleContextTag: (String) -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("morning_hrv_context_tags_flow_row")
    ) {
        val tags = listOf(
            HrvContextTagCodec.TAG_SICK to R.string.morning_hrv_tag_sick,
            HrvContextTagCodec.TAG_INJURED to R.string.morning_hrv_tag_injured,
            HrvContextTagCodec.TAG_ALCOHOL to R.string.morning_hrv_tag_alcohol,
            HrvContextTagCodec.TAG_TRAVEL to R.string.morning_hrv_tag_travel,
            HrvContextTagCodec.TAG_REST to R.string.morning_hrv_tag_rest
        )
        for ((tagKey, strRes) in tags) {
            val isSelected = selectedContextTags.contains(tagKey)
            val labelText = resolveContextChipLabel(
                tagKey = tagKey,
                baseStrRes = strRes,
                isSelected = isSelected,
                effectivePortions = effectivePortions,
                effectiveInjuredDetails = effectiveInjuredDetails,
                effectiveSickDetails = effectiveSickDetails
            )
            FilterChip(
                selected = isSelected,
                onClick = { onToggleContextTag(tagKey) },
                label = {
                    Text(
                        text = labelText,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                modifier = Modifier.testTag("morning_hrv_context_tag_$tagKey")
            )
        }
    }
}

@Composable
private fun resolveContextChipLabel(
    tagKey: String,
    baseStrRes: Int,
    isSelected: Boolean,
    effectivePortions: Int,
    effectiveInjuredDetails: StructuredHrvTagDetails,
    effectiveSickDetails: StructuredHrvTagDetails
): String = when {
    tagKey == HrvContextTagCodec.TAG_ALCOHOL && isSelected ->
        stringResource(
            R.string.morning_hrv_tag_alcohol_with_portions,
            HrvContextTagCodec.formatPortionValue(effectivePortions)
        )
    tagKey == HrvContextTagCodec.TAG_INJURED && isSelected ->
        stringResource(
            R.string.morning_hrv_tag_with_severity,
            stringResource(baseStrRes),
            stringResource(hrvTagSeverityLabelRes(effectiveInjuredDetails.normalizedSeverity))
        )
    tagKey == HrvContextTagCodec.TAG_SICK && isSelected ->
        stringResource(
            R.string.morning_hrv_tag_with_severity,
            stringResource(baseStrRes),
            stringResource(hrvTagSeverityLabelRes(effectiveSickDetails.normalizedSeverity))
        )
    else -> stringResource(baseStrRes)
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
                .heightIn(min = 48.dp)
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
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("morning_hrv_alcohol_portion_$option")
                ) {
                    Text(
                        text = HrvContextTagCodec.formatPortionValue(option),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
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
            onMuscleFeelChange = {},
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
            onMuscleFeelChange = {},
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
