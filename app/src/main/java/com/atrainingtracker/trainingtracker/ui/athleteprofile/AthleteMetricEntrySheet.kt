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

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.physiology.CpWPrimeEstimate
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.ui.common.DateTimeUtils
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import java.util.Locale

private const val DEFAULT_ESTIMATOR_SHORT_POWER = "400"
private const val DEFAULT_ESTIMATOR_SHORT_SEC = "180"
private const val DEFAULT_ESTIMATOR_LONG_POWER = "310"
private const val DEFAULT_ESTIMATOR_LONG_SEC = "720"
private const val ENTRY_SHEET_DIVIDER_ALPHA = 0.5f

/**
 * Scrollable Material 3 [AppModalBottomSheet] editor for adding or updating an [AthleteMetricType]
 * entry with optional 2-point CP/W' estimation and timezone-safe UTC [DatePicker] conversion
 * (`REQ-UI-391`, `REQ-UI-399.1`, `REQ-UI-2818.2`, `design_guidelines.md §5.3/§5.8`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AthleteMetricEntryDialog(
    isEditMode: Boolean,
    initialMetricType: AthleteMetricType,
    initialCanonicalValue: Double?,
    initialTimestampMs: Long,
    isImperial: Boolean,
    enableCriticalPowerModel: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (AthleteMetricType, Double, Long) -> Unit
) {
    var selectedTimestampMs by remember(initialMetricType, initialCanonicalValue, initialTimestampMs) {
        mutableStateOf(initialTimestampMs)
    }
    var showDatePicker by remember { mutableStateOf(false) }
    val initialText = remember(initialMetricType, initialCanonicalValue, isImperial) {
        formatInitialMetricText(initialMetricType, initialCanonicalValue, isImperial)
    }
    var textValue by remember(initialMetricType, initialCanonicalValue, initialTimestampMs, isImperial) {
        mutableStateOf(initialText)
    }
    var hasValidationError by remember(initialMetricType, initialCanonicalValue, initialTimestampMs, textValue) {
        mutableStateOf(false)
    }

    AppModalBottomSheet(
        title = stringResource(
            if (isEditMode) R.string.athlete_profile_edit_entry else R.string.athlete_profile_add_entry
        ),
        icon = if (isEditMode) Icons.Default.Edit else Icons.Default.Add,
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("athlete_metric_entry_sheet"),
        actions = {
            AthleteMetricEntrySheetActions(
                onDismiss = onDismiss,
                onSaveClick = {
                    val canonical = parseMetricToCanonicalValue(textValue, initialMetricType, isImperial)
                    if (canonical != null) onSave(initialMetricType, canonical, selectedTimestampMs)
                    else hasValidationError = true
                }
            )
        }
    ) {
        AthleteMetricEntrySheetBody(
            isEditMode = isEditMode,
            selectedMetric = initialMetricType,
            isImperial = isImperial,
            enableCriticalPowerModel = enableCriticalPowerModel,
            textValue = textValue,
            hasValidationError = hasValidationError,
            selectedTimestampMs = selectedTimestampMs,
            onTextChange = {
                textValue = it
                hasValidationError = false
            },
            onOpenDatePicker = { showDatePicker = true }
        )
    }

    if (showDatePicker) {
        AthleteMetricDatePickerDialog(
            selectedTimestampMs = selectedTimestampMs,
            onDismiss = { showDatePicker = false },
            onConfirm = { pickedLocalMs ->
                selectedTimestampMs = pickedLocalMs
                showDatePicker = false
            }
        )
    }
}

@Composable
internal fun RowScope.AthleteMetricEntrySheetActions(
    onDismiss: () -> Unit,
    onSaveClick: () -> Unit
) {
    TextButton(
        onClick = onDismiss,
        modifier = Modifier
            .weight(1f)
            .testTag("athlete_metric_entry_cancel")
    ) {
        Text(
            text = stringResource(R.string.zone_calc_cancel_button),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
    Button(
        onClick = onSaveClick,
        modifier = Modifier
            .weight(1f)
            .testTag("athlete_metric_entry_save")
    ) {
        Text(
            text = stringResource(R.string.athlete_weight_save),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun AthleteMetricEntrySheetBody(
    isEditMode: Boolean,
    selectedMetric: AthleteMetricType,
    isImperial: Boolean,
    enableCriticalPowerModel: Boolean,
    textValue: String,
    hasValidationError: Boolean,
    selectedTimestampMs: Long,
    onTextChange: (String) -> Unit,
    onOpenDatePicker: () -> Unit
) {
    val unitStr = resolveMetricUnitLabel(selectedMetric, isImperial)
    val isDecimalMetric = selectedMetric == AthleteMetricType.WEIGHT_KG ||
        selectedMetric == AthleteMetricType.W_PRIME_KJ
    val showCpEstimator = enableCriticalPowerModel &&
        (selectedMetric == AthleteMetricType.CP_WATTS || selectedMetric == AthleteMetricType.W_PRIME_KJ)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!isEditMode && selectedMetric == AthleteMetricType.WEIGHT_KG) {
            Text(
                text = stringResource(R.string.athlete_profile_metric_weight),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }
        OutlinedTextField(
            value = textValue,
            onValueChange = onTextChange,
            label = { Text(stringResource(R.string.athlete_profile_value_label, unitStr)) },
            isError = hasValidationError,
            keyboardOptions = KeyboardOptions(
                keyboardType = if (isDecimalMetric) KeyboardType.Decimal else KeyboardType.Number
            ),
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("athlete_metric_entry_value_input")
        )
        if (showCpEstimator) {
            AthleteMetricCpEstimatorCard(
                selectedMetric = selectedMetric,
                onApplyEstimate = onTextChange
            )
        }
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = ENTRY_SHEET_DIVIDER_ALPHA)
        )
        AthleteMetricDateButton(
            selectedTimestampMs = selectedTimestampMs,
            onClick = onOpenDatePicker
        )
    }
}

@Composable
private fun AthleteMetricDateButton(
    selectedTimestampMs: Long,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("athlete_metric_entry_date_button")
    ) {
        Icon(
            imageVector = Icons.Default.CalendarToday,
            contentDescription = stringResource(R.string.athlete_profile_date_label),
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(
                R.string.athlete_profile_date_button_fmt,
                stringResource(R.string.athlete_profile_date_label),
                AthleteMetricsPlotMath.formatMediumDate(selectedTimestampMs)
            ),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun computeTwoPointEstimate(
    shortPowerInput: String,
    shortSecInput: String,
    longPowerInput: String,
    longSecInput: String
): CpWPrimeEstimate? {
    val p1 = shortPowerInput.trim().replace(',', '.').toDoubleOrNull()
    val t1 = shortSecInput.trim().toIntOrNull()
    val p2 = longPowerInput.trim().replace(',', '.').toDoubleOrNull()
    val t2 = longSecInput.trim().toIntOrNull()
    val hasShort = p1 != null && t1 != null
    val hasLong = p2 != null && t2 != null
    return if (hasShort && hasLong) {
        PowerPhysiologyCalculator.estimateCpAndWPrime(p1, t1, p2, t2)
    } else {
        null
    }
}

@Composable
private fun AthleteMetricCpEstimatorCard(
    selectedMetric: AthleteMetricType,
    onApplyEstimate: (String) -> Unit
) {
    var shortPowerInput by remember { mutableStateOf(DEFAULT_ESTIMATOR_SHORT_POWER) }
    var shortSecInput by remember { mutableStateOf(DEFAULT_ESTIMATOR_SHORT_SEC) }
    var longPowerInput by remember { mutableStateOf(DEFAULT_ESTIMATOR_LONG_POWER) }
    var longSecInput by remember { mutableStateOf(DEFAULT_ESTIMATOR_LONG_SEC) }

    val twoPointEstimate = remember(shortPowerInput, shortSecInput, longPowerInput, longSecInput) {
        computeTwoPointEstimate(shortPowerInput, shortSecInput, longPowerInput, longSecInput)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("athlete_metric_cp_estimator_card"),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.athlete_profile_cp_estimator_title),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            CpEstimatorInputRow(
                leftValue = shortPowerInput,
                onLeftChange = { shortPowerInput = it },
                leftLabelRes = R.string.athlete_profile_cp_estimator_short_power,
                rightValue = shortSecInput,
                onRightChange = { shortSecInput = it },
                rightLabelRes = R.string.athlete_profile_cp_estimator_short_sec
            )
            CpEstimatorInputRow(
                leftValue = longPowerInput,
                onLeftChange = { longPowerInput = it },
                leftLabelRes = R.string.athlete_profile_cp_estimator_long_power,
                rightValue = longSecInput,
                onRightChange = { longSecInput = it },
                rightLabelRes = R.string.athlete_profile_cp_estimator_long_sec
            )
            twoPointEstimate?.let { est ->
                CpEstimatorApplyButton(
                    estimate = est,
                    selectedMetric = selectedMetric,
                    onApplyEstimate = onApplyEstimate
                )
            }
        }
    }
}

@Composable
private fun CpEstimatorApplyButton(
    estimate: CpWPrimeEstimate,
    selectedMetric: AthleteMetricType,
    onApplyEstimate: (String) -> Unit
) {
    OutlinedButton(
        onClick = {
            val formatted = if (selectedMetric == AthleteMetricType.CP_WATTS) {
                estimate.cpWattsRounded.toString()
            } else {
                String.format(Locale.getDefault(), "%.1f", estimate.wPrimeKj)
            }
            onApplyEstimate(formatted)
        },
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("athlete_metric_cp_estimator_apply")
    ) {
        Text(
            text = stringResource(
                R.string.athlete_profile_cp_estimator_apply,
                estimate.cpWattsRounded,
                estimate.wPrimeKj
            ),
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            softWrap = true,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun CpEstimatorInputRow(
    leftValue: String,
    onLeftChange: (String) -> Unit,
    leftLabelRes: Int,
    rightValue: String,
    onRightChange: (String) -> Unit,
    rightLabelRes: Int
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = leftValue,
            onValueChange = onLeftChange,
            label = {
                Text(
                    text = stringResource(leftLabelRes),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = rightValue,
            onValueChange = onRightChange,
            label = {
                Text(
                    text = stringResource(rightLabelRes),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AthleteMetricDatePickerDialog(
    selectedTimestampMs: Long,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit
) {
    val initialUtcMillis = remember(selectedTimestampMs) {
        DateTimeUtils.localEpochMillisToUtcDatePickerMillis(selectedTimestampMs)
    }
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialUtcMillis)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val pickedLocal = datePickerState.selectedDateMillis?.let { pickedUtcMs ->
                        DateTimeUtils.utcDatePickerMillisToLocalEpochMillis(pickedUtcMs)
                    } ?: selectedTimestampMs
                    onConfirm(pickedLocal)
                }
            ) {
                Text(
                    text = stringResource(R.string.athlete_weight_save),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.zone_calc_cancel_button),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    ) {
        DatePicker(state = datePickerState)
    }
}

private fun formatInitialMetricText(
    selectedMetric: AthleteMetricType,
    initialCanonicalValue: Double?,
    isImperial: Boolean
): String {
    if (initialCanonicalValue == null || initialCanonicalValue <= 0.0) {
        return ""
    }
    return when (selectedMetric) {
        AthleteMetricType.WEIGHT_KG -> AthleteMetricsPlotMath.formatWeightValue(initialCanonicalValue, isImperial)
        AthleteMetricType.HR_REST_BPM,
        AthleteMetricType.HR_MAX_RUN_BPM,
        AthleteMetricType.HR_MAX_BIKE_BPM,
        AthleteMetricType.LTHR_RUN_BPM,
        AthleteMetricType.LTHR_BIKE_BPM,
        AthleteMetricType.LT1_HR_RUN_BPM,
        AthleteMetricType.LT1_HR_BIKE_BPM -> AthleteMetricsPlotMath.formatHrRestValue(initialCanonicalValue)
        AthleteMetricType.FTP_WATTS,
        AthleteMetricType.LT1_PWR_BIKE_WATTS -> AthleteMetricsPlotMath.formatFtpValue(initialCanonicalValue)
        AthleteMetricType.CP_WATTS -> AthleteMetricsPlotMath.formatCpValue(initialCanonicalValue)
        AthleteMetricType.W_PRIME_KJ -> AthleteMetricsPlotMath.formatWPrimeValue(initialCanonicalValue)
    }
}

@Composable
internal fun resolveMetricUnitLabel(
    selectedMetric: AthleteMetricType,
    isImperial: Boolean
): String = when (selectedMetric) {
    AthleteMetricType.WEIGHT_KG -> AthleteMetricsPlotMath.weightUnitLabel(isImperial)
    AthleteMetricType.HR_REST_BPM,
    AthleteMetricType.HR_MAX_RUN_BPM,
    AthleteMetricType.HR_MAX_BIKE_BPM,
    AthleteMetricType.LTHR_RUN_BPM,
    AthleteMetricType.LTHR_BIKE_BPM,
    AthleteMetricType.LT1_HR_RUN_BPM,
    AthleteMetricType.LT1_HR_BIKE_BPM -> stringResource(R.string.hrv_readiness_rhr_axis_unit)
    AthleteMetricType.FTP_WATTS,
    AthleteMetricType.CP_WATTS,
    AthleteMetricType.LT1_PWR_BIKE_WATTS -> stringResource(R.string.unit_watt)
    AthleteMetricType.W_PRIME_KJ -> stringResource(R.string.athlete_profile_unit_kj)
}

internal fun parseMetricToCanonicalValue(
    input: String,
    selectedMetric: AthleteMetricType,
    isImperial: Boolean
): Double? {
    val normalized = input.trim().replace(',', '.')
    val raw = normalized.toDoubleOrNull() ?: return null
    val canonical = if (selectedMetric == AthleteMetricType.WEIGHT_KG && isImperial) {
        raw / SettingsDataStore.LBS_PER_KG
    } else {
        raw
    }
    return canonical.takeIf { selectedMetric.isValidMetricValue(it) }
}

@Preview(showBackground = true, name = "AthleteMetricEntrySheet - CP Estimator Light")
@Composable
private fun AthleteMetricEntrySheetLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        AthleteMetricEntryDialog(
            isEditMode = true,
            initialMetricType = AthleteMetricType.CP_WATTS,
            initialCanonicalValue = 285.0,
            initialTimestampMs = 1_760_000_000_000L,
            isImperial = false,
            enableCriticalPowerModel = true,
            onDismiss = {},
            onSave = { _, _, _ -> }
        )
    }
}

@Preview(showBackground = true, name = "AthleteMetricEntrySheet - Weight AMOLED")
@Composable
private fun AthleteMetricEntrySheetAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        AthleteMetricEntryDialog(
            isEditMode = false,
            initialMetricType = AthleteMetricType.WEIGHT_KG,
            initialCanonicalValue = 71.8,
            initialTimestampMs = 1_760_000_000_000L,
            isImperial = false,
            enableCriticalPowerModel = false,
            onDismiss = {},
            onSave = { _, _, _ -> }
        )
    }
}
