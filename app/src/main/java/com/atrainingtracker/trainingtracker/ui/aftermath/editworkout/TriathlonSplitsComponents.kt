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

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.MyUnits

/**
 * Collapsible Material 3 section for entering optional Triathlon leg and transition splits
 * (`Swim -> T1 -> Bike -> T2 -> Run`) reused by both `OfficialRaceResultFormCard` and
 * `ManualRaceEntrySheet` (`REQ-REV-027.2`, `ATT-10032`).
 */
@Composable
fun TriathlonSplitsEditorSection(
    splitsForm: TriathlonSplitsFormState,
    units: MyUnits,
    errors: TriathlonSplitsValidationErrors,
    showValidation: Boolean,
    onSplitsChange: (TriathlonSplitsFormState) -> Unit,
    onApplySumToOfficialTime: () -> Unit,
    modifier: Modifier = Modifier,
    initiallyExpanded: Boolean = true
) {
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    val swimUnit = RaceResultFormatting.swimDistanceUnitLabel(units)
    val roadUnit = RaceResultFormatting.distanceUnitLabel(units)
    val populatedCount = splitsForm.populatedFieldCount()
    val summedMs = splitsForm.sumValidSplitTimesMs()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(TriathlonSplitsTestTags.SPLITS_SECTION),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TriathlonSplitsCollapsibleHeader(
                expanded = expanded,
                populatedCount = populatedCount,
                onToggle = { expanded = !expanded }
            )
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                TriathlonSplitsEditorFields(
                    splitsForm = splitsForm,
                    swimUnit = swimUnit,
                    roadUnit = roadUnit,
                    errors = errors,
                    showValidation = showValidation,
                    summedMs = summedMs,
                    onSplitsChange = onSplitsChange,
                    onApplySumToOfficialTime = onApplySumToOfficialTime
                )
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun TriathlonSplitsEditorFields(
    splitsForm: TriathlonSplitsFormState,
    swimUnit: String,
    roadUnit: String,
    errors: TriathlonSplitsValidationErrors,
    showValidation: Boolean,
    summedMs: Long?,
    onSplitsChange: (TriathlonSplitsFormState) -> Unit,
    onApplySumToOfficialTime: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TriathlonSwimAndT1Fields(splitsForm, swimUnit, errors, showValidation, onSplitsChange)
        TriathlonBikeT2AndRunFields(splitsForm, roadUnit, errors, showValidation, onSplitsChange)
        summedMs?.let { totalMs -> TriathlonSumSplitsButton(totalMs, onApplySumToOfficialTime) }
    }
}

@Composable
private fun TriathlonSwimAndT1Fields(
    s: TriathlonSplitsFormState,
    swimUnit: String,
    e: TriathlonSplitsValidationErrors,
    show: Boolean,
    onChange: (TriathlonSplitsFormState) -> Unit
) {
    TriathlonLegPairRow(
        stringResource(R.string.race_result_split_swim), s.swimTimeText, { onChange(s.copy(swimTimeText = it)) },
        show && e.swimTimeErrorRes != null, e.swimTimeErrorRes, TriathlonSplitsTestTags.SWIM_TIME_FIELD,
        s.swimDistanceText, { onChange(s.copy(swimDistanceText = it)) }, swimUnit,
        show && e.swimDistanceErrorRes != null, e.swimDistanceErrorRes, TriathlonSplitsTestTags.SWIM_DISTANCE_FIELD
    )
    TriathlonTransitionTimeField(
        stringResource(R.string.race_result_split_t1), s.t1TimeText, { onChange(s.copy(t1TimeText = it)) },
        show && e.t1TimeErrorRes != null, e.t1TimeErrorRes, TriathlonSplitsTestTags.T1_TIME_FIELD
    )
}

@Composable
private fun TriathlonBikeT2AndRunFields(
    s: TriathlonSplitsFormState,
    roadUnit: String,
    e: TriathlonSplitsValidationErrors,
    show: Boolean,
    onChange: (TriathlonSplitsFormState) -> Unit
) {
    TriathlonLegPairRow(
        stringResource(R.string.race_result_split_bike), s.bikeTimeText, { onChange(s.copy(bikeTimeText = it)) },
        show && e.bikeTimeErrorRes != null, e.bikeTimeErrorRes, TriathlonSplitsTestTags.BIKE_TIME_FIELD,
        s.bikeDistanceText, { onChange(s.copy(bikeDistanceText = it)) }, roadUnit,
        show && e.bikeDistanceErrorRes != null, e.bikeDistanceErrorRes, TriathlonSplitsTestTags.BIKE_DISTANCE_FIELD
    )
    TriathlonTransitionTimeField(
        stringResource(R.string.race_result_split_t2), s.t2TimeText, { onChange(s.copy(t2TimeText = it)) },
        show && e.t2TimeErrorRes != null, e.t2TimeErrorRes, TriathlonSplitsTestTags.T2_TIME_FIELD
    )
    TriathlonLegPairRow(
        stringResource(R.string.race_result_split_run), s.runTimeText, { onChange(s.copy(runTimeText = it)) },
        show && e.runTimeErrorRes != null, e.runTimeErrorRes, TriathlonSplitsTestTags.RUN_TIME_FIELD,
        s.runDistanceText, { onChange(s.copy(runDistanceText = it)) }, roadUnit,
        show && e.runDistanceErrorRes != null, e.runDistanceErrorRes, TriathlonSplitsTestTags.RUN_DISTANCE_FIELD
    )
}

@Composable
private fun TriathlonSumSplitsButton(totalMs: Long, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        modifier = Modifier.fillMaxWidth().testTag(TriathlonSplitsTestTags.SUM_SPLITS_BUTTON)
    ) {
        Icon(imageVector = Icons.Default.Calculate, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = stringResource(
                R.string.race_result_sum_splits_action,
                RaceResultFormatting.formatOfficialTime(totalMs)
            ),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TriathlonSplitsCollapsibleHeader(
    expanded: Boolean,
    populatedCount: Int,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().testTag(TriathlonSplitsTestTags.SPLITS_HEADER).clickable(onClick = onToggle),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.race_result_triathlon_splits_title),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!expanded && populatedCount > 0) {
                Text(
                    text = stringResource(R.string.race_result_triathlon_splits_count, populatedCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun TriathlonLegPairRow(
    legLabel: String,
    timeValue: String,
    onTimeChange: (String) -> Unit,
    timeError: Boolean,
    @StringRes timeErrorRes: Int?,
    timeTag: String,
    distanceValue: String,
    onDistanceChange: (String) -> Unit,
    distanceUnit: String,
    distanceError: Boolean,
    @StringRes distanceErrorRes: Int?,
    distanceTag: String
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = legLabel,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = timeValue,
                onValueChange = onTimeChange,
                label = {
                    Text(
                        stringResource(R.string.race_result_split_time_label),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                placeholder = { Text(stringResource(R.string.race_result_official_time_placeholder)) },
                singleLine = true,
                isError = timeError,
                supportingText = splitFieldSupportingError(timeError, timeErrorRes),
                modifier = Modifier.weight(1f).testTag(timeTag)
            )
            OutlinedTextField(
                value = distanceValue,
                onValueChange = onDistanceChange,
                label = {
                    Text(
                        stringResource(R.string.race_result_official_distance_label, distanceUnit),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                singleLine = true,
                isError = distanceError,
                supportingText = splitFieldSupportingError(distanceError, distanceErrorRes),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f).testTag(distanceTag)
            )
        }
    }
}

@Composable
private fun TriathlonTransitionTimeField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    isError: Boolean,
    @StringRes errorRes: Int?,
    testTag: String
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        placeholder = { Text(stringResource(R.string.race_result_official_time_placeholder)) },
        singleLine = true,
        isError = isError,
        supportingText = splitFieldSupportingError(isError, errorRes),
        modifier = Modifier.fillMaxWidth().testTag(testTag)
    )
}

private fun splitFieldSupportingError(
    show: Boolean,
    @StringRes errorRes: Int?
): (@Composable () -> Unit)? = if (show && errorRes != null) {
    { Text(stringResource(errorRes)) }
} else {
    null
}
