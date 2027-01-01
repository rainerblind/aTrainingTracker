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

package com.atrainingtracker.banalservice.ui.devices.editdevice

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.bluetooth_le.BlePowerBalanceScaleMode
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Conditional explanatory Material 3 card with an opt-out toggle displayed inside
 * [EditDeviceDialog] strictly when a BLE power meter's `1%`-resolution pedal power balance
 * firmware quirk has been auto-detected ([BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT])
 * or explicitly opted out ([BlePowerBalanceScaleMode.USER_OPTED_OUT_HALF_PERCENT])
 * (`REQ-CON-084.5`, `docs/design_guidelines.md` §5.1–§5.5, §5.20).
 */
@Composable
fun PowerMeterBalanceScaleSection(
    selectedMode: BlePowerBalanceScaleMode,
    onModeSelected: (BlePowerBalanceScaleMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val isCorrectionEnabled = selectedMode == BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("power_meter_balance_scale_section"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PowerMeterBalanceScaleHeader()
            Text(
                text = stringResource(R.string.bike_power__balance_scale_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("power_meter_balance_scale_subtitle")
            )
            AttFusedToggleRow(
                title = stringResource(R.string.bike_power__balance_scale_toggle),
                checked = isCorrectionEnabled,
                enabled = true,
                disabledHint = "",
                showDisabledHint = false,
                switchTestTag = "power_meter_balance_scale_switch",
                onCheckedChange = { enabled ->
                    onModeSelected(
                        if (enabled) {
                            BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT
                        } else {
                            BlePowerBalanceScaleMode.USER_OPTED_OUT_HALF_PERCENT
                        }
                    )
                }
            )
        }
    }
}

@Composable
private fun PowerMeterBalanceScaleHeader() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Info,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Text(
            text = stringResource(R.string.bike_power__balance_scale_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
    }
}

@Preview(showBackground = true, name = "Balance Quirk Card Light (Auto-Corrected)")
@Composable
private fun PowerMeterBalanceScaleLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.padding(16.dp)) {
            PowerMeterBalanceScaleSection(
                selectedMode = BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT,
                onModeSelected = {}
            )
        }
    }
}

@Preview(showBackground = true, name = "Balance Quirk Card Dark (Opted Out)")
@Composable
private fun PowerMeterBalanceScaleDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.padding(16.dp)) {
            PowerMeterBalanceScaleSection(
                selectedMode = BlePowerBalanceScaleMode.USER_OPTED_OUT_HALF_PERCENT,
                onModeSelected = {}
            )
        }
    }
}
