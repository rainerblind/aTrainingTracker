/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * GPLv3+ (https://www.gnu.org/licenses/gpl-3.0)
 */

package com.atrainingtracker.trainingtracker.migration

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Dialog mapping imported `.attbackup` sport types and equipment to local entities (`REQ-MIG-067.5`).
 * Loads local lists off-Main with nullable `Rule 82` hydration, keys state to [analysis]/item IDs,
 * preserves user edits, and disables confirmation until loaded.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportMappingDialog(
    analysis: ImportEngine.AnalysisResult,
    onConfirm: (Map<Long, Long>, Map<Long, Long>) -> Unit,
    onDismiss: () -> Unit,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    val context = LocalContext.current
    val localSportTypes by produceState<List<SimpleSportTypeInfo>?>(null, context, ioDispatcher) {
        val repository = SportTypesRepository.getInstance(context)
        value = withContext(ioDispatcher) { repository.getSportTypes(null) }
        SportTypesRepository.sportTypesChanged.collect {
            value = withContext(ioDispatcher) { repository.getSportTypes(null) }
        }
    }
    val localEquipment by produceState<List<EquipmentDbHelper.EquipmentData>?>(null, context, ioDispatcher) {
        value = withContext(ioDispatcher) { EquipmentRepository.getInstance(context).equipmentItems }
    }
    val sportMapping = remember(analysis) { mutableStateMapOf<Long, Long>() }
    val equipMapping = remember(analysis) { mutableStateMapOf<Long, Long>() }
    val userEditedSportIds = remember(analysis) { mutableSetOf<Long>() }
    val userEditedEquipIds = remember(analysis) { mutableSetOf<Long>() }

    LaunchedEffect(analysis, localSportTypes) {
        val loaded = localSportTypes ?: return@LaunchedEffect
        analysis.sportTypes.forEach { source ->
            if (source.id !in userEditedSportIds) {
                val match = loaded.find { it.name.equals(source.name, ignoreCase = true) }
                sportMapping[source.id] = match?.id
                    ?: withContext(ioDispatcher) { SportTypesRepository.getSportTypeId(source.bSportType) }
            }
        }
    }
    LaunchedEffect(analysis, localEquipment) {
        val loaded = localEquipment ?: return@LaunchedEffect
        analysis.equipment.forEach { source ->
            if (source.id !in userEditedEquipIds) {
                equipMapping[source.id] = loaded.find { it.name.equals(source.name, ignoreCase = true) }?.id ?: -1L
            }
        }
    }
    val ready = localSportTypes != null && localEquipment != null &&
        analysis.sportTypes.all { it.id in sportMapping } && analysis.equipment.all { it.id in equipMapping }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp,
        title = { Text(stringResource(R.string.import_map_data_title)) },
        text = {
            ImportMappingDialogBody(
                analysis, localSportTypes.orEmpty(), localEquipment.orEmpty(), sportMapping, equipMapping,
                onSelectSport = { id, target -> userEditedSportIds.add(id); sportMapping[id] = target },
                onSelectEquip = { id, target -> userEditedEquipIds.add(id); equipMapping[id] = target }
            )
        },
        confirmButton = {
            Button(onClick = { onConfirm(sportMapping.toMap(), equipMapping.toMap()) }, enabled = ready) {
                Text(stringResource(R.string.OK))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
private fun ImportMappingDialogBody(
    analysis: ImportEngine.AnalysisResult, localSportTypes: List<SimpleSportTypeInfo>,
    localEquipment: List<EquipmentDbHelper.EquipmentData>, sportMapping: Map<Long, Long>,
    equipMapping: Map<Long, Long>, onSelectSport: (Long, Long) -> Unit, onSelectEquip: (Long, Long) -> Unit
) {
    val sportOptions = localSportTypes.map { it.id to it.name }
    val equipOptions = listOf(-1L to stringResource(R.string.none)) + localEquipment.map { it.id to it.name }
    val headerStyle = MaterialTheme.typography.titleMedium
    Column(
        Modifier.verticalScroll(rememberScrollState()).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (analysis.sportTypes.isNotEmpty()) {
            Text(stringResource(R.string.sport_types), style = headerStyle, fontWeight = FontWeight.Bold)
            analysis.sportTypes.forEach { source ->
                key(source.id) {
                    MappingDropdownRow(
                        analysis to source.id, "${source.name} (${source.bSportType})", sportOptions,
                        sportMapping[source.id], stringResource(R.string.unknown)
                    ) { onSelectSport(source.id, it) }
                }
            }
        }
        if (analysis.equipment.isNotEmpty()) {
            HorizontalDivider()
            Text(stringResource(R.string.equipment), style = headerStyle, fontWeight = FontWeight.Bold)
            analysis.equipment.forEach { source ->
                key(source.id) {
                    MappingDropdownRow(
                        analysis to source.id, "${source.name} (${source.bSportType})", equipOptions,
                        equipMapping[source.id], stringResource(R.string.none)
                    ) { onSelectEquip(source.id, it) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MappingDropdownRow(
    stateKey: Any, label: String, options: List<Pair<Long, String>>,
    selectedId: Long?, fallbackLabel: String, onSelect: (Long) -> Unit
) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium)
        var expanded by remember(stateKey) { mutableStateOf(false) }
        val currentLabel = options.find { it.first == selectedId }?.second ?: fallbackLabel
        val surfaceColor = MaterialTheme.colorScheme.surface
        ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
            TextField(
                value = currentLabel, onValueChange = {}, readOnly = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                colors = ExposedDropdownMenuDefaults.textFieldColors(
                    focusedContainerColor = surfaceColor, unfocusedContainerColor = surfaceColor
                )
            )
            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { (id, optionLabel) ->
                    DropdownMenuItem(text = { Text(optionLabel) }, onClick = { onSelect(id); expanded = false })
                }
            }
        }
    }
}
