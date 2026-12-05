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
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.OfficialRaceResultFormTestTags
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceDistancePreset
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceResultFormState
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceResultFormatting
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceResultValidationErrors
import com.atrainingtracker.trainingtracker.ui.components.core.AppBottomSheetContent
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Material 3 modal bottom sheet for manually adding or editing a standalone historical race entry
 * (`REQ-REV-026.1`, `Design Guidelines §5.3 / §5.8`, `ATT-9866`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualRaceEntrySheet(
    formState: ManualRaceFormState,
    units: MyUnits,
    onFormChange: (ManualRaceFormState) -> Unit,
    onSave: (ManualRaceFormState) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onRequestDelete: (() -> Unit)? = null,
    isSaving: Boolean = false
) {
    var showValidation by rememberSaveable(formState.editingRaceResultId) { mutableStateOf(false) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    val errors = remember(formState, units) { formState.validate(units) }
    val titleRes = if (formState.isEditing) R.string.race_manual_edit_title else R.string.race_manual_add_title

    AppModalBottomSheet(
        title = stringResource(titleRes),
        onDismissRequest = onDismiss,
        icon = Icons.Filled.EmojiEvents,
        iconTint = MaterialTheme.colorScheme.tertiary,
        scrollable = true,
        headerActions = manualRaceHeaderDeleteAction(formState.isEditing, onRequestDelete),
        actions = {
            ManualRaceSaveCancelRow(
                onCancel = onDismiss,
                onSave = {
                    showValidation = true
                    if (!errors.hasErrors) onSave(formState)
                },
                isSaving = isSaving
            )
        },
        modifier = modifier.testTag(ManualRaceTestTags.ENTRY_SHEET)
    ) {
        ManualRaceEntryFormBody(
            formState = formState,
            units = units,
            errors = errors,
            showValidation = showValidation,
            onFormChange = onFormChange,
            onOpenDatePicker = { showDatePicker = true }
        )
    }

    if (showDatePicker) {
        ManualRaceDatePickerDialog(
            initialDate = formState.raceDate,
            onConfirm = { pickedDate ->
                onFormChange(formState.copy(raceDate = pickedDate))
                showDatePicker = false
            },
            onDismiss = { showDatePicker = false }
        )
    }
}

private fun manualRaceHeaderDeleteAction(
    isEditing: Boolean,
    onRequestDelete: (() -> Unit)?
): (@Composable androidx.compose.foundation.layout.RowScope.() -> Unit)? =
    if (isEditing && onRequestDelete != null) {
        {
            IconButton(
                onClick = onRequestDelete,
                modifier = Modifier.testTag(ManualRaceTestTags.SHEET_DELETE_BUTTON)
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = stringResource(R.string.delete),
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    } else {
        null
    }

@Composable
internal fun ManualRaceEntryFormBody(
    formState: ManualRaceFormState,
    units: MyUnits,
    errors: ManualRaceValidationErrors,
    showValidation: Boolean,
    onFormChange: (ManualRaceFormState) -> Unit,
    onOpenDatePicker: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ManualRaceIdentityFields(
            formState = formState,
            units = units,
            showEventNameError = showValidation && errors.eventNameErrorRes != null,
            eventNameErrorRes = errors.eventNameErrorRes,
            onFormChange = onFormChange,
            onOpenDatePicker = onOpenDatePicker
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        ManualRaceDistanceAndTimeSection(
            formState = formState,
            units = units,
            errors = errors.resultErrors,
            showValidation = showValidation,
            onFormChange = onFormChange
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        ManualRacePlacementsSection(
            resultForm = formState.raceResultForm,
            errors = errors.resultErrors,
            showValidation = showValidation,
            onResultFormChange = { updated -> onFormChange(formState.copy(raceResultForm = updated)) }
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        ManualRaceDetailsAndNotesSection(
            formState = formState,
            errors = errors.resultErrors,
            showValidation = showValidation,
            onFormChange = onFormChange
        )
    }
}

@Composable
private fun ManualRaceIdentityFields(
    formState: ManualRaceFormState,
    units: MyUnits,
    showEventNameError: Boolean,
    @StringRes eventNameErrorRes: Int?,
    onFormChange: (ManualRaceFormState) -> Unit,
    onOpenDatePicker: () -> Unit
) {
    OutlinedTextField(
        value = formState.eventNameText,
        onValueChange = { onFormChange(formState.copy(eventNameText = it)) },
        label = {
            Text(
                text = stringResource(R.string.race_manual_event_name_label),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        placeholder = { Text(stringResource(R.string.race_manual_event_name_placeholder)) },
        singleLine = true,
        isError = showEventNameError,
        supportingText = manualFieldSupportingError(showEventNameError, eventNameErrorRes),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ManualRaceTestTags.EVENT_NAME_FIELD)
    )
    ManualRaceDateField(
        raceDate = formState.raceDate,
        onOpenDatePicker = onOpenDatePicker
    )
    ManualRaceSportSelector(
        selectedSport = formState.sportType,
        onSelectSport = { sport -> onFormChange(formState.selectSport(sport, units)) }
    )
}

@Composable
private fun ManualRaceDateField(
    raceDate: LocalDate,
    onOpenDatePicker: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ManualRaceTestTags.DATE_SELECTOR)
            .clickable(onClick = onOpenDatePicker)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.CalendarToday,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.race_manual_event_date_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = formatManualRaceDisplayDate(raceDate),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ManualRaceSportSelector(
    selectedSport: BSportType,
    onSelectSport: (BSportType) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.race_manual_sport_type_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(ManualRaceTestTags.SPORT_SELECTOR)
        ) {
            val sports = ManualRaceFormState.CANONICAL_SPORTS
            val normalized = ManualRaceFormState.canonicalManualSportType(selectedSport)
            sports.forEachIndexed { index, sport ->
                SegmentedButton(
                    selected = normalized == sport,
                    onClick = { onSelectSport(sport) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = sports.size),
                    icon = {},
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.testTag(ManualRaceTestTags.sportSegment(sport))
                ) {
                    Text(
                        text = stringResource(manualRaceSportLabelRes(sport)),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ManualRaceDistanceAndTimeSection(
    formState: ManualRaceFormState,
    units: MyUnits,
    errors: RaceResultValidationErrors,
    showValidation: Boolean,
    onFormChange: (ManualRaceFormState) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ManualRacePresetChips(
            sportType = formState.sportType,
            selectedPreset = formState.raceResultForm.distancePreset,
            onSelectPreset = { preset -> onFormChange(formState.selectPreset(preset, units)) }
        )
        ManualRaceDistanceTimeRow(
            formState = formState,
            units = units,
            errors = errors,
            showValidation = showValidation,
            onFormChange = onFormChange
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManualRacePresetChips(
    sportType: BSportType,
    selectedPreset: RaceDistancePreset?,
    onSelectPreset: (RaceDistancePreset) -> Unit
) {
    val availablePresets = remember(sportType) { RaceDistancePreset.presetsForSport(sportType) }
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
        availablePresets.forEach { preset ->
            FilterChip(
                selected = selectedPreset == preset,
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

@Composable
private fun ManualRaceDistanceTimeRow(
    formState: ManualRaceFormState,
    units: MyUnits,
    errors: RaceResultValidationErrors,
    showValidation: Boolean,
    onFormChange: (ManualRaceFormState) -> Unit
) {
    val resultForm = formState.raceResultForm
    val unitLabel = RaceResultFormatting.distanceUnitLabel(units)
    val showDistanceError = showValidation && errors.distanceErrorRes != null
    val showTimeError = showValidation && errors.officialTimeErrorRes != null

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = resultForm.officialDistanceText,
            onValueChange = { onFormChange(formState.updateCustomDistanceText(it)) },
            label = {
                Text(
                    text = stringResource(R.string.race_result_official_distance_label, unitLabel),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            singleLine = true,
            isError = showDistanceError,
            supportingText = manualFieldSupportingError(showDistanceError, errors.distanceErrorRes),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier
                .weight(1f)
                .testTag(OfficialRaceResultFormTestTags.DISTANCE_FIELD)
        )
        OutlinedTextField(
            value = resultForm.officialTimeText,
            onValueChange = {
                onFormChange(formState.copy(raceResultForm = resultForm.copy(officialTimeText = it)))
            },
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
            supportingText = manualFieldSupportingError(showTimeError, errors.officialTimeErrorRes),
            modifier = Modifier
                .weight(1f)
                .testTag(OfficialRaceResultFormTestTags.TIME_FIELD)
        )
    }
}

@Composable
private fun ManualRacePlacementsSection(
    resultForm: RaceResultFormState,
    errors: RaceResultValidationErrors,
    showValidation: Boolean,
    onResultFormChange: (RaceResultFormState) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.race_result_placements_header),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        PlacementPairRow(
            placeValue = resultForm.placeOverallText,
            onPlaceChange = { onResultFormChange(resultForm.copy(placeOverallText = it)) },
            placeLabelRes = R.string.race_result_overall_place_label,
            placeError = shouldShowPlaceError(showValidation, errors.placeOverallErrorRes),
            placeErrorRes = errors.placeOverallErrorRes,
            placeTag = OfficialRaceResultFormTestTags.PLACE_OVERALL_FIELD,
            totalValue = resultForm.totalFinishersText,
            onTotalChange = { onResultFormChange(resultForm.copy(totalFinishersText = it)) },
            totalLabelRes = R.string.race_result_overall_total_label,
            totalError = showValidation && errors.totalFinishersErrorRes != null,
            totalErrorRes = errors.totalFinishersErrorRes,
            totalTag = OfficialRaceResultFormTestTags.TOTAL_FINISHERS_FIELD
        )
        ManualRaceSubCategoryPlacements(
            resultForm = resultForm,
            errors = errors,
            showValidation = showValidation,
            onResultFormChange = onResultFormChange
        )
    }
}

@Composable
private fun ManualRaceSubCategoryPlacements(
    resultForm: RaceResultFormState,
    errors: RaceResultValidationErrors,
    showValidation: Boolean,
    onResultFormChange: (RaceResultFormState) -> Unit
) {
    OutlinedTextField(
        value = resultForm.ageGroupText,
        onValueChange = { onResultFormChange(resultForm.copy(ageGroupText = it)) },
        label = { Text(stringResource(R.string.race_result_age_group_label)) },
        placeholder = { Text(stringResource(R.string.race_result_age_group_placeholder)) },
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(OfficialRaceResultFormTestTags.AGE_GROUP_FIELD)
    )
    PlacementPairRow(
        placeValue = resultForm.placeAgeGroupText,
        onPlaceChange = { onResultFormChange(resultForm.copy(placeAgeGroupText = it)) },
        placeLabelRes = R.string.race_result_ag_place_label,
        placeError = shouldShowPlaceError(showValidation, errors.placeAgeGroupErrorRes),
        placeErrorRes = errors.placeAgeGroupErrorRes,
        placeTag = OfficialRaceResultFormTestTags.PLACE_AG_FIELD,
        totalValue = resultForm.totalAgeGroupFinishersText,
        onTotalChange = { onResultFormChange(resultForm.copy(totalAgeGroupFinishersText = it)) },
        totalLabelRes = R.string.race_result_ag_total_label,
        totalError = showValidation && errors.totalAgeGroupFinishersErrorRes != null,
        totalErrorRes = errors.totalAgeGroupFinishersErrorRes,
        totalTag = OfficialRaceResultFormTestTags.TOTAL_AG_FIELD
    )
    PlacementPairRow(
        placeValue = resultForm.placeGenderText,
        onPlaceChange = { onResultFormChange(resultForm.copy(placeGenderText = it)) },
        placeLabelRes = R.string.race_result_gender_place_label,
        placeError = shouldShowPlaceError(showValidation, errors.placeGenderErrorRes),
        placeErrorRes = errors.placeGenderErrorRes,
        placeTag = OfficialRaceResultFormTestTags.PLACE_GENDER_FIELD,
        totalValue = resultForm.totalGenderFinishersText,
        onTotalChange = { onResultFormChange(resultForm.copy(totalGenderFinishersText = it)) },
        totalLabelRes = R.string.race_result_gender_total_label,
        totalError = showValidation && errors.totalGenderFinishersErrorRes != null,
        totalErrorRes = errors.totalGenderFinishersErrorRes,
        totalTag = OfficialRaceResultFormTestTags.TOTAL_GENDER_FIELD
    )
}

private fun shouldShowPlaceError(showValidation: Boolean, @StringRes errorRes: Int?): Boolean =
    errorRes != null && (showValidation || errorRes == R.string.race_result_error_place_exceeds_total)

@Suppress("LongParameterList")
@Composable
private fun PlacementPairRow(
    placeValue: String,
    onPlaceChange: (String) -> Unit,
    @StringRes placeLabelRes: Int,
    placeError: Boolean,
    @StringRes placeErrorRes: Int?,
    placeTag: String,
    totalValue: String,
    onTotalChange: (String) -> Unit,
    @StringRes totalLabelRes: Int,
    totalError: Boolean,
    @StringRes totalErrorRes: Int?,
    totalTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = placeValue,
            onValueChange = onPlaceChange,
            label = {
                Text(
                    text = stringResource(placeLabelRes),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            singleLine = true,
            isError = placeError,
            supportingText = manualFieldSupportingError(placeError, placeErrorRes),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .weight(1f)
                .testTag(placeTag)
        )
        OutlinedTextField(
            value = totalValue,
            onValueChange = onTotalChange,
            label = {
                Text(
                    text = stringResource(totalLabelRes),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            singleLine = true,
            isError = totalError,
            supportingText = manualFieldSupportingError(totalError, totalErrorRes),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .weight(1f)
                .testTag(totalTag)
        )
    }
}

@Composable
private fun ManualRaceDetailsAndNotesSection(
    formState: ManualRaceFormState,
    errors: RaceResultValidationErrors,
    showValidation: Boolean,
    onFormChange: (ManualRaceFormState) -> Unit
) {
    val resultForm = formState.raceResultForm
    val showUrlError = showValidation && errors.resultsUrlErrorRes != null

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = resultForm.bibNumberText,
            onValueChange = {
                onFormChange(formState.copy(raceResultForm = resultForm.copy(bibNumberText = it)))
            },
            label = { Text(stringResource(R.string.race_result_bib_label)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(OfficialRaceResultFormTestTags.BIB_FIELD)
        )
        OutlinedTextField(
            value = resultForm.resultsUrlText,
            onValueChange = {
                onFormChange(formState.copy(raceResultForm = resultForm.copy(resultsUrlText = it)))
            },
            label = { Text(stringResource(R.string.race_result_url_label)) },
            placeholder = { Text(stringResource(R.string.race_result_url_placeholder)) },
            singleLine = true,
            isError = showUrlError,
            supportingText = manualFieldSupportingError(showUrlError, errors.resultsUrlErrorRes),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(OfficialRaceResultFormTestTags.RESULTS_URL_FIELD)
        )
        OutlinedTextField(
            value = formState.notesText,
            onValueChange = { onFormChange(formState.copy(notesText = it)) },
            label = { Text(stringResource(R.string.race_manual_notes_label)) },
            placeholder = { Text(stringResource(R.string.race_manual_notes_placeholder)) },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(ManualRaceTestTags.NOTES_FIELD)
        )
    }
}

@Composable
internal fun ManualRaceSaveCancelRow(
    onCancel: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    isSaving: Boolean = false
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(
            onClick = onCancel,
            enabled = !isSaving,
            modifier = Modifier.testTag(ManualRaceTestTags.CANCEL_BUTTON)
        ) {
            Text(
                text = stringResource(R.string.Cancel),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        Button(
            onClick = onSave,
            enabled = !isSaving,
            modifier = Modifier.testTag(ManualRaceTestTags.SAVE_BUTTON)
        ) {
            Text(
                text = stringResource(R.string.save),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ManualRaceDatePickerDialog(
    initialDate: LocalDate,
    onConfirm: (LocalDate) -> Unit,
    onDismiss: () -> Unit
) {
    val initialMillis = remember(initialDate) {
        initialDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val picked = datePickerState.selectedDateMillis?.let { millis ->
                        Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                    } ?: initialDate
                    onConfirm(picked)
                }
            ) {
                Text(stringResource(R.string.OK))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.Cancel))
            }
        }
    ) {
        DatePicker(state = datePickerState)
    }
}

@StringRes
internal fun manualRaceSportLabelRes(sport: BSportType): Int = when (sport) {
    BSportType.RUN -> R.string.race_history_sport_run
    BSportType.BIKE -> R.string.race_history_sport_bike
    BSportType.UNKNOWN, BSportType.CONFLICT -> R.string.race_history_sport_other
}

private fun manualFieldSupportingError(
    show: Boolean,
    @StringRes errorRes: Int?
): (@Composable () -> Unit)? = if (show && errorRes != null) {
    { Text(stringResource(errorRes)) }
} else {
    null
}

@Preview(name = "Manual Race Entry Sheet Light", showBackground = true)
@Preview(name = "Manual Race Entry Sheet Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewManualRaceEntrySheet() {
    val sample = ManualRaceFormState(
        eventNameText = "Berlin Half Marathon 2019",
        raceDate = LocalDate.parse("2019-04-07"),
        sportType = BSportType.RUN,
        raceResultForm = RaceResultFormState(
            distancePreset = RaceDistancePreset.PRESET_HALF_MARATHON,
            officialDistanceText = "21.098",
            officialTimeText = "1:28:42",
            placeOverallText = "184",
            totalFinishersText = "24500",
            ageGroupText = "M35-39",
            placeAgeGroupText = "22",
            totalAgeGroupFinishersText = "3100",
            bibNumberText = "4821",
            resultsUrlText = "https://results.example.org/2019/4821"
        ),
        notesText = "Negative split through Tiergarten, strong headwind at 18 km."
    )
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            AppBottomSheetContent(
                title = stringResource(R.string.race_manual_add_title),
                onDismissRequest = {},
                icon = Icons.Filled.EmojiEvents,
                iconTint = MaterialTheme.colorScheme.tertiary,
                scrollable = false,
                actions = { ManualRaceSaveCancelRow(onCancel = {}, onSave = {}) }
            ) {
                ManualRaceEntryFormBody(
                    formState = sample,
                    units = MyUnits.METRIC,
                    errors = sample.validate(MyUnits.METRIC),
                    showValidation = false,
                    onFormChange = {},
                    onOpenDatePicker = {}
                )
            }
        }
    }
}
