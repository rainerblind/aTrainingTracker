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

package com.atrainingtracker.trainingtracker.ui.tracking.editsensorfield

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.util.LocaleNumberParser
import kotlin.math.abs

private const val EXP_ALPHA_EPSILON = 1e-9

/**
 * Modernized bottom sheet dialog for configuring sensor filter smoothing (REQ-UI-149, REQ-UI-167, TST-UI-119).
 * Features 1-tap quick presets, live explanatory guidance, and expandable custom expert controls.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfigureFilterDialog(
    viewModel: EditSensorFieldViewModel,
    onDismissRequest: () -> Unit,
    onSave: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()

    ConfigureFilterDialogContent(
        uiState = uiState,
        onModeChanged = { viewModel.onCustomFilterExpandedChanged(it) },
        onPresetSelected = { viewModel.onPresetSelected(it) },
        onFilterTypeChanged = { viewModel.onFilterTypeChanged(it) },
        onFilterConstantChanged = { viewModel.onFilterConstantChanged(it) },
        onUnitChanged = { viewModel.onUnitChanged(it) },
        onDismissRequest = onDismissRequest,
        onSave = onSave
    )
}

/**
 * Stateless content composable for ConfigureFilterDialog to support Compose Previews and isolated unit testing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfigureFilterDialogContent(
    uiState: EditDialogUiState,
    onModeChanged: (Boolean) -> Unit = {},
    onPresetSelected: (FilterPreset) -> Unit,
    onFilterTypeChanged: (FilterType) -> Unit,
    onFilterConstantChanged: (Double) -> Unit,
    onUnitChanged: (String) -> Unit,
    onDismissRequest: () -> Unit,
    onSave: () -> Unit
) {
    val context = LocalContext.current

    val filterTypes = remember {
        listOf(
            FilterType.INSTANTANEOUS,
            FilterType.AVERAGE,
            FilterType.MOVING_AVERAGE_TIME,
            FilterType.EXPONENTIAL_SMOOTHING,
            FilterType.MAX_VALUE
        )
    }

    // Determine the actual filter type based on the UI selection
    val finalFilterType = if (uiState.selectedFilterType == FilterType.MOVING_AVERAGE_TIME && uiState.movingAverageUnit == "samples") {
        FilterType.MOVING_AVERAGE_NUMBER
    } else {
        uiState.selectedFilterType
    }

    val finalConstant = when (uiState.selectedFilterType) {
        FilterType.MOVING_AVERAGE_TIME -> {
            if (uiState.movingAverageUnit == "min") uiState.filterConstant * 60 else uiState.filterConstant
        }
        FilterType.EXPONENTIAL_SMOOTHING -> {
            uiState.filterConstant.coerceIn(0.01, 1.0)
        }
        else -> uiState.filterConstant
    }

    var maTextValue by remember { mutableStateOf(uiState.filterConstant.toInt().coerceAtLeast(1).toString()) }
    var expTextValue by remember { mutableStateOf(uiState.filterConstant.toString()) }
    var lastEmittedMaConstant by remember { mutableStateOf<Double?>(null) }
    var lastEmittedExpConstant by remember { mutableStateOf<Double?>(null) }

    // Unconditional resync on filter type or Presets/Custom mode transitions (REQ-TRK-101.2)
    LaunchedEffect(uiState.selectedFilterType, uiState.isCustomFilterExpanded) {
        lastEmittedMaConstant = null
        lastEmittedExpConstant = null
        when (uiState.selectedFilterType) {
            FilterType.MOVING_AVERAGE_TIME, FilterType.MOVING_AVERAGE_NUMBER ->
                maTextValue = uiState.filterConstant.toInt().coerceAtLeast(1).toString()
            FilterType.EXPONENTIAL_SMOOTHING ->
                expTextValue = uiState.filterConstant.toString()
            else -> Unit
        }
    }

    // Pure filterConstant sync: suppress self-emits so decimal commas/cursor never snap mid-edit (REQ-TRK-101.2)
    LaunchedEffect(uiState.filterConstant) {
        when (uiState.selectedFilterType) {
            FilterType.MOVING_AVERAGE_TIME, FilterType.MOVING_AVERAGE_NUMBER -> {
                val fromSelf = lastEmittedMaConstant != null && lastEmittedMaConstant == uiState.filterConstant
                lastEmittedMaConstant = null
                if (!fromSelf) {
                    val expectedInt = uiState.filterConstant.toInt().coerceAtLeast(1)
                    if (maTextValue.toIntOrNull() != expectedInt) {
                        maTextValue = expectedInt.toString()
                    }
                }
            }
            FilterType.EXPONENTIAL_SMOOTHING -> {
                val lastEmitted = lastEmittedExpConstant
                val fromSelf = lastEmitted != null &&
                    abs(lastEmitted - uiState.filterConstant) <= EXP_ALPHA_EPSILON
                lastEmittedExpConstant = null
                if (!fromSelf) {
                    val currentParsed = LocaleNumberParser.parseFiniteDoubleOrNull(expTextValue)
                    if (currentParsed == null || abs(currentParsed - uiState.filterConstant) > EXP_ALPHA_EPSILON) {
                        expTextValue = uiState.filterConstant.toString()
                    }
                }
            }
            else -> Unit
        }
    }

    val parsedMaInt = maTextValue.toIntOrNull()
    val isMaValid = parsedMaInt != null && parsedMaInt >= 1
    val parsedExpAlpha = LocaleNumberParser.parseFiniteDoubleOrNull(expTextValue)
    val isExpValid = parsedExpAlpha != null && parsedExpAlpha in 0.01..1.0
    val isCustomInputValid = !uiState.isCustomFilterExpanded || when (finalFilterType) {
        FilterType.MOVING_AVERAGE_TIME, FilterType.MOVING_AVERAGE_NUMBER -> isMaValid
        FilterType.EXPONENTIAL_SMOOTHING -> isExpValid
        else -> true
    }

    AppModalBottomSheet(
        onDismissRequest = onDismissRequest,
        title = stringResource(R.string.filter_configure_smoothing),
        icon = Icons.Default.FilterAlt,
        actions = {
            AppDialogActions.SaveCancel(
                onSave = onSave,
                onCancel = onDismissRequest,
                saveText = stringResource(R.string.save),
                saveEnabled = isCustomInputValid
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp)
        ) {
            // Mode Selector: Schnellauswahl vs. Manuell / Experte
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp)
            ) {
                SegmentedButton(
                    selected = !uiState.isCustomFilterExpanded,
                    onClick = { onModeChanged(false) },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    icon = { SegmentedButtonDefaults.Icon(active = !uiState.isCustomFilterExpanded) }
                ) {
                    Text(stringResource(R.string.filter_mode_presets))
                }
                SegmentedButton(
                    selected = uiState.isCustomFilterExpanded,
                    onClick = { onModeChanged(true) },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    icon = { SegmentedButtonDefaults.Icon(active = uiState.isCustomFilterExpanded) }
                ) {
                    Text(stringResource(R.string.filter_mode_custom))
                }
            }

            if (!uiState.isCustomFilterExpanded) {
                // Mode 1: Schnellauswahl (Standard athletic presets only)
                val standardPresets = remember {
                    listOf(
                        FilterPreset.DIRECT,
                        FilterPreset.SMOOTH_3S,
                        FilterPreset.SMOOTH_10S,
                        FilterPreset.SMOOTH_30S,
                        FilterPreset.SESSION_AVG,
                        FilterPreset.SESSION_MAX
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    standardPresets.forEach { preset ->
                        val isSelected = uiState.activePreset == preset
                        FilterChip(
                            selected = isSelected,
                            onClick = { onPresetSelected(preset) },
                            label = { Text(stringResource(preset.labelResId)) }
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                // Guidance Card for chosen preset
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = finalFilterType.getSummary(context, finalConstant),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = finalFilterType.getDetails(context, finalConstant),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                // Mode 2: Manuell / Experte (Detailed dropdowns and inputs)
                FilterTypeSpinner(
                    items = filterTypes.map { it.getDisplayName(context) },
                    selectedItem = uiState.selectedFilterType.getDisplayName(context),
                    onItemSelected = { index ->
                        onFilterTypeChanged(filterTypes[index])
                    }
                )

                Spacer(Modifier.height(12.dp))

                when (finalFilterType) {
                    FilterType.MOVING_AVERAGE_TIME, FilterType.MOVING_AVERAGE_NUMBER -> {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = maTextValue,
                                onValueChange = { textValue ->
                                    val digitsOnly = textValue.filter { it.isDigit() }
                                    maTextValue = digitsOnly
                                    val intValue = digitsOnly.toIntOrNull()
                                    if (intValue != null && intValue >= 1) {
                                        lastEmittedMaConstant = intValue.toDouble()
                                        onFilterConstantChanged(intValue.toDouble())
                                    }
                                },
                                label = { Text(stringResource(R.string.filter_value)) },
                                isError = !isMaValid,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("filter_moving_average_input")
                            )
                            Spacer(Modifier.width(8.dp))
                            UnitSpinner(
                                selectedUnit = uiState.movingAverageUnit,
                                onUnitSelected = { onUnitChanged(it) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    FilterType.EXPONENTIAL_SMOOTHING -> {
                        OutlinedTextField(
                            value = expTextValue,
                            onValueChange = { newText ->
                                expTextValue = newText
                                val parsedValue = LocaleNumberParser.parseFiniteDoubleOrNull(newText)
                                if (parsedValue != null && parsedValue in 0.01..1.0) {
                                    lastEmittedExpConstant = parsedValue
                                    onFilterConstantChanged(parsedValue)
                                }
                            },
                            label = { Text(stringResource(R.string.filter_value)) },
                            isError = !isExpValid,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("filter_exponential_smoothing_input")
                        )
                    }
                    else -> {}
                }

                Spacer(Modifier.height(16.dp))

                // Guidance Card for custom configuration
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = finalFilterType.getSummary(context, finalConstant),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = finalFilterType.getDetails(context, finalConstant),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterTypeSpinner(items: List<String>, selectedItem: String, onItemSelected: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
        OutlinedTextField(
            value = selectedItem,
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.filter_type)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = true)
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            items.forEachIndexed { index, text ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        onItemSelected(index)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun resolveFilterUnitLabel(unitKey: String): String = when (unitKey) {
    "sec" -> stringResource(R.string.filter_unit_sec)
    "min" -> stringResource(R.string.filter_unit_min)
    "samples" -> stringResource(R.string.filter_unit_samples)
    else -> unitKey
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnitSpinner(selectedUnit: String, onUnitSelected: (String) -> Unit, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    val unitKeys = listOf("sec", "min", "samples")

    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }, modifier = modifier) {
        OutlinedTextField(
            value = resolveFilterUnitLabel(selectedUnit),
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.filter_unit)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = true)
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            unitKeys.forEach { unitKey ->
                DropdownMenuItem(
                    text = { Text(resolveFilterUnitLabel(unitKey)) },
                    onClick = {
                        onUnitSelected(unitKey)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Preview(showBackground = true, name = "ConfigureFilterDialog Light")
@Composable
private fun ConfigureFilterDialogPreviewLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        ConfigureFilterDialogContent(
            uiState = EditDialogUiState(
                selectedFilterType = FilterType.MOVING_AVERAGE_TIME,
                filterConstant = 3.0,
                movingAverageUnit = "sec",
                filterSummary = "3 s moving average"
            ),
            onPresetSelected = {},
            onFilterTypeChanged = {},
            onFilterConstantChanged = {},
            onUnitChanged = {},
            onDismissRequest = {},
            onSave = {}
        )
    }
}

@Preview(showBackground = true, name = "ConfigureFilterDialog Dark")
@Composable
private fun ConfigureFilterDialogPreviewDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        ConfigureFilterDialogContent(
            uiState = EditDialogUiState(
                selectedFilterType = FilterType.MOVING_AVERAGE_TIME,
                filterConstant = 10.0,
                movingAverageUnit = "sec",
                filterSummary = "10 s moving average"
            ),
            onPresetSelected = {},
            onFilterTypeChanged = {},
            onFilterConstantChanged = {},
            onUnitChanged = {},
            onDismissRequest = {},
            onSave = {}
        )
    }
}
