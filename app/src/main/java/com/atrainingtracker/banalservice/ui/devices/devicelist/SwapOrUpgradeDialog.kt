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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet

/**
 * Bottom popup presented when a base version athlete attempts to pair a 2nd external (BLE/ANT+)
 * sensor (REQ-SET-084, REQ-UI-149, ATT-5661, ATT-9931).
 * Allows a 1-tap atomic swap with an existing paired external sensor (with smart recommendation)
 * or navigation to the Supporter screen ("Support Development" / REQ-SET-084.4).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwapOrUpgradeDialog(
    candidateDevice: DeviceUiData,
    currentlyPairedDevices: List<DeviceUiData>,
    recommendedUnpairDeviceId: Long,
    onSwapConfirmed: (unpairDeviceId: Long, pairDeviceId: Long) -> Unit,
    onNavigateToSupporter: () -> Unit,
    onDismiss: () -> Unit,
    showFreeTrialHint: Boolean = false
) {
    var selectedUnpairId by remember(candidateDevice.id, currentlyPairedDevices) {
        mutableStateOf(
            if (currentlyPairedDevices.any { it.id == recommendedUnpairDeviceId }) {
                recommendedUnpairDeviceId
            } else {
                currentlyPairedDevices.firstOrNull()?.id ?: -1L
            }
        )
    }

    AppModalBottomSheet(
        title = stringResource(R.string.swap_dialog_title),
        onDismissRequest = onDismiss,
        icon = Icons.Default.SwapHoriz,
        actions = {
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(text = stringResource(R.string.cancel), textAlign = TextAlign.Center)
            }
        }
    ) {
        SwapOrUpgradeSheetBody(
            candidateDevice = candidateDevice,
            currentlyPairedDevices = currentlyPairedDevices,
            recommendedUnpairDeviceId = recommendedUnpairDeviceId,
            selectedUnpairId = selectedUnpairId,
            onSelectUnpairId = { selectedUnpairId = it },
            onSwapConfirmed = onSwapConfirmed,
            onNavigateToSupporter = onNavigateToSupporter,
            onDismiss = onDismiss,
            showFreeTrialHint = showFreeTrialHint
        )
    }
}

@Composable
internal fun SwapOrUpgradeSheetBody(
    candidateDevice: DeviceUiData,
    currentlyPairedDevices: List<DeviceUiData>,
    recommendedUnpairDeviceId: Long,
    selectedUnpairId: Long,
    onSelectUnpairId: (Long) -> Unit,
    onSwapConfirmed: (unpairDeviceId: Long, pairDeviceId: Long) -> Unit,
    onNavigateToSupporter: () -> Unit,
    onDismiss: () -> Unit,
    showFreeTrialHint: Boolean = false
) {
    Text(
        text = stringResource(R.string.swap_dialog_message, candidateDevice.deviceName),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Text(
        text = stringResource(R.string.swap_dialog_select_device_to_unpair),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold
    )
    currentlyPairedDevices.forEach { device ->
        QuotaSensorChoiceRow(
            deviceName = device.deviceName,
            isSelected = device.id == selectedUnpairId,
            isRecommended = device.id == recommendedUnpairDeviceId,
            onSelect = { onSelectUnpairId(device.id) }
        )
    }
    Spacer(modifier = Modifier.height(4.dp))
    if (showFreeTrialHint) {
        QuotaFreeTrialHintBanner()
    }
    // Stacked Full-Width Action Buttons (Rule 73 / REQ-SET-084.8 / ATT-5470)
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = { if (selectedUnpairId != -1L) onSwapConfirmed(selectedUnpairId, candidateDevice.id) },
            enabled = selectedUnpairId != -1L,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = stringResource(R.string.swap_dialog_action_swap))
        }
        FilledTonalButton(
            onClick = { onDismiss(); onNavigateToSupporter() },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = stringResource(R.string.swap_dialog_action_unlock))
        }
    }
}
