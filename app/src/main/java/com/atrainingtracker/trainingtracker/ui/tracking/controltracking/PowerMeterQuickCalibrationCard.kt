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

package com.atrainingtracker.trainingtracker.ui.tracking.controltracking

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.power.PowerMeterCalibrationError
import com.atrainingtracker.banalservice.devices.power.PowerMeterControlSnapshot
import com.atrainingtracker.banalservice.devices.power.PowerMeterOperationState
import com.atrainingtracker.banalservice.ui.devices.editdevice.PowerMeterCalibrateButton
import com.atrainingtracker.banalservice.ui.devices.editdevice.PowerMeterStatusBanner
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Compact inline quick-access Zero-Offset Calibration card rendered at the top of
 * [SensorSourceDialog] when opened for `SensorType.POWER` with an active connected `BIKE_POWER`
 * source (`REQ-UI-2813.2`, `REQ-UI-2813.3`).
 */
@Composable
fun PowerMeterQuickCalibrationCard(
    snapshot: PowerMeterControlSnapshot,
    onCalibrateClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val opState = snapshot.operationState
    val isCalibrating = opState is PowerMeterOperationState.Calibrating
    val isBusy = isCalibrating ||
        opState is PowerMeterOperationState.ApplyingCrankLength ||
        opState is PowerMeterOperationState.ReadingCrankLength
    val canCalibrate = snapshot.isConnected && !isBusy && snapshot.offsetCompensationSupported

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("sensor_source_power_calibration_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.power_meter_calibration_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )

            Text(
                text = stringResource(R.string.power_meter_calibration_instructions),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            PowerMeterCalibrateButton(
                isCalibrating = isCalibrating,
                enabled = canCalibrate,
                buttonTag = "sensor_source_power_calibrate_button",
                spinnerTag = "sensor_source_power_calibrating_spinner",
                onClick = onCalibrateClick
            )

            PowerMeterStatusBanner(opState = opState)
        }
    }
}

@Preview(name = "Quick Calibration — Light", showBackground = true)
@Composable
private fun PowerMeterQuickCalibrationCardLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        PowerMeterQuickCalibrationCard(
            snapshot = PowerMeterControlSnapshot(
                deviceId = 1L,
                isConnected = true,
                offsetCompensationSupported = true,
                operationState = PowerMeterOperationState.CalibrationSuccess(offsetValue = -24, timestampMs = 1L)
            ),
            onCalibrateClick = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(name = "Quick Calibration — Dark", showBackground = true)
@Composable
private fun PowerMeterQuickCalibrationCardDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        PowerMeterQuickCalibrationCard(
            snapshot = PowerMeterControlSnapshot(
                deviceId = 1L,
                isConnected = true,
                offsetCompensationSupported = true,
                operationState = PowerMeterOperationState.CalibrationFailure(
                    PowerMeterCalibrationError.TIMEOUT,
                    1L
                )
            ),
            onCalibrateClick = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(name = "Quick Calibration — AMOLED", showBackground = true)
@Composable
private fun PowerMeterQuickCalibrationCardAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        PowerMeterQuickCalibrationCard(
            snapshot = PowerMeterControlSnapshot(
                deviceId = 1L,
                isConnected = true,
                offsetCompensationSupported = true,
                operationState = PowerMeterOperationState.Idle
            ),
            onCalibrateClick = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}
