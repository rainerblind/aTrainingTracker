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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */


package com.atrainingtracker.trainingtracker.ui.equipment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.devicedata.SimpleSensorInfo
import com.atrainingtracker.banalservice.ui.devices.devicedata.isWheelSpeedSensor
import com.atrainingtracker.trainingtracker.database.FootPodCalibrationRecord
import com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource

private const val PREVIEW_EDIT_WORKOUTS = 150
private const val PREVIEW_FRAME_ROAD = 3
private const val PREVIEW_FRAME_CROSS = 2
private const val PREVIEW_SENSOR_REAR_ID = 3L
private const val PREVIEW_SENSOR_POWER_ID = 4L

internal data class SensorSummaryLabels(
    val front: String,
    val rear: String,
    val unspecified: String,
    val empty: String
)

/**
 * Computes conflict swap hints for [WheelPositionSelectionDialog] from other currently selected
 * wheel speed sensors on the same bike (`REQ-SEN-035.1`).
 */
internal fun computeWheelPositionConflictHints(
    targetSensorId: Long,
    selectedSensorIds: Set<Long>,
    draftWheelPositions: Map<Long, WheelPosition>,
    allSensors: List<SimpleSensorInfo>
): Map<WheelPosition, String> {
    val hints = mutableMapOf<WheelPosition, String>()
    selectedSensorIds
        .asSequence()
        .filter { it != targetSensorId }
        .forEach { sensorId ->
            val pos = draftWheelPositions[sensorId]
            if (pos == WheelPosition.FRONT || pos == WheelPosition.REAR) {
                val sensorName = allSensors.firstOrNull { it.id == sensorId }?.name
                if (!sensorName.isNullOrBlank() && !hints.containsKey(pos)) {
                    hints[pos] = sensorName
                }
            }
        }
    return hints
}

/**
 * Applies a draft wheel mounting position selection for [targetSensorId] on a bike, resolving
 * Front/Rear slot conflicts identically to `EquipmentRepository.setWheelSensorLink()`
 * (`REQ-SEN-035.1`): swaps 2 sensors, moves a single displaced sensor to the free opposite wheel,
 * or demotes the displaced sensor to [WheelPosition.UNSPECIFIED] when both Front and Rear are taken.
 */
internal fun applyDraftWheelPositionSelection(
    targetSensorId: Long,
    targetPosition: WheelPosition,
    selectedSensorIds: Set<Long>,
    draftWheelPositions: Map<Long, WheelPosition>
): Pair<Set<Long>, Map<Long, WheelPosition>> {
    val nextSelected = selectedSensorIds + targetSensorId
    val nextPositions = draftWheelPositions.filterKeys { it in nextSelected }.toMutableMap()

    if (targetPosition == WheelPosition.FRONT || targetPosition == WheelPosition.REAR) {
        val conflictingId = nextPositions.entries.firstOrNull {
            it.key != targetSensorId && it.key in nextSelected && it.value == targetPosition
        }?.key
        if (conflictingId != null) {
            nextPositions[conflictingId] = resolveDisplacedWheelPosition(
                targetSensorId = targetSensorId,
                conflictingId = conflictingId,
                targetPosition = targetPosition,
                nextSelected = nextSelected,
                nextPositions = nextPositions
            )
        }
    }

    nextPositions[targetSensorId] = targetPosition
    return nextSelected to nextPositions.toMap()
}

private fun resolveDisplacedWheelPosition(
    targetSensorId: Long,
    conflictingId: Long,
    targetPosition: WheelPosition,
    nextSelected: Set<Long>,
    nextPositions: Map<Long, WheelPosition>
): WheelPosition {
    val oldPositionOfTarget = nextPositions[targetSensorId] ?: WheelPosition.UNSPECIFIED
    if (oldPositionOfTarget == WheelPosition.FRONT || oldPositionOfTarget == WheelPosition.REAR) {
        return oldPositionOfTarget
    }
    val opposite = if (targetPosition == WheelPosition.FRONT) WheelPosition.REAR else WheelPosition.FRONT
    val oppositeTaken = nextPositions.entries.any {
        it.key != targetSensorId &&
            it.key != conflictingId &&
            it.key in nextSelected &&
            it.value == opposite
    }
    return if (oppositeTaken) WheelPosition.UNSPECIFIED else opposite
}

/**
 * Formats the collapsed Linked Sensors summary text in [EditEquipmentDialog], appending localized
 * wheel mounting positions for selected wheel speed sensors on bikes (`REQ-SEN-035.2`).
 */
internal fun formatSensorSummaryText(
    allSensors: List<SimpleSensorInfo>,
    selectedIds: Set<Long>,
    wheelPositions: Map<Long, WheelPosition>,
    isBike: Boolean,
    labels: SensorSummaryLabels
): String {
    val selected = allSensors.filter { selectedIds.contains(it.id) }
    if (selected.isEmpty()) return labels.empty
    return selected.joinToString(", ") { sensor ->
        val isWheel = isBike && sensor.deviceType != null && isWheelSpeedSensor(sensor.deviceType)
        if (!isWheel) {
            sensor.name
        } else {
            val posLabel = when (wheelPositions[sensor.id] ?: WheelPosition.UNSPECIFIED) {
                WheelPosition.FRONT -> labels.front
                WheelPosition.REAR -> labels.rear
                WheelPosition.UNSPECIFIED -> labels.unspecified
            }
            "${sensor.name} ($posLabel)"
        }
    }
}

internal fun filterCompatibleSensors(
    availableSensors: List<SimpleSensorInfo>,
    isBike: Boolean
): List<SimpleSensorInfo> {
    val sportType = if (isBike) BSportType.BIKE else BSportType.RUN
    val filtered = availableSensors.filter { sensor ->
        val deviceType = sensor.deviceType ?: return@filter false
        if (!DeviceDataRepository.supportsEquipmentLinking(null, deviceType)) return@filter false
        val matchesSport = if (isBike) {
            DeviceDataRepository.isBikeSensor(deviceType)
        } else {
            DeviceDataRepository.isRunSensor(deviceType)
        }
        matchesSport || DeviceDataRepository.isSharedSensor(deviceType)
    }
    return EquipmentSensorOrdering.sortSensors(filtered, sportType)
}

private fun <T> Set<T>.toggleSelection(item: T): Set<T> =
    if (item in this) this - item else this + item

private class EditEquipmentDraftState(item: EquipmentItem) {
    var name by mutableStateOf(item.name)
    var nameTouched by mutableStateOf(false)
    var frameType by mutableStateOf(item.frameType)
    var selectedSensorIds by mutableStateOf(item.linkedDeviceIds.toSet())
    var draftWheelPositions by mutableStateOf(
        item.linkedDeviceWheelPositions.filterKeys { it in item.linkedDeviceIds }
    )
    var selectedSportTypeIds by mutableStateOf(item.linkedSportTypeIds.toSet())
    var isRetired by mutableStateOf(item.isRetired)
    var wheelDialogSensor by mutableStateOf<SimpleSensorInfo?>(null)

    val trimmedName: String get() = name.trim()
    val isNameValid: Boolean get() = trimmedName.isNotEmpty()

    fun toUpdatedItem(base: EquipmentItem): EquipmentItem = base.copy(
        name = trimmedName,
        frameType = frameType,
        linkedDeviceIds = selectedSensorIds.toList(),
        linkedSportTypeIds = selectedSportTypeIds.toList(),
        isRetired = isRetired,
        linkedDeviceWheelPositions = draftWheelPositions.filterKeys { it in selectedSensorIds }
    )
}

/**
 * Modernized bottom sheet dialog for configuring equipment (bikes, shoes, sensors, sport links)
 * (REQ-UI-149, TST-UI-102, REQ-UI-511, REQ-SEN-035).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditEquipmentDialog(
    item: EquipmentItem,
    availableSensors: List<SimpleSensorInfo>,
    availableSportTypes: List<SimpleSportTypeInfo>,
    historyRecords: List<WheelCircumferenceRecord> = emptyList(),
    footPodHistoryRecords: List<FootPodCalibrationRecord> = emptyList(),
    onResetBaseline: (() -> Unit)? = null,
    onConfirm: (EquipmentItem) -> Unit,
    onDismiss: () -> Unit
) {
    val draft = remember(item.id) { EditEquipmentDraftState(item) }
    val iconRes = if (item.isBike) BSportType.BIKE.iconResId else BSportType.RUN.iconResId
    val compatibleSensors = remember(availableSensors, item.isBike) {
        filterCompatibleSensors(availableSensors, item.isBike)
    }

    AppModalBottomSheet(
        onDismissRequest = onDismiss,
        title = stringResource(id = R.string.equipment_configure_equipment),
        iconPainter = safePainterResource(id = iconRes),
        iconTint = Color.Unspecified,
        actions = {
            AppDialogActions.SaveCancel(
                onSave = { if (draft.isNameValid) onConfirm(draft.toUpdatedItem(item)) },
                onCancel = onDismiss,
                saveText = stringResource(R.string.save),
                saveEnabled = draft.isNameValid
            )
        }
    ) {
        EditEquipmentFormBody(
            item = item,
            draft = draft,
            availableSportTypes = availableSportTypes,
            compatibleSensors = compatibleSensors,
            historyRecords = historyRecords,
            footPodHistoryRecords = footPodHistoryRecords,
            onResetBaseline = onResetBaseline
        )
    }

    draft.wheelDialogSensor?.let { sensor ->
        EditEquipmentWheelPositionSheet(
            equipmentName = draft.name.ifBlank { item.name },
            sensor = sensor,
            compatibleSensors = compatibleSensors,
            draft = draft
        )
    }
}

@Composable
private fun EditEquipmentFormBody(
    item: EquipmentItem,
    draft: EditEquipmentDraftState,
    availableSportTypes: List<SimpleSportTypeInfo>,
    compatibleSensors: List<SimpleSensorInfo>,
    historyRecords: List<WheelCircumferenceRecord>,
    footPodHistoryRecords: List<FootPodCalibrationRecord>,
    onResetBaseline: (() -> Unit)?
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        EditEquipmentNameField(draft = draft)
        if (item.isBike) {
            BikeTypeSelector(selectedType = draft.frameType, onTypeSelected = { draft.frameType = it })
        }
        MultiSelectSportTypeSpinner(
            allSportTypes = availableSportTypes,
            selectedIds = draft.selectedSportTypeIds,
            onToggleSportType = { id -> draft.selectedSportTypeIds = draft.selectedSportTypeIds.toggleSelection(id) }
        )
        if (compatibleSensors.isNotEmpty()) {
            MultiSelectSensorSpinner(
                allSensors = compatibleSensors,
                selectedIds = draft.selectedSensorIds,
                onToggleSensor = { id -> draft.selectedSensorIds = draft.selectedSensorIds.toggleSelection(id) },
                wheelPositions = draft.draftWheelPositions,
                isBike = item.isBike,
                onWheelSensorClick = { draft.wheelDialogSensor = it }
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = stringResource(id = R.string.equipment_retired), style = MaterialTheme.typography.bodyLarge)
            Switch(checked = draft.isRetired, onCheckedChange = { draft.isRetired = it })
        }
        EquipmentHistoryChartSection(
            equipmentId = item.id,
            isBike = item.isBike,
            historyRecords = historyRecords,
            footPodHistoryRecords = footPodHistoryRecords,
            onResetBaseline = onResetBaseline
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun EditEquipmentNameField(draft: EditEquipmentDraftState) {
    val showNameError = draft.nameTouched && !draft.isNameValid
    OutlinedTextField(
        value = draft.name,
        onValueChange = {
            draft.name = it
            draft.nameTouched = true
        },
        label = { Text(stringResource(id = R.string.name)) },
        isError = showNameError,
        supportingText = if (showNameError) {
            { Text(stringResource(id = R.string.equipment_name_required)) }
        } else {
            null
        },
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("edit_equipment_name_field")
    )
}

@Composable
private fun EditEquipmentWheelPositionSheet(
    equipmentName: String,
    sensor: SimpleSensorInfo,
    compatibleSensors: List<SimpleSensorInfo>,
    draft: EditEquipmentDraftState
) {
    val conflictHints = computeWheelPositionConflictHints(
        targetSensorId = sensor.id,
        selectedSensorIds = draft.selectedSensorIds,
        draftWheelPositions = draft.draftWheelPositions,
        allSensors = compatibleSensors
    )
    WheelPositionSelectionDialog(
        equipmentName = equipmentName,
        sensorName = sensor.name,
        currentPosition = draft.draftWheelPositions[sensor.id] ?: WheelPosition.UNSPECIFIED,
        isLinked = draft.selectedSensorIds.contains(sensor.id),
        conflictHints = conflictHints,
        onSelectPosition = { position ->
            val (nextSelected, nextPositions) = applyDraftWheelPositionSelection(
                targetSensorId = sensor.id,
                targetPosition = position,
                selectedSensorIds = draft.selectedSensorIds,
                draftWheelPositions = draft.draftWheelPositions
            )
            draft.selectedSensorIds = nextSelected
            draft.draftWheelPositions = nextPositions
            draft.wheelDialogSensor = null
        },
        onUnlink = {
            draft.selectedSensorIds = draft.selectedSensorIds - sensor.id
            draft.draftWheelPositions = draft.draftWheelPositions - sensor.id
            draft.wheelDialogSensor = null
        },
        onDismiss = { draft.wheelDialogSensor = null }
    )
}

@Composable
private fun EquipmentHistoryChartSection(
    equipmentId: Long,
    isBike: Boolean,
    historyRecords: List<WheelCircumferenceRecord>,
    footPodHistoryRecords: List<FootPodCalibrationRecord>,
    onResetBaseline: (() -> Unit)?
) {
    if (isBike) {
        if (equipmentId > 0L && onResetBaseline != null) {
            WheelCircumferenceHistoryChart(
                historyRecords = historyRecords,
                onResetBaseline = onResetBaseline
            )
        }
    } else if (footPodHistoryRecords.isNotEmpty()) {
        FootPodCalibrationHistoryChart(historyRecords = footPodHistoryRecords)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultiSelectSportTypeSpinner(
    allSportTypes: List<SimpleSportTypeInfo>,
    selectedIds: Set<Long>,
    onToggleSportType: (Long) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    // UI Label: Show names of selected sport types
    val displayText = allSportTypes
        .filter { selectedIds.contains(it.id) }
        .joinToString(", ") { it.name }
        .ifEmpty { stringResource(R.string.equipment_no_sports_linked) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded }
    ) {
        OutlinedTextField(
            value = displayText,
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.equipment_linked_sport_types)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
        )

        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            allSportTypes.forEach { sport ->
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = selectedIds.contains(sport.id), onCheckedChange = null)
                            Text(sport.name, modifier = Modifier.padding(start = 8.dp))
                        }
                    },
                    onClick = { onToggleSportType(sport.id) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultiSelectSensorSpinner(
    allSensors: List<SimpleSensorInfo>,
    selectedIds: Set<Long>,
    onToggleSensor: (Long) -> Unit,
    wheelPositions: Map<Long, WheelPosition> = emptyMap(),
    isBike: Boolean = false,
    onWheelSensorClick: ((SimpleSensorInfo) -> Unit)? = null
) {
    var expanded by remember { mutableStateOf(false) }

    val labels = SensorSummaryLabels(
        front = stringResource(R.string.equipment_wheel_position_front),
        rear = stringResource(R.string.equipment_wheel_position_rear),
        unspecified = stringResource(R.string.equipment_wheel_position_unspecified),
        empty = stringResource(R.string.equipment_no_sports_linked)
    )
    val displayText = formatSensorSummaryText(
        allSensors = allSensors,
        selectedIds = selectedIds,
        wheelPositions = wheelPositions,
        isBike = isBike,
        labels = labels
    )

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded }
    ) {
        OutlinedTextField(
            value = displayText,
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.equipment_linked_sensors)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
                .testTag("edit_equipment_sensor_field")
        )

        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            allSensors.forEach { sensor ->
                SensorDropdownItem(
                    sensor = sensor,
                    isSelected = selectedIds.contains(sensor.id),
                    isBike = isBike,
                    position = wheelPositions[sensor.id] ?: WheelPosition.UNSPECIFIED,
                    labels = labels,
                    onClick = {
                        val isWheelSensor = isBike && sensor.deviceType != null &&
                            isWheelSpeedSensor(sensor.deviceType)
                        if (isWheelSensor && onWheelSensorClick != null) {
                            expanded = false
                            onWheelSensorClick(sensor)
                        } else {
                            onToggleSensor(sensor.id)
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun SensorDropdownItem(
    sensor: SimpleSensorInfo,
    isSelected: Boolean,
    isBike: Boolean,
    position: WheelPosition,
    labels: SensorSummaryLabels,
    onClick: () -> Unit
) {
    val isWheelSensor = isBike && sensor.deviceType != null && isWheelSpeedSensor(sensor.deviceType)
    DropdownMenuItem(
        modifier = Modifier.testTag("edit_equipment_sensor_row_${sensor.id}"),
        text = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Checkbox(checked = isSelected, onCheckedChange = null)
                if (isWheelSensor) {
                    WheelSensorRowContent(
                        sensor = sensor,
                        isSelected = isSelected,
                        position = position,
                        labels = labels
                    )
                } else {
                    Text(
                        text = sensor.name,
                        modifier = Modifier.padding(start = 8.dp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        onClick = onClick
    )
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.WheelSensorRowContent(
    sensor: SimpleSensorInfo,
    isSelected: Boolean,
    position: WheelPosition,
    labels: SensorSummaryLabels
) {
    val posLabel = when (position) {
        WheelPosition.FRONT -> labels.front
        WheelPosition.REAR -> labels.rear
        WheelPosition.UNSPECIFIED -> labels.unspecified
    }
    Column(
        modifier = Modifier
            .weight(1f)
            .padding(start = 8.dp, end = 8.dp)
    ) {
        Text(
            text = sensor.name,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (isSelected) {
            Text(
                text = posLabel,
                style = MaterialTheme.typography.bodySmall,
                color = if (position == WheelPosition.UNSPECIFIED) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.primary
                }
            )
        }
    }
    if (isSelected && (position == WheelPosition.FRONT || position == WheelPosition.REAR)) {
        val badgeRes = if (position == WheelPosition.FRONT) {
            R.string.equipment_wheel_position_front_badge
        } else {
            R.string.equipment_wheel_position_rear_badge
        }
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.testTag("edit_equipment_sensor_badge_${sensor.id}")
        ) {
            Text(
                text = stringResource(badgeRes),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}

private fun previewMockBike(): EquipmentItem = EquipmentItem(
    id = 1,
    name = "Specialized Roubaix",
    linkedDeviceIds = listOf(1, 2, PREVIEW_SENSOR_REAR_ID),
    linkedDeviceNames = "Garmin HRM, Wahoo Front, Sigma Rear",
    linkedSportTypeIds = listOf(1),
    linkedSportTypeNames = "Ride",
    frameType = PREVIEW_FRAME_ROAD,
    firstUsed = "2023-01-15",
    lastUsed = "2024-03-08",
    statsData = StatsData(
        primaryTitle = "Specialized Roubaix",
        secondaryTitle = "Gesamt",
        totalWorkouts = PREVIEW_EDIT_WORKOUTS,
        totalDistanceWithUnits = "4.500 km",
        timeWithUnits = "120:30 h",
        totalAscentWithUnits = "25.000 m"
    ),
    stravaName = "Specialized Roubaix",
    stravaId = "12345678",
    linkedDeviceWheelPositions = mapOf(
        2L to WheelPosition.FRONT,
        PREVIEW_SENSOR_REAR_ID to WheelPosition.REAR
    )
)

private fun previewMockSensors(): List<SimpleSensorInfo> = listOf(
    SimpleSensorInfo(1, "Garmin Tempe", DeviceType.ENVIRONMENT),
    SimpleSensorInfo(2, "Wahoo Speed", DeviceType.BIKE_SPEED),
    SimpleSensorInfo(PREVIEW_SENSOR_REAR_ID, "Sigma Speed+Cad", DeviceType.BIKE_SPEED_AND_CADENCE),
    SimpleSensorInfo(PREVIEW_SENSOR_POWER_ID, "Stages Power", DeviceType.BIKE_POWER)
)

@Preview(showBackground = true, name = "Edit Bike Wheel Positions Light")
@Composable
private fun PreviewEditEquipmentDialogLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        EditEquipmentDialog(
            item = previewMockBike(),
            onResetBaseline = {},
            onDismiss = {},
            onConfirm = {},
            availableSensors = previewMockSensors(),
            availableSportTypes = emptyList()
        )
    }
}

@Preview(showBackground = true, name = "Edit Bike Wheel Positions Dark")
@Composable
private fun PreviewEditEquipmentDialogDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        EditEquipmentDialog(
            item = previewMockBike(),
            onResetBaseline = {},
            onDismiss = {},
            onConfirm = {},
            availableSensors = previewMockSensors(),
            availableSportTypes = emptyList()
        )
    }
}

@Preview(showBackground = true, name = "Edit Bike Wheel Positions AMOLED")
@Composable
private fun PreviewEditEquipmentDialogAmoled() {
    val mockBike = EquipmentItem(
        id = 1,
        name = "Canyon Grail",
        linkedDeviceIds = listOf(2),
        linkedDeviceNames = "Wahoo Speed",
        linkedSportTypeIds = emptyList(),
        linkedSportTypeNames = "",
        frameType = PREVIEW_FRAME_CROSS,
        firstUsed = null,
        lastUsed = null,
        statsData = StatsData("", "", 0, "0 km", "0 h", "0 m"),
        stravaName = null,
        stravaId = null,
        linkedDeviceWheelPositions = mapOf(2L to WheelPosition.FRONT)
    )
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        EditEquipmentDialog(
            item = mockBike,
            onResetBaseline = {},
            onDismiss = {},
            onConfirm = {},
            availableSensors = listOf(SimpleSensorInfo(2, "Wahoo Speed", DeviceType.BIKE_SPEED)),
            availableSportTypes = emptyList()
        )
    }
}

@Preview(showBackground = true, name = "Edit New Shoe Empty")
@Composable
private fun PreviewEditEquipmentDialogEmpty() {
    val emptyShoe = EquipmentItem(
        id = -1,
        name = "",
        linkedDeviceIds = emptyList(),
        linkedDeviceNames = "",
        linkedSportTypeIds = emptyList(),
        linkedSportTypeNames = "",
        frameType = 0,
        firstUsed = null,
        lastUsed = null,
        statsData = StatsData("", "", 0, "0 km", "0 h", "0 m"),
        stravaName = null,
        stravaId = null,
        sportType = BSportType.RUN
    )
    ATrainingTrackerTheme(darkTheme = false) {
        EditEquipmentDialog(
            item = emptyShoe,
            onDismiss = {},
            onConfirm = {},
            availableSensors = emptyList(),
            availableSportTypes = emptyList()
        )
    }
}

