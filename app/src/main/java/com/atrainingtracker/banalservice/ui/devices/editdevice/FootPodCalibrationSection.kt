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

package com.atrainingtracker.banalservice.ui.devices.editdevice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.odometry.FootPodCalibrator
import com.atrainingtracker.trainingtracker.database.FootPodCalibrationRecord
import com.atrainingtracker.trainingtracker.database.FootPodCalibrationSource
import com.atrainingtracker.trainingtracker.ui.equipment.FootPodCalibrationHistoryChart
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlin.math.abs

private const val FACTOR_SYNC_EPSILON = 1e-9

/**
 * Pure stateless foot pod calibration configuration and longitudinal history section mounted in
 * [EditDeviceDialog] for `DeviceType.RUN_SPEED` sensors (`REQ-SEN-044.4`, `REQ-SEN-044.5`).
 */
@Suppress("LongMethod")
@Composable
internal fun FootPodCalibrationSection(
    calibrationFactor: Double?,
    autoCalibrateEnabled: Boolean,
    activeShoeName: String?,
    linkedRunShoeCount: Int,
    historyRecords: List<FootPodCalibrationRecord>,
    onAutoCalibrateChanged: (Boolean) -> Unit,
    onCalibrationFactorChanged: (Double) -> Unit,
    onResetFactor: () -> Unit,
    onOpenCalculator: () -> Unit,
    modifier: Modifier = Modifier
) {
    var textBuffer by rememberSaveable {
        mutableStateOf(formatCalibrationFactor(calibrationFactor))
    }

    LaunchedEffect(calibrationFactor) {
        val target = calibrationFactor ?: 1.0
        val parsedCurrent = parseLocaleDecimal(textBuffer)
        if (parsedCurrent == null || abs(parsedCurrent - target) > FACTOR_SYNC_EPSILON) {
            textBuffer = formatCalibrationFactor(target)
        }
    }

    val scopeText = when {
        !activeShoeName.isNullOrBlank() ->
            stringResource(R.string.footpod_scope_shoe_format, activeShoeName)
        linkedRunShoeCount > 1 ->
            stringResource(R.string.footpod_scope_multi_shoe_fallback)
        else ->
            stringResource(R.string.footpod_scope_sensor_fallback)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("footpod_calibration_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = stringResource(R.string.devices_calibration_factor),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Text(
            text = scopeText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("footpod_calibration_scope_label")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stringResource(R.string.footpod_auto_calibrate_title),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.footpod_auto_calibrate_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Switch(
                checked = autoCalibrateEnabled,
                onCheckedChange = onAutoCalibrateChanged,
                modifier = Modifier.testTag("footpod_auto_calibrate_switch")
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val parsedBuffer = parseLocaleDecimal(textBuffer)
            val isFactorOutOfRange = parsedBuffer != null &&
                (parsedBuffer < FootPodCalibrator.MIN_CALIBRATION_FACTOR ||
                    parsedBuffer > FootPodCalibrator.MAX_CALIBRATION_FACTOR)
            OutlinedTextField(
                value = textBuffer,
                onValueChange = { input ->
                    textBuffer = input
                    parseLocaleDecimal(input)?.takeIf { it > 0.0 }?.let { valDbl ->
                        onCalibrationFactorChanged(valDbl)
                    }
                },
                isError = isFactorOutOfRange,
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("run_calibration_factor_input")
            )

            Spacer(modifier = Modifier.width(8.dp))

            IconButton(
                onClick = onOpenCalculator,
                modifier = Modifier.testTag("footpod_calculator_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Calculate,
                    contentDescription = stringResource(R.string.edit_calibration_factor),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }

        OutlinedButton(
            onClick = onResetFactor,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("footpod_reset_factor_button")
        ) {
            Text(
                text = stringResource(R.string.footpod_reset_factor_action),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.height(2.dp))

        FootPodCalibrationHistoryChart(historyRecords = historyRecords)
    }
}

@Suppress("MagicNumber")
private fun previewFootPodHistory(): List<FootPodCalibrationRecord> = listOf(
    FootPodCalibrationRecord(
        1, 1, 10, 1_762_000_000_000L, 1.000, FootPodCalibrationSource.MANUAL_RESET, null, null
    ),
    FootPodCalibrationRecord(
        2, 1, 10, 1_762_500_000_000L, 1.018, FootPodCalibrationSource.ONLINE_GNSS, 1L, 850.0
    ),
    FootPodCalibrationRecord(
        3, 1, 10, 1_763_000_000_000L, 1.024, FootPodCalibrationSource.POST_WORKOUT_ERTS, 2L, 3200.0
    )
)

@Suppress("MagicNumber")
@Preview(showBackground = true, name = "Foot Pod Calibration Section - Light")
@Composable
private fun PreviewFootPodCalibrationSectionLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        FootPodCalibrationSection(
            calibrationFactor = 1.024,
            autoCalibrateEnabled = true,
            activeShoeName = "Pegasus 41",
            linkedRunShoeCount = 1,
            historyRecords = previewFootPodHistory(),
            onAutoCalibrateChanged = {},
            onCalibrationFactorChanged = {},
            onResetFactor = {},
            onOpenCalculator = {}
        )
    }
}

@Suppress("MagicNumber")
@Preview(showBackground = true, name = "Foot Pod Calibration Section - Dark")
@Composable
private fun PreviewFootPodCalibrationSectionDark() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        FootPodCalibrationSection(
            calibrationFactor = 1.024,
            autoCalibrateEnabled = true,
            activeShoeName = "Pegasus 41",
            linkedRunShoeCount = 1,
            historyRecords = previewFootPodHistory(),
            onAutoCalibrateChanged = {},
            onCalibrationFactorChanged = {},
            onResetFactor = {},
            onOpenCalculator = {}
        )
    }
}
