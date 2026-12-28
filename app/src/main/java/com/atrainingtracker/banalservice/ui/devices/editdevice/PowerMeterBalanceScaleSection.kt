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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.bluetooth_le.BlePowerBalanceScaleMode
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

private val BALANCE_SCALE_OPTIONS = listOf(
    Triple(BlePowerBalanceScaleMode.AUTO, R.string.bike_power__balance_scale_auto, "power_meter_balance_scale_auto"),
    Triple(
        BlePowerBalanceScaleMode.HALF_PERCENT,
        R.string.bike_power__balance_scale_half_percent,
        "power_meter_balance_scale_half"
    ),
    Triple(
        BlePowerBalanceScaleMode.ONE_PERCENT,
        R.string.bike_power__balance_scale_one_percent,
        "power_meter_balance_scale_one"
    )
)

/**
 * Material 3 per-device BLE pedal power balance scaling selector (`Auto` / `0.5%` / `1%`)
 * displayed strictly inside [EditDeviceDialog] for BLE power meters supporting pedal power
 * balance (`REQ-CON-084.5`, `docs/design_guidelines.md` §1.1, §1.4).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PowerMeterBalanceScaleSection(
    selectedMode: BlePowerBalanceScaleMode,
    onModeSelected: (BlePowerBalanceScaleMode) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("power_meter_balance_scale_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
        Text(
            text = stringResource(R.string.bike_power__balance_scale_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("power_meter_balance_scale_row")
        ) {
            BALANCE_SCALE_OPTIONS.forEachIndexed { index, (mode, labelRes, tag) ->
                SegmentedButton(
                    selected = selectedMode == mode,
                    onClick = { onModeSelected(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = BALANCE_SCALE_OPTIONS.size),
                    icon = {},
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.testTag(tag)
                ) {
                    Text(
                        text = stringResource(labelRes),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Text(
            text = stringResource(R.string.bike_power__balance_scale_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("power_meter_balance_scale_subtitle")
        )
    }
}

@Preview(showBackground = true, name = "Balance Scale Light")
@Composable
private fun PowerMeterBalanceScaleLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.padding(16.dp)) {
            PowerMeterBalanceScaleSection(
                selectedMode = BlePowerBalanceScaleMode.AUTO,
                onModeSelected = {}
            )
        }
    }
}

@Preview(showBackground = true, name = "Balance Scale Dark")
@Composable
private fun PowerMeterBalanceScaleDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.padding(16.dp)) {
            PowerMeterBalanceScaleSection(
                selectedMode = BlePowerBalanceScaleMode.ONE_PERCENT,
                onModeSelected = {}
            )
        }
    }
}
