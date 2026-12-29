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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import java.util.Locale
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.exporter.writer.ExportSportMapper
import com.atrainingtracker.trainingtracker.repositories.SportTypeEquipmentOption
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapPreferences
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapRenderTheme
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapThemeResolver
import com.atrainingtracker.trainingtracker.ui.map.offline.bSportDisplayLabel
import com.atrainingtracker.trainingtracker.ui.map.offline.offlineMapRenderThemeLabel
import com.atrainingtracker.trainingtracker.ui.map.offline.offlineMapRenderThemeSubtitle
import com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningAccordionSection
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha

import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.TrainingApplication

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
    var osmRenderTheme by remember {
        mutableStateOf(OfflineMapRenderTheme.safeValueOfOrNull(item.osmRenderTheme))
    }

    val context = LocalContext.current
    val globalOsmTheme by remember(context) {
        OfflineMapPreferences.observeRenderTheme(context)
    }.collectAsStateWithLifecycle()
    val bSportOsmThemes by remember(context) {
        OfflineMapPreferences.observeBSportRenderThemes(context)
    }.collectAsStateWithLifecycle()
    val inheritedOsmTheme = remember(bSportType, bSportOsmThemes, globalOsmTheme) {
        OfflineMapThemeResolver.resolveRenderTheme(
            sportTypeOverride = null,
            bSportType = bSportType,
            bSportOverrides = bSportOsmThemes,
            globalFallback = globalOsmTheme
        )
    }

    // This will hold the equipment fetched from the repository based on the current bSportType
    var availableEquipment by remember { mutableStateOf<List<SportTypeEquipmentOption>>(emptyList()) }

    // Automatically re-fetch equipment off-Main whenever bSportType changes
    LaunchedEffect(bSportType) {
        availableEquipment = viewModel.availableEquipment(bSportType)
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
                        gcSubSport = gcSubSport.trim(),
                        osmRenderTheme = osmRenderTheme?.name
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

            // Offline OSM Map Style Selector (REQ-MAP-084.1)
            OfflineMapStyleDropdown(
                bSportType = bSportType,
                selectedTheme = osmRenderTheme,
                inheritedTheme = inheritedOsmTheme,
                onSelectTheme = { osmRenderTheme = it }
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
    allEquipment: List<SportTypeEquipmentOption>,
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

/** Deterministic semantics test tags for [OfflineMapStyleDropdown] (`REQ-MAP-084.1`). */
object EditSportOsmStyleTestTags {
    const val DROPDOWN = "edit_sport_osm_style_dropdown"
    const val FIELD = "edit_sport_osm_style_field"
    const val MENU = "edit_sport_osm_style_menu"
    const val OPTION_INHERIT = "edit_sport_osm_style_option_INHERIT"
    fun option(theme: OfflineMapRenderTheme): String = "edit_sport_osm_style_option_${theme.name}"
}

private const val OSM_STYLE_DIVIDER_ALPHA = 0.4f

/**
 * Material 3 [ExposedDropdownMenuBox] for configuring a sport type's Tier-1 Offline OSM map style
 * (`NULL` inherits from [bSportType] showing the dynamically resolved [inheritedTheme], or any
 * built-in preset from [OfflineMapRenderTheme.BUILT_IN_PRESETS]) (`REQ-MAP-084.1`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineMapStyleDropdown(
    bSportType: BSportType,
    selectedTheme: OfflineMapRenderTheme?,
    inheritedTheme: OfflineMapRenderTheme,
    onSelectTheme: (OfflineMapRenderTheme?) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val inheritOptionText = stringResource(
        R.string.offline_map_inherit_from_sport_format,
        bSportDisplayLabel(bSportType),
        offlineMapRenderThemeLabel(inheritedTheme)
    )
    val fieldDisplayValue = selectedTheme?.let { offlineMapRenderThemeLabel(it) } ?: inheritOptionText

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
        modifier = modifier.fillMaxWidth().testTag(EditSportOsmStyleTestTags.DROPDOWN)
    ) {
        OfflineMapStyleTextField(
            value = fieldDisplayValue,
            expanded = expanded,
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
                .testTag(EditSportOsmStyleTestTags.FIELD)
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.testTag(EditSportOsmStyleTestTags.MENU)
        ) {
            OfflineMapStyleMenuEntries(
                inheritOptionText = inheritOptionText,
                selectedTheme = selectedTheme,
                onSelect = { theme ->
                    expanded = false
                    onSelectTheme(theme)
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OfflineMapStyleTextField(
    value: String,
    expanded: Boolean,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = {},
        readOnly = true,
        singleLine = true,
        label = {
            Text(
                text = stringResource(R.string.offline_map_theme_header),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Default.Palette,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
        modifier = modifier,
        colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors()
    )
}

@Composable
private fun OfflineMapStyleMenuEntries(
    inheritOptionText: String,
    selectedTheme: OfflineMapRenderTheme?,
    onSelect: (OfflineMapRenderTheme?) -> Unit
) {
    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = OSM_STYLE_DIVIDER_ALPHA)
    OfflineMapStyleMenuOption(
        title = inheritOptionText,
        subtitle = null,
        isSelected = selectedTheme == null,
        tag = EditSportOsmStyleTestTags.OPTION_INHERIT,
        onClick = { onSelect(null) }
    )
    HorizontalDivider(color = dividerColor)
    val presets = OfflineMapRenderTheme.BUILT_IN_PRESETS
    presets.forEachIndexed { index, preset ->
        OfflineMapStyleMenuOption(
            title = offlineMapRenderThemeLabel(preset),
            subtitle = offlineMapRenderThemeSubtitle(preset),
            isSelected = selectedTheme == preset,
            tag = EditSportOsmStyleTestTags.option(preset),
            onClick = { onSelect(preset) }
        )
        if (index < presets.lastIndex) {
            HorizontalDivider(color = dividerColor)
        }
    }
}

@Composable
private fun OfflineMapStyleMenuOption(
    title: String,
    subtitle: String?,
    isSelected: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = {
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        trailingIcon = if (isSelected) {
            {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        } else {
            null
        },
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        onClick = onClick,
        modifier = Modifier
            .then(
                if (isSelected) {
                    Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = TTAlpha.Subtle))
                } else {
                    Modifier
                }
            )
            .semantics { selected = isSelected }
            .testTag(tag)
    )
}

@Preview(showBackground = true, name = "OSM Map Style Inherit (Light)")
@Composable
private fun OfflineMapStyleDropdownInheritLightPreview() = ATrainingTrackerTheme {
    OfflineMapStyleDropdown(
        bSportType = BSportType.BIKE,
        selectedTheme = null,
        inheritedTheme = OfflineMapRenderTheme.CYCLING_GRAVEL,
        onSelectTheme = {}
    )
}

@Preview(showBackground = true, name = "OSM Map Style Override (Dark)")
@Composable
private fun OfflineMapStyleDropdownOverrideDarkPreview() = ATrainingTrackerTheme(darkTheme = true) {
    OfflineMapStyleDropdown(
        bSportType = BSportType.BIKE,
        selectedTheme = OfflineMapRenderTheme.HIKING_TRAIL,
        inheritedTheme = OfflineMapRenderTheme.CYCLING_GRAVEL,
        onSelectTheme = {}
    )
}