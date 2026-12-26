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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Modal bottom sheet for configuring wheel sensor mounting position (Front, Rear)
 * (`REQ-SEN-029`, `REQ-SEN-031`, `REQ-SEN-032`, `REQ-UI-2807`, `REQ-UI-2819.1`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WheelPositionSelectionDialog(
    equipmentName: String,
    sensorName: String,
    currentPosition: WheelPosition,
    isLinked: Boolean,
    onSelectPosition: (WheelPosition) -> Unit,
    onUnlink: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    conflictHints: Map<WheelPosition, String> = emptyMap()
) {
    AppModalBottomSheet(
        title = stringResource(R.string.equipment_wheel_position_title),
        icon = Icons.AutoMirrored.Filled.DirectionsBike,
        onDismissRequest = onDismiss,
        modifier = modifier.testTag("wheel_position_dialog"),
        actions = {
            WheelPositionSheetActions(
                isLinked = isLinked,
                onUnlink = onUnlink,
                onDismiss = onDismiss
            )
        }
    ) {
        val subtitle = listOf(equipmentName, sensorName).filter { it.isNotBlank() }.joinToString(" • ")
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            val options = listOf(
                Triple(WheelPosition.FRONT, R.string.equipment_wheel_position_front, "wheel_position_front"),
                Triple(WheelPosition.REAR, R.string.equipment_wheel_position_rear, "wheel_position_rear")
            )
            options.forEach { (pos, labelRes, tag) ->
                WheelPositionOptionRow(
                    label = stringResource(labelRes),
                    isSelected = isLinked && currentPosition == pos,
                    conflictingSensor = conflictHints[pos],
                    tag = tag,
                    onClick = { onSelectPosition(pos) }
                )
            }
        }
    }
}

@Composable
private fun WheelPositionSheetActions(
    isLinked: Boolean,
    onUnlink: () -> Unit,
    onDismiss: () -> Unit
) {
    if (isLinked) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("wheel_position_cancel")
            ) {
                Text(
                    text = stringResource(R.string.Cancel),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
            AppDialogActions.DestructiveConfirmButton(
                onClick = onUnlink,
                text = stringResource(R.string.equipment_wheel_position_unlink),
                modifier = Modifier
                    .weight(1f, fill = false)
                    .testTag("wheel_position_unlink")
            )
        }
    } else {
        AppDialogActions.CancelOnly(
            onCancel = onDismiss,
            cancelText = stringResource(R.string.Cancel),
            modifier = Modifier.testTag("wheel_position_cancel")
        )
    }
}

@Composable
private fun WheelPositionOptionRow(
    label: String,
    isSelected: Boolean,
    conflictingSensor: String?,
    tag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(
                selected = isSelected,
                onClick = onClick,
                role = Role.RadioButton
            )
            .testTag(tag)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = isSelected,
            onClick = null
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge
            )
            if (!conflictingSensor.isNullOrBlank()) {
                Text(
                    text = stringResource(
                        R.string.equipment_wheel_position_conflict_swap,
                        conflictingSensor
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.testTag("${tag}_conflict")
                )
            }
        }
    }
}

@Preview(showBackground = true, name = "Wheel Position Sheet Light")
@Composable
private fun WheelPositionSelectionDialogLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        WheelPositionSelectionDialog(
            equipmentName = "Gravel Bike",
            sensorName = "Speed Sensor 2",
            currentPosition = WheelPosition.FRONT,
            isLinked = true,
            conflictHints = mapOf(WheelPosition.REAR to "Wahoo Rear"),
            onSelectPosition = {},
            onUnlink = {},
            onDismiss = {}
        )
    }
}

@Preview(showBackground = true, name = "Wheel Position Sheet Dark")
@Composable
private fun WheelPositionSelectionDialogDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        WheelPositionSelectionDialog(
            equipmentName = "Gravel Bike",
            sensorName = "Speed Sensor 2",
            currentPosition = WheelPosition.FRONT,
            isLinked = true,
            conflictHints = mapOf(WheelPosition.REAR to "Wahoo Rear"),
            onSelectPosition = {},
            onUnlink = {},
            onDismiss = {}
        )
    }
}

@Preview(showBackground = true, name = "Wheel Position Sheet AMOLED")
@Composable
private fun WheelPositionSelectionDialogAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        WheelPositionSelectionDialog(
            equipmentName = "Gravel Bike",
            sensorName = "Speed Sensor 2",
            currentPosition = WheelPosition.REAR,
            isLinked = true,
            conflictHints = mapOf(WheelPosition.FRONT to "Garmin Front"),
            onSelectPosition = {},
            onUnlink = {},
            onDismiss = {}
        )
    }
}

@Preview(showBackground = true, name = "Wheel Position Sheet Unlinked")
@Composable
private fun WheelPositionSelectionDialogUnlinkedPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        WheelPositionSelectionDialog(
            equipmentName = "Road Bike",
            sensorName = "Wahoo Speed",
            currentPosition = WheelPosition.UNSPECIFIED,
            isLinked = false,
            conflictHints = emptyMap(),
            onSelectPosition = {},
            onUnlink = {},
            onDismiss = {}
        )
    }
}
