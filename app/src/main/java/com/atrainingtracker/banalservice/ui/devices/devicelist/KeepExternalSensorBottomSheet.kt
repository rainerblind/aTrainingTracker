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

package com.atrainingtracker.banalservice.ui.devices.devicelist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.trainingtracker.monetization.SensorQuotaReconciliationManager
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Bottom popup presented when an athlete is on the base version with > 1 paired external (BLE/ANT+)
 * sensor (REQ-SET-084.5, REQ-SET-084.8, REQ-UI-149, ATT-9931).
 * Guides the athlete to select 1 active external sensor to keep via single-select [RadioButton] rows
 * and Rule 73 vertically stacked full-width CTAs, non-destructively unpairing excess external sensors
 * while leaving all internal smartphone sensors and equipment/calibration data untouched.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeepExternalSensorBottomSheet(
    currentlyPairedDevices: List<DeviceUiData>,
    defaultKeepDeviceIds: Set<Long>,
    onConfirmSelection: (selectedIds: Set<Long>) -> Unit,
    onNavigateToSupporter: () -> Unit,
    onDismiss: () -> Unit,
    showFreeTrialHint: Boolean = false
) {
    val defaultId = remember(currentlyPairedDevices, defaultKeepDeviceIds) {
        defaultKeepDeviceIds.firstOrNull { id -> currentlyPairedDevices.any { it.id == id } }
            ?: currentlyPairedDevices.firstOrNull()?.id
            ?: -1L
    }
    var selectedId by remember(currentlyPairedDevices, defaultKeepDeviceIds) {
        mutableStateOf(defaultId)
    }

    AppModalBottomSheet(
        title = stringResource(R.string.keep_two_sensors_title),
        onDismissRequest = onDismiss,
        icon = Icons.Default.Devices,
        actions = null
    ) {
        KeepExternalSensorSheetBody(
            currentlyPairedDevices = currentlyPairedDevices,
            defaultId = defaultId,
            selectedId = selectedId,
            onSelectId = { selectedId = it },
            onConfirmSelection = onConfirmSelection,
            onNavigateToSupporter = onNavigateToSupporter,
            onDismiss = onDismiss,
            showFreeTrialHint = showFreeTrialHint
        )
    }
}

@Composable
internal fun KeepExternalSensorSheetBody(
    currentlyPairedDevices: List<DeviceUiData>,
    defaultId: Long,
    selectedId: Long,
    onSelectId: (Long) -> Unit,
    onConfirmSelection: (selectedIds: Set<Long>) -> Unit,
    onNavigateToSupporter: () -> Unit,
    onDismiss: () -> Unit,
    showFreeTrialHint: Boolean = false
) {
    val selectedCount = if (selectedId != -1L) 1 else 0
    Text(
        text = stringResource(R.string.keep_two_sensors_message),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Text(
        text = stringResource(
            R.string.keep_two_sensors_selection_header,
            selectedCount,
            SensorQuotaReconciliationManager.MAX_FREE_EXTERNAL_PAIRED_DEVICES
        ),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold
    )
    currentlyPairedDevices.forEach { device ->
        QuotaSensorChoiceRow(
            deviceName = device.deviceName,
            isSelected = device.id == selectedId,
            isRecommended = device.id == defaultId,
            onSelect = { onSelectId(device.id) }
        )
    }
    Spacer(modifier = Modifier.height(4.dp))
    if (showFreeTrialHint) {
        QuotaFreeTrialHintBanner()
    }
    // Stacked Full-Width Action Buttons (Rule 73 / REQ-SET-084.8 / ATT-9931)
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = { if (selectedId != -1L) onConfirmSelection(setOf(selectedId)) },
            enabled = selectedId != -1L,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = stringResource(R.string.keep_two_sensors_action_confirm))
        }
        FilledTonalButton(
            onClick = { onDismiss(); onNavigateToSupporter() },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = stringResource(R.string.keep_two_sensors_action_unlock))
        }
    }
}

@Composable
internal fun QuotaSensorChoiceRow(
    deviceName: String,
    isSelected: Boolean,
    isRecommended: Boolean,
    onSelect: () -> Unit
) {
    val rowColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onSelect),
        shape = RoundedCornerShape(8.dp),
        color = rowColor
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(selected = isSelected, onClick = onSelect)
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = deviceName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                )
                if (isRecommended) {
                    Text(
                        text = stringResource(R.string.supporter_recommended_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
internal fun QuotaFreeTrialHintBanner() {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = stringResource(R.string.supporter_trial_dialog_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
    Spacer(modifier = Modifier.height(4.dp))
}

private const val PREVIEW_RADAR_DEVICE_ID = 3L
private const val PREVIEW_BATTERY_PERCENT = 85

private fun previewExternalSensor(
    id: Long,
    protocol: Protocol,
    type: DeviceType,
    manufacturer: String,
    name: String,
    connected: Boolean
) = DeviceUiData(
    id = id, protocol = protocol, deviceType = type, lastSeen = null, manufacturer = manufacturer,
    deviceName = name, isPaired = true, linkedEquipment = emptyList(), availableEquipment = emptyList(),
    powerFeaturesFlags = null, batteryPercentage = PREVIEW_BATTERY_PERCENT, linkedSportTypes = emptyList(),
    deviceTypeIconRes = 0, batteryStatusIconRes = 0, onEquipmentResId = 0, wheelCircumference = null,
    calibrationFactor = null, powerFeatures = null, isConnected = connected, mainValue = null,
    allValues = null, isNewlyDiscovered = false
)

@Preview(name = "Light Mode")
@Preview(name = "Dark Mode", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun KeepExternalSensorBottomSheetPreview() {
    val sampleDevices = listOf(
        previewExternalSensor(1L, Protocol.BLUETOOTH_LE, DeviceType.HRM, "Polar", "Polar H10", true),
        previewExternalSensor(2L, Protocol.ANT_PLUS, DeviceType.BIKE_POWER, "Stages", "Stages Power LR", false),
        previewExternalSensor(
            PREVIEW_RADAR_DEVICE_ID,
            Protocol.BLUETOOTH_LE,
            DeviceType.BIKE_RADAR,
            "Garmin",
            "Varia RTL515",
            false
        )
    )
    ATrainingTrackerTheme {
        KeepExternalSensorBottomSheet(
            currentlyPairedDevices = sampleDevices,
            defaultKeepDeviceIds = setOf(1L),
            onConfirmSelection = {},
            onNavigateToSupporter = {},
            onDismiss = {}
        )
    }
}
