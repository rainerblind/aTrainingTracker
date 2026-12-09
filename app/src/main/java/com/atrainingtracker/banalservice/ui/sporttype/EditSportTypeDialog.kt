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

package com.atrainingtracker.banalservice.ui.sporttype

import androidx.compose.foundation.layout.Arrangement
import java.util.Locale
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.exporter.writer.ExportSportMapper
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningAccordionSection
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditSportTypeDialog(
    item: SportTypeItem,
    viewModel: SportTypeViewModel,
    onDismiss: () -> Unit,
    onConfirm: (SportTypeItem) -> Unit
) {
    fun formatSpeed(speed: Double): String = String.format(Locale.getDefault(), "%.2f", MyHelper.mps2userUnit(speed))

    var name by remember { mutableStateOf(item.name) }
    var bSportType by remember { mutableStateOf(item.bSportType) }
    var minSpeed by remember { mutableStateOf(formatSpeed(item.minSpeed)) }
    var maxSpeed by remember { mutableStateOf(formatSpeed(item.maxSpeed)) }

    // val stravaNames = stringArrayResource(R.array.Strava_Sport_Types_Strava_Names)

    // For Strava, we have to load both arrays: one for the UI labels, one for the Database values
    val stravaUiNames = stringArrayResource(R.array.Strava_Sport_Types_UI_Names)
    val stravaDbValues = stringArrayResource(R.array.Strava_Sport_Types_Strava_Names)

    // Create a mapping to easily switch between them
    // Map<DatabaseValue, UiName>
    val stravaMap = remember(stravaUiNames, stravaDbValues) {
        stravaDbValues.zip(stravaUiNames).toMap()
    }
    val noUploadLabel = stringResource(R.string.no_upload)
    val tcxNames = stringArrayResource(R.array.TCX_Sport_Types)
    val gcNames = stringArrayResource(R.array.GC_Sport_Types)

    var stravaName by remember { mutableStateOf(item.stravaName) }
    var tcxName by remember { mutableStateOf(item.tcxName) }
    var gcName by remember { mutableStateOf(item.gcName) }
    var gcSubSport by remember { mutableStateOf(item.gcSubSport) }

    // This will hold the equipment fetched from the DB based on the current bSportType
    var availableEquipment by remember { mutableStateOf<List<EquipmentDbHelper.EquipmentData>>(emptyList()) }

    // Automatically re-fetch equipment whenever bSportType changes
    LaunchedEffect(bSportType) {
        // Since availableEquipment(bSportType) performs a DB query,
        // we run it in a background thread
        val equip = withContext(Dispatchers.IO) {
            viewModel.availableEquipment(bSportType)
        }
        availableEquipment = equip
    }
    var selectedEquipIds by remember { mutableStateOf(item.linkedEquipmentIds.toSet()) }
    var isAdvancedExpanded by rememberSaveable { mutableStateOf(false) }

    val speedUnit = stringResource(MyHelper.getSpeedUnitNameId())

    fun onBaseTypeChanged(newBSportType: BSportType) {
        bSportType = newBSportType
        // Clear linked equipment
        // Since Equipment is filtered by BSportType, old links (e.g. shoes for a bike)
        // are invalid when the type changes.
        selectedEquipIds = emptySet()
        gcSubSport = ""

        if (newBSportType == BSportType.RUN) {
            stravaName = "Run"
            tcxName = "Running"
            gcName = "run"
            minSpeed = formatSpeed(TrainingApplication.getMaxWalkSpeed_mps())
            maxSpeed = formatSpeed(TrainingApplication.getMaxRunSpeed_mps())
        }
        else if (newBSportType == BSportType.BIKE) {
            stravaName = "Ride"
            tcxName = "Biking"
            gcName = "bike"
            minSpeed = formatSpeed(TrainingApplication.getMaxRunSpeed_mps())
            maxSpeed = formatSpeed(TrainingApplication.getMaxBikeSpeed_mps())
        }
        else {
            stravaName = "Workout"
            tcxName = "Other"
            gcName = "walk"
            minSpeed = formatSpeed(0.0) // 0 km/h
            maxSpeed = formatSpeed(TrainingApplication.getMaxWalkSpeed_mps())
        }
    }

    AppModalBottomSheet(
        onDismissRequest = onDismiss,
        title = if (item.id == -1L) stringResource(R.string.text_new) else stringResource(R.string.edit_sport_type),
        iconPainter = painterResource(bSportType.iconResId),
        iconTint = Color.Unspecified,
        actions = {
            AppDialogActions.SaveCancel(
                onSave = {
                    val finalMin = MyHelper.UserUnit2mps(minSpeed.replace(',', '.').toDoubleOrNull() ?: 0.0)
                    val finalMax = MyHelper.UserUnit2mps(maxSpeed.replace(',', '.').toDoubleOrNull() ?: 0.0)
                    onConfirm(item.copy(
                        name = name,
                        bSportType = bSportType,
                        minSpeed = finalMin,
                        maxSpeed = finalMax,
                        linkedEquipmentIds = selectedEquipIds.toList(),
                        stravaName = stravaName,
                        tcxName = tcxName,
                        gcName = gcName,
                        gcSubSport = gcSubSport.trim()
                    ))
                },
                onCancel = onDismiss,
                saveText = stringResource(R.string.save),
                saveEnabled = name.isNotBlank()
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Name Field
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.name)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            // --- Base Sport Type Selection ---
            if (item.isEditable) {   // not for the basic sport types
                val bSportTypes = remember {
                    listOf(BSportType.UNKNOWN, BSportType.RUN, BSportType.BIKE)
                }
                var expanded by remember { mutableStateOf(false) }

                ExposedDropdownMenuBox(
                    expanded = expanded,
                    onExpandedChange = { expanded = !expanded }
                ) {
                    OutlinedTextField(
                        value = stringResource(bSportType.stringResId),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.basic_sport_type)) },
                        leadingIcon = {
                            Icon(
                                painter = painterResource(bSportType.iconResId),
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                                tint = Color.Unspecified
                            )
                        },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        modifier = Modifier
                            .menuAnchor()
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false }
                    ) {
                        bSportTypes.forEach { bSportType ->
                            DropdownMenuItem(
                                text = {
                                    Text(stringResource(bSportType.stringResId))
                                },
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(bSportType.iconResId),
                                        contentDescription = null,
                                        modifier = Modifier.size(24.dp),
                                        tint = Color.Unspecified
                                    )
                                },
                                onClick = {
                                    onBaseTypeChanged(bSportType)
                                    expanded = false
                                }
                            )
                        }
                    }
                }
            }

            // linked equipment
            if (availableEquipment.isNotEmpty()) {
                MultiSelectEquipmentSpinner(
                    title = when (bSportType) {
                        BSportType.BIKE -> stringResource(R.string.equipment_type_bike)
                        BSportType.RUN -> stringResource(R.string.equipment_type_shoe)
                        else -> stringResource(R.string.sport_type_equipment)
                    },
                    allEquipment = availableEquipment,
                    selectedIds = selectedEquipIds,
                    onToggleEquipment = { id ->
                        selectedEquipIds = if (selectedEquipIds.contains(id)) {
                            selectedEquipIds - id
                        } else {
                            selectedEquipIds + id
                        }
                    }
                )
            }

            // Strava Mapping
            SportTypeDropdown(
                label = "Strava Sport Name",
                selectedOption = if (stravaName == null) noUploadLabel else (stravaMap[stravaName] ?: stravaName!!),
                options = stravaUiNames.toList(),
                onOptionSelected = { selectedUiName ->
                    if (selectedUiName == noUploadLabel) {
                        stravaName = null
                    } else {
                        val dbValue = stravaMap.entries.find { it.value == selectedUiName }?.key
                        stravaName = dbValue
                    }
                },
                leadingIcon = {
                    Icon(
                        painterResource(R.drawable.logo_square_strava),
                        null,
                        Modifier.size(18.dp),
                        tint = Color.Unspecified
                    )
                }
            )

            // Advanced Options: Speed thresholds for auto-detection and third-party export mappings
            TuningAccordionSection(
                icon = Icons.Default.Tune,
                title = stringResource(R.string.sport_type_advanced_options),
                subtitle = stringResource(R.string.sport_type_advanced_options_desc),
                isExpanded = isAdvancedExpanded,
                onToggle = { isAdvancedExpanded = !isAdvancedExpanded }
            ) {
                Text(
                    text = stringResource(R.string.sport_type_speed_detection_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Speeds Row
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = minSpeed,
                        onValueChange = { input ->
                            val sanitized = input.replace(',', '.')
                            if (input.isEmpty() || sanitized.toDoubleOrNull() != null) minSpeed = input
                        },
                        label = { Text("${stringResource(R.string.min)} ($speedUnit)") },
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    )
                    OutlinedTextField(
                        value = maxSpeed,
                        onValueChange = { input ->
                            val sanitized = input.replace(',', '.')
                            if (input.isEmpty() || sanitized.toDoubleOrNull() != null) maxSpeed = input
                        },
                        label = { Text("${stringResource(R.string.max)} ($speedUnit)") },
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    )
                }

                // TCX Mapping
                SportTypeDropdown(
                    label = "TCX Sport Name",
                    selectedOption = tcxName,
                    options = tcxNames.toList(),
                    onOptionSelected = { tcxName = it },
                    leadingIcon = { Icon(Icons.Default.Save, null) }
                )

                // GoldenCheetah Mapping
                SportTypeDropdown(
                    label = "GoldenCheetah Name",
                    selectedOption = gcName,
                    options = gcNames.toList(),
                    onOptionSelected = { gcName = it },
                    leadingIcon = { Icon(Icons.Default.Save, null) }
                )

                // GoldenCheetah SubSport Mapping (REQ-SET-143.3)
                val isIndoorSportName = SportTypesRepository.isIndoorName(name) ||
                    SportTypesRepository.isIndoorName(tcxName) ||
                    SportTypesRepository.isIndoorName(stravaName) ||
                    SportTypesRepository.isIndoorName(gcName)
                val autoFallbackSubSport = remember(bSportType, gcName, stravaName, tcxName, name, isIndoorSportName) {
                    ExportSportMapper.resolveGoldenCheetahTags(
                        bSportType, gcName, stravaName, tcxName, name,
                        isIndoorSession = false, hasPoolLength = false,
                        configuredGcSubSport = null, isIndoorSportType = isIndoorSportName
                    ).subSport
                }
                val subSportPresets = remember(bSportType, gcName, stravaName, tcxName, name) {
                    ExportSportMapper.recommendedGcSubSportsFor(bSportType, gcName, stravaName, tcxName, name)
                }
                GoldenCheetahSubSportDropdown(
                    value = gcSubSport,
                    onValueChange = { gcSubSport = it },
                    presets = subSportPresets,
                    autoFallbackSubSport = autoFallbackSubSport
                )
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SportTypeDropdown(
    label: String,
    selectedOption: String,
    options: List<String>,
    onOptionSelected: (String) -> Unit,
    leadingIcon: @Composable (() -> Unit)? = null
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
        modifier = Modifier.fillMaxWidth()
    ) {
        OutlinedTextField(
            value = selectedOption,
            onValueChange = {},
            readOnly = true, // Key: Mimics Spinner behavior (no keyboard)
            label = { Text(label) },
            leadingIcon = leadingIcon,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor()
                .fillMaxWidth(),
            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors()
        )

        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { selectionOption ->
                DropdownMenuItem(
                    text = { Text(selectionOption) },
                    onClick = {
                        onOptionSelected(selectionOption)
                        expanded = false
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultiSelectEquipmentSpinner(
    title: String,
    allEquipment: List<EquipmentDbHelper.EquipmentData>,
    selectedIds: Set<Long>,
    onToggleEquipment: (Long) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    val displayText = allEquipment
        .filter { selectedIds.contains(it.id) }
        .joinToString(", ") { it.name }
        .ifEmpty { stringResource(R.string.sport_type_no_equipment_linked) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded }
    ) {
        OutlinedTextField(
            value = displayText,
            onValueChange = {},
            readOnly = true,
            label = { Text(title) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor()
                .fillMaxWidth(),
            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors()
        )

        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            allEquipment.forEach { item ->
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Checkbox(
                                checked = selectedIds.contains(item.id),
                                onCheckedChange = null // Handled by MenuItem onClick
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(item.name)
                        }
                    },
                    onClick = { onToggleEquipment(item.id) },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding
                )
            }
        }
    }
}

/**
 * Editable Material 3 [ExposedDropdownMenuBox] for configuring a sport type's Golden Cheetah
 * `SubSport` tag with sport-relevant presets, free-text entry, automatic fallback hint, and
 * compact clear affordance sized for narrow accordion widths (`REQ-SET-143.3`, `docs/design_guidelines.md` §1.3).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoldenCheetahSubSportDropdown(
    value: String,
    onValueChange: (String) -> Unit,
    presets: List<String>,
    autoFallbackSubSport: String?,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val labelText = stringResource(R.string.gc_subsport_label)
    val autoLabel = stringResource(R.string.gc_subsport_auto_default)
    val hintText = if (value.isBlank() && !autoFallbackSubSport.isNullOrBlank()) {
        stringResource(R.string.gc_subsport_auto_hint_format, autoFallbackSubSport)
    } else {
        stringResource(R.string.gc_subsport_optional_hint)
    }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = modifier.fillMaxWidth()
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            label = { Text(labelText, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            placeholder = { Text(autoLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingText = {
                Text(hintText, Modifier.testTag("gc_subsport_hint"), style = MaterialTheme.typography.bodySmall)
            },
            leadingIcon = { Icon(Icons.Default.Save, contentDescription = null) },
            trailingIcon = {
                GoldenCheetahSubSportTrailingIcons(
                    value.isNotEmpty(),
                    expanded,
                    { focusManager.clearFocus(); keyboardController?.hide(); onValueChange(""); expanded = false },
                    { focusManager.clearFocus(); keyboardController?.hide(); expanded = !expanded },
                    Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = false)
                )
            },
            modifier = Modifier.fillMaxWidth().testTag("gc_subsport_field"),
            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors()
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.testTag("gc_subsport_menu")
        ) {
            listOf("" to autoLabel).plus(presets.map { it to it }).forEach { (itemVal, itemLabel) ->
                DropdownMenuItem(
                    text = { Text(itemLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = { onValueChange(itemVal); expanded = false },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GoldenCheetahSubSportTrailingIcons(
    hasValue: Boolean,
    expanded: Boolean,
    onClear: () -> Unit,
    onToggleExpanded: () -> Unit,
    toggleModifier: Modifier = Modifier
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 4.dp)) {
        if (hasValue) {
            IconButton(
                onClick = onClear,
                modifier = Modifier.size(28.dp).testTag("gc_subsport_clear_button")
            ) {
                Icon(Icons.Default.Clear, stringResource(R.string.gc_subsport_clear), Modifier.size(18.dp))
            }
        }
        IconButton(
            onClick = onToggleExpanded,
            modifier = toggleModifier.size(28.dp).testTag("gc_subsport_dropdown_toggle")
        ) {
            ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
        }
    }
}

@Preview(showBackground = true, name = "GC SubSport Auto (Light)")
@Composable
private fun GoldenCheetahSubSportDropdownAutoPreview() = ATrainingTrackerTheme {
    GoldenCheetahSubSportDropdown(
        value = "", onValueChange = {},
        presets = listOf("Gravel Cycling", "Road", "Mountain"), autoFallbackSubSport = "Gravel Cycling"
    )
}

@Preview(showBackground = true, name = "GC SubSport Custom (Dark)")
@Composable
private fun GoldenCheetahSubSportDropdownPopulatedDarkPreview() = ATrainingTrackerTheme(darkTheme = true) {
    GoldenCheetahSubSportDropdown(
        value = "Gravel Cycling", onValueChange = {},
        presets = listOf("Gravel Cycling", "Road", "Mountain"), autoFallbackSubSport = "Gravel Cycling"
    )
}