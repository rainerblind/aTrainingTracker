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

package com.atrainingtracker.trainingtracker.ui.aftermath.editworkout

import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Deterministic semantics test tags for [OfficialRaceResultFormCard] (`REQ-WKO-040`, `ATT-9026`).
 */
object OfficialRaceResultFormTestTags {
    const val CARD = "official_race_result_form_card"
    const val USE_TRACKED_BUTTON = "official_race_result_use_tracked_button"
    const val CLEAR_BUTTON = "official_race_result_clear_button"
    const val DISTANCE_FIELD = "official_race_result_distance_field"
    const val TIME_FIELD = "official_race_result_time_field"
    const val PLACE_OVERALL_FIELD = "official_race_result_place_overall_field"
    const val TOTAL_FINISHERS_FIELD = "official_race_result_total_finishers_field"
    const val AGE_GROUP_FIELD = "official_race_result_age_group_field"
    const val PLACE_AG_FIELD = "official_race_result_place_ag_field"
    const val TOTAL_AG_FIELD = "official_race_result_total_ag_field"
    const val PLACE_GENDER_FIELD = "official_race_result_place_gender_field"
    const val TOTAL_GENDER_FIELD = "official_race_result_total_gender_field"
    const val BIB_FIELD = "official_race_result_bib_field"
    const val RESULTS_URL_FIELD = "official_race_result_url_field"

    fun presetChip(preset: RaceDistancePreset): String =
        "official_race_result_preset_${preset.categoryKey}"
}

/**
 * Expandable Official Race Result editor card rendered inside [EditWorkoutScreen] whenever the
 * `Race` classification tag is enabled (`REQ-WKO-040.1`, `REQ-WKO-040.2`, `ATT-9026`).
 */
@Composable
fun OfficialRaceResultFormCard(
    formState: RaceResultFormState,
    units: MyUnits,
    canUseTrackedValues: Boolean,
    showValidation: Boolean,
    onSelectPreset: (RaceDistancePreset) -> Unit,
    onDistanceChange: (String) -> Unit,
    onTimeChange: (String) -> Unit,
    onPlaceOverallChange: (String) -> Unit,
    onTotalFinishersChange: (String) -> Unit,
    onAgeGroupChange: (String) -> Unit,
    onPlaceAgeGroupChange: (String) -> Unit,
    onTotalAgeGroupFinishersChange: (String) -> Unit,
    onPlaceGenderChange: (String) -> Unit,
    onTotalGenderFinishersChange: (String) -> Unit,
    onBibNumberChange: (String) -> Unit,
    onResultsUrlChange: (String) -> Unit,
    onUseTrackedValues: () -> Unit,
    onClearResult: () -> Unit,
    modifier: Modifier = Modifier
) {
    val errors = remember(formState, units) { formState.validate(units) }
    val unitLabel = RaceResultFormatting.distanceUnitLabel(units)
    val showClearAction = formState.hasAnyInput() || (formState.hasPersistedResult && !formState.pendingDelete)

    val showDistanceError = showValidation && errors.distanceErrorRes != null
    val showTimeError = showValidation && errors.officialTimeErrorRes != null
    val showPlaceOverallError = (showValidation || errors.placeOverallErrorRes == R.string.race_result_error_place_exceeds_total) &&
        errors.placeOverallErrorRes != null
    val showTotalFinishersError = showValidation && errors.totalFinishersErrorRes != null
    val showPlaceAgError = (showValidation || errors.placeAgeGroupErrorRes == R.string.race_result_error_place_exceeds_total) &&
        errors.placeAgeGroupErrorRes != null
    val showTotalAgError = showValidation && errors.totalAgeGroupFinishersErrorRes != null
    val showPlaceGenderError = (showValidation || errors.placeGenderErrorRes == R.string.race_result_error_place_exceeds_total) &&
        errors.placeGenderErrorRes != null
    val showTotalGenderError = showValidation && errors.totalGenderFinishersErrorRes != null
    val showUrlError = showValidation && errors.resultsUrlErrorRes != null

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(OfficialRaceResultFormTestTags.CARD),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.25f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header row: Official Race Result + optional explicit Clear action
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.EmojiEvents,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.race_result_section_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (showClearAction) {
                    TextButton(
                        onClick = onClearResult,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.testTag(OfficialRaceResultFormTestTags.CLEAR_BUTTON)
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.race_result_clear_action),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // One-tap pre-fill from tracked workout time & distance
            if (canUseTrackedValues) {
                OutlinedButton(
                    onClick = onUseTrackedValues,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(OfficialRaceResultFormTestTags.USE_TRACKED_BUTTON),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.History,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.race_result_use_tracked_action),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Distance Category Presets (FlowRow prevents single-char wrapping across all 9 locales)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.race_result_distance_category_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    RaceDistancePreset.entries.forEach { preset ->
                        val isSelected = formState.distancePreset == preset
                        FilterChip(
                            selected = isSelected,
                            onClick = { onSelectPreset(preset) },
                            label = {
                                Text(
                                    text = stringResource(preset.labelRes),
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
                            modifier = Modifier.testTag(OfficialRaceResultFormTestTags.presetChip(preset))
                        )
                    }
                }
            }

            // Official Distance & Official Time
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = formState.officialDistanceText,
                    onValueChange = onDistanceChange,
                    label = {
                        Text(
                            text = stringResource(R.string.race_result_official_distance_label, unitLabel),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    isError = showDistanceError,
                    supportingText = supportingError(showDistanceError, errors.distanceErrorRes),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .weight(1f)
                        .testTag(OfficialRaceResultFormTestTags.DISTANCE_FIELD)
                )
                OutlinedTextField(
                    value = formState.officialTimeText,
                    onValueChange = onTimeChange,
                    label = {
                        Text(
                            text = stringResource(R.string.race_result_official_time_label),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    placeholder = { Text(stringResource(R.string.race_result_official_time_placeholder)) },
                    singleLine = true,
                    isError = showTimeError,
                    supportingText = supportingError(showTimeError, errors.officialTimeErrorRes),
                    modifier = Modifier
                        .weight(1f)
                        .testTag(OfficialRaceResultFormTestTags.TIME_FIELD)
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            // Placements section
            Text(
                text = stringResource(R.string.race_result_placements_header),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Overall Place / Total Finishers
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = formState.placeOverallText,
                    onValueChange = onPlaceOverallChange,
                    label = {
                        Text(
                            text = stringResource(R.string.race_result_overall_place_label),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    isError = showPlaceOverallError,
                    supportingText = supportingError(showPlaceOverallError, errors.placeOverallErrorRes),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag(OfficialRaceResultFormTestTags.PLACE_OVERALL_FIELD)
                )
                OutlinedTextField(
                    value = formState.totalFinishersText,
                    onValueChange = onTotalFinishersChange,
                    label = {
                        Text(
                            text = stringResource(R.string.race_result_overall_total_label),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    isError = showTotalFinishersError,
                    supportingText = supportingError(showTotalFinishersError, errors.totalFinishersErrorRes),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag(OfficialRaceResultFormTestTags.TOTAL_FINISHERS_FIELD)
                )
            }

            // Age Group Label
            OutlinedTextField(
                value = formState.ageGroupText,
                onValueChange = onAgeGroupChange,
                label = { Text(stringResource(R.string.race_result_age_group_label)) },
                placeholder = { Text(stringResource(R.string.race_result_age_group_placeholder)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(OfficialRaceResultFormTestTags.AGE_GROUP_FIELD)
            )

            // Age Group Place / Total
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = formState.placeAgeGroupText,
                    onValueChange = onPlaceAgeGroupChange,
                    label = {
                        Text(
                            text = stringResource(R.string.race_result_ag_place_label),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    isError = showPlaceAgError,
                    supportingText = supportingError(showPlaceAgError, errors.placeAgeGroupErrorRes),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag(OfficialRaceResultFormTestTags.PLACE_AG_FIELD)
                )
                OutlinedTextField(
                    value = formState.totalAgeGroupFinishersText,
                    onValueChange = onTotalAgeGroupFinishersChange,
                    label = {
                        Text(
                            text = stringResource(R.string.race_result_ag_total_label),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    isError = showTotalAgError,
                    supportingText = supportingError(showTotalAgError, errors.totalAgeGroupFinishersErrorRes),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag(OfficialRaceResultFormTestTags.TOTAL_AG_FIELD)
                )
            }

            // Gender Place / Total
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = formState.placeGenderText,
                    onValueChange = onPlaceGenderChange,
                    label = {
                        Text(
                            text = stringResource(R.string.race_result_gender_place_label),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    isError = showPlaceGenderError,
                    supportingText = supportingError(showPlaceGenderError, errors.placeGenderErrorRes),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag(OfficialRaceResultFormTestTags.PLACE_GENDER_FIELD)
                )
                OutlinedTextField(
                    value = formState.totalGenderFinishersText,
                    onValueChange = onTotalGenderFinishersChange,
                    label = {
                        Text(
                            text = stringResource(R.string.race_result_gender_total_label),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    isError = showTotalGenderError,
                    supportingText = supportingError(showTotalGenderError, errors.totalGenderFinishersErrorRes),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag(OfficialRaceResultFormTestTags.TOTAL_GENDER_FIELD)
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            // Bib Number & Official Results URL
            OutlinedTextField(
                value = formState.bibNumberText,
                onValueChange = onBibNumberChange,
                label = { Text(stringResource(R.string.race_result_bib_label)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(OfficialRaceResultFormTestTags.BIB_FIELD)
            )
            OutlinedTextField(
                value = formState.resultsUrlText,
                onValueChange = onResultsUrlChange,
                label = { Text(stringResource(R.string.race_result_url_label)) },
                placeholder = { Text(stringResource(R.string.race_result_url_placeholder)) },
                singleLine = true,
                isError = showUrlError,
                supportingText = supportingError(showUrlError, errors.resultsUrlErrorRes),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(OfficialRaceResultFormTestTags.RESULTS_URL_FIELD)
            )
        }
    }
}

private fun supportingError(
    show: Boolean,
    @StringRes errorRes: Int?
): (@Composable () -> Unit)? = if (show && errorRes != null) {
    { Text(stringResource(errorRes)) }
} else {
    null
}

@Preview(name = "Race Result Form Light", showBackground = true)
@Preview(name = "Race Result Form Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun OfficialRaceResultFormCardPreview() {
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            OfficialRaceResultFormCard(
                formState = RaceResultFormState(
                    hasPersistedResult = true,
                    distancePreset = RaceDistancePreset.PRESET_10K,
                    officialDistanceText = "10",
                    officialTimeText = "42:18",
                    placeOverallText = "14",
                    totalFinishersText = "320",
                    ageGroupText = "M40-44",
                    placeAgeGroupText = "3",
                    totalAgeGroupFinishersText = "45",
                    bibNumberText = "1482",
                    resultsUrlText = "https://results.example.org/10k/1482"
                ),
                units = MyUnits.METRIC,
                canUseTrackedValues = true,
                showValidation = false,
                onSelectPreset = {},
                onDistanceChange = {},
                onTimeChange = {},
                onPlaceOverallChange = {},
                onTotalFinishersChange = {},
                onAgeGroupChange = {},
                onPlaceAgeGroupChange = {},
                onTotalAgeGroupFinishersChange = {},
                onPlaceGenderChange = {},
                onTotalGenderFinishersChange = {},
                onBibNumberChange = {},
                onResultsUrlChange = {},
                onUseTrackedValues = {},
                onClearResult = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}
