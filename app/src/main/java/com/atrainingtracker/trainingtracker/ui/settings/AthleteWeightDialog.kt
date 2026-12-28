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

package com.atrainingtracker.trainingtracker.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MonitorWeight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet

/**
 * Modal bottom sheet allowing athlete body weight configuration conforming to REQ-TRK-019,
 * TST-TRK-011, and REQ-SET-158.3 (`docs/design_guidelines.md` §5.3 / §5.8 / REQ-UI-2807).
 * Supports metric (kg) and imperial (lbs) units with automatic conversion and boundary validation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AthleteWeightDialog(
    initialWeightKg: Float,
    onDismiss: () -> Unit,
    onSaveWeightKg: (Float) -> Unit
) {
    val isImperial = TrainingApplication.getUnit() == MyUnits.IMPERIAL
    val unitLabel = stringResource(
        if (isImperial) R.string.cockpit_weight_unit_lbs else R.string.cockpit_weight_unit_kg
    )
    val currentLocale = AppLanguageSettingsHelper.resolvePrimaryLocale(LocalConfiguration.current)
    val minAllowed = if (isImperial) SettingsDataStore.MIN_ATHLETE_WEIGHT_LBS else SettingsDataStore.MIN_ATHLETE_WEIGHT_KG
    val maxAllowed = if (isImperial) SettingsDataStore.MAX_ATHLETE_WEIGHT_LBS else SettingsDataStore.MAX_ATHLETE_WEIGHT_KG

    var input by remember(initialWeightKg, isImperial, currentLocale) {
        val initialDisplay = if (initialWeightKg > 0f) {
            val displayVal = if (isImperial) initialWeightKg * SettingsDataStore.LBS_PER_KG else initialWeightKg
            String.format(currentLocale, "%.1f", displayVal)
        } else ""
        mutableStateOf(initialDisplay)
    }

    var isError by remember(initialWeightKg) { mutableStateOf(false) }

    AppModalBottomSheet(
        title = stringResource(R.string.athlete_weight_dialog_title),
        icon = Icons.Default.MonitorWeight,
        onDismissRequest = onDismiss,
        showCloseButton = true,
        modifier = Modifier.testTag("athlete_weight_sheet"),
        actions = {
            AppDialogActions.SaveCancel(
                onSave = {
                    val savedKg = parseAndClampWeightKg(input, isImperial, minAllowed, maxAllowed)
                    if (savedKg == null) {
                        isError = true
                    } else {
                        onSaveWeightKg(savedKg)
                        onDismiss()
                    }
                },
                onCancel = onDismiss,
                saveText = stringResource(R.string.athlete_weight_save),
                cancelText = stringResource(R.string.cancel)
            )
        }
    ) {
        AthleteWeightSheetContent(
            input = input,
            onInputChange = {
                input = it
                isError = false
            },
            unitLabel = unitLabel,
            minAllowed = minAllowed,
            maxAllowed = maxAllowed,
            isError = isError,
            showClearAction = initialWeightKg > 0f,
            onClear = {
                onSaveWeightKg(0.0f)
                onDismiss()
            }
        )
    }
}

private const val WEIGHT_EPSILON = 0.05f

private fun parseAndClampWeightKg(
    rawInput: String,
    isImperial: Boolean,
    minAllowed: Float,
    maxAllowed: Float
): Float? {
    val parsed = rawInput.trim().replace(',', '.').toFloatOrNull()
    val validRange = (minAllowed - WEIGHT_EPSILON)..(maxAllowed + WEIGHT_EPSILON)
    return parsed
        ?.takeIf { it in validRange }
        ?.let { if (isImperial) it / SettingsDataStore.LBS_PER_KG else it }
        ?.coerceIn(
            SettingsDataStore.MIN_ATHLETE_WEIGHT_KG,
            SettingsDataStore.MAX_ATHLETE_WEIGHT_KG
        )
}

@Composable
private fun AthleteWeightSheetContent(
    input: String,
    onInputChange: (String) -> Unit,
    unitLabel: String,
    minAllowed: Float,
    maxAllowed: Float,
    isError: Boolean,
    showClearAction: Boolean,
    onClear: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.athlete_weight_card_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = input,
            onValueChange = onInputChange,
            label = { Text("${stringResource(R.string.athlete_weight_label)} ($unitLabel)") },
            supportingText = {
                val rangeText = "${minAllowed.toInt()} - ${maxAllowed.toInt()} $unitLabel"
                if (isError) {
                    Text(
                        text = "${stringResource(R.string.athlete_weight_invalid)} ($rangeText)",
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    Text(rangeText)
                }
            },
            isError = isError,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("athlete_weight_input")
        )
        if (showClearAction) {
            AppDialogActions.DestructiveConfirmButton(
                onClick = onClear,
                text = stringResource(R.string.athlete_weight_clear),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("athlete_weight_clear_button")
            )
        }
    }
}
