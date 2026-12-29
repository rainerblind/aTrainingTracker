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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseMigrationV20Helper
import com.atrainingtracker.banalservice.devices.power.AutoZeroState
import com.atrainingtracker.banalservice.devices.power.CrankLengthSupport
import com.atrainingtracker.banalservice.devices.power.PowerMeterCalibrationError
import com.atrainingtracker.banalservice.devices.power.PowerMeterControlSnapshot
import com.atrainingtracker.banalservice.devices.power.PowerMeterOperationState
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.util.LocaleNumberParser
import java.util.Locale

private const val DEFAULT_CRANK_LENGTH_MM = 172.5
private val STANDARD_CRANK_LENGTH_PRESETS_MM = listOf(165.0, 167.5, 170.0, DEFAULT_CRANK_LENGTH_MM, 175.0, 177.5)

/**
 * Resolves the localized error message resource for a [PowerMeterCalibrationError].
 */
fun powerMeterErrorMessageRes(error: PowerMeterCalibrationError): Int = when (error) {
    PowerMeterCalibrationError.INCORRECT_CALIBRATION_POSITION -> R.string.power_meter_calibration_error_position
    PowerMeterCalibrationError.TIMEOUT -> R.string.power_meter_calibration_error_timeout
    PowerMeterCalibrationError.DISCONNECTED,
    PowerMeterCalibrationError.NOT_CONNECTED -> R.string.power_meter_calibration_error_disconnected
    PowerMeterCalibrationError.UNSUPPORTED -> R.string.power_meter_calibration_error_unsupported
    PowerMeterCalibrationError.INVALID_OPERAND -> R.string.power_meter_crank_length_invalid_range
    PowerMeterCalibrationError.BUSY,
    PowerMeterCalibrationError.OPERATION_FAILED -> R.string.power_meter_calibration_error_failed
}

/**
 * Formats a crank length in mm using the active default locale (`172.5` in EN, `172,5` in DE).
 */
internal fun formatCrankLengthMm(mm: Double, locale: Locale = Locale.getDefault()): String =
    String.format(locale, "%.1f", mm)

/**
 * Material 3 Zero-Offset Calibration & Conditional Crank Length section for `DeviceType.BIKE_POWER`
 * inside `EditDeviceDialog` (`REQ-UI-2813.1`, `REQ-UI-2813.3`, `ATT-10992`).
 *
 * Gracefully hides zero-offset calibration unless [snapshot] affirmatively reports
 * `offsetCompensationSupported == true`, hides all crank-length controls unless [snapshot]
 * affirmatively reports [CrankLengthSupport.SUPPORTED] (e.g. hidden on spider power meters such
 * as Team Zwatt Zpider), and omits the entire card when neither capability is supported.
 */
@Composable
fun PowerMeterCalibrationSection(
    isConnected: Boolean,
    snapshot: PowerMeterControlSnapshot,
    persistedCrankLengthMm: Double?,
    onCalibrateClick: () -> Unit,
    onApplyCrankLength: (Double) -> Unit,
    modifier: Modifier = Modifier,
    protocol: Protocol = Protocol.BLUETOOTH_LE
) {
    val showZeroOffset = snapshot.offsetCompensationSupported
    val showCrankLength = snapshot.crankLengthSupport == CrankLengthSupport.SUPPORTED
    if (!showZeroOffset && !showCrankLength) return

    val opState = snapshot.operationState
    val isCalibrating = opState is PowerMeterOperationState.Calibrating
    val isApplyingCrank = opState is PowerMeterOperationState.ApplyingCrankLength
    val isBusy = isCalibrating || isApplyingCrank || opState is PowerMeterOperationState.ReadingCrankLength
    val effectiveConnected = isConnected && snapshot.isConnected
    val canCalibrate = effectiveConnected && !isBusy && showZeroOffset
    val maxCrankLengthMm = DevicesDatabaseMigrationV20Helper.maxCrankLengthMmFor(protocol)

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("power_meter_calibration_section")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (showZeroOffset) {
                PowerMeterCalibrationHeader(autoZeroState = snapshot.autoZeroState)
                PowerMeterCalibrateButton(
                    isCalibrating = isCalibrating,
                    enabled = canCalibrate,
                    buttonTag = "power_meter_calibrate_button",
                    spinnerTag = "power_meter_calibrating_spinner",
                    onClick = onCalibrateClick
                )
            }
            if (!effectiveConnected) {
                PowerMeterConnectHint()
            }
            PowerMeterStatusBanner(opState = opState, maxCrankLengthMm = maxCrankLengthMm)
            if (showCrankLength) {
                if (showZeroOffset) {
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                }
                CrankLengthControlBlock(
                    effectiveConnected = effectiveConnected,
                    isBusy = isBusy,
                    isApplyingCrank = isApplyingCrank,
                    hardwareCrankLengthMm = snapshot.hardwareCrankLengthMm,
                    persistedCrankLengthMm = persistedCrankLengthMm,
                    maxCrankLengthMm = maxCrankLengthMm,
                    onApplyCrankLength = onApplyCrankLength
                )
            }
        }
    }
}

@Composable
private fun PowerMeterConnectHint() {
    Text(
        text = stringResource(R.string.power_meter_calibration_connect_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag("power_meter_connect_hint")
    )
}

@Composable
private fun PowerMeterCalibrationHeader(autoZeroState: AutoZeroState) {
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
    if (autoZeroState != AutoZeroState.UNKNOWN) {
        val autoZeroValue = when (autoZeroState) {
            AutoZeroState.ON -> stringResource(R.string.power_meter_auto_zero_on)
            AutoZeroState.OFF -> stringResource(R.string.power_meter_auto_zero_off)
            AutoZeroState.NOT_SUPPORTED -> stringResource(R.string.power_meter_auto_zero_not_supported)
            AutoZeroState.UNKNOWN -> ""
        }
        Text(
            text = stringResource(R.string.power_meter_auto_zero_format, autoZeroValue),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("power_meter_auto_zero_label")
        )
    }
}

@Composable
internal fun PowerMeterCalibrateButton(
    isCalibrating: Boolean,
    enabled: Boolean,
    buttonTag: String,
    spinnerTag: String,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(buttonTag)
    ) {
        if (isCalibrating) {
            CircularProgressIndicator(
                modifier = Modifier
                    .size(18.dp)
                    .testTag(spinnerTag),
                strokeWidth = 2.dp,
                color = LocalContentColor.current
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.power_meter_calibrating),
                maxLines = 2,
                softWrap = true,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            Text(
                text = stringResource(R.string.power_meter_calibrate_action),
                maxLines = 2,
                softWrap = true,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun PowerMeterStatusBanner(
    opState: PowerMeterOperationState,
    maxCrankLengthMm: Double = DevicesDatabaseMigrationV20Helper.MAX_CRANK_LENGTH_MM
) {
    when (opState) {
        is PowerMeterOperationState.CalibrationSuccess -> {
            val text = if (opState.offsetValue != null) {
                stringResource(R.string.power_meter_calibration_success_offset, opState.offsetValue)
            } else {
                stringResource(R.string.power_meter_calibration_success_no_offset)
            }
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("power_meter_success_banner")
            ) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }
        is PowerMeterOperationState.CalibrationFailure -> {
            PowerMeterErrorBanner(error = opState.error, maxCrankLengthMm = maxCrankLengthMm)
        }
        is PowerMeterOperationState.CrankLengthSuccess -> {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("power_meter_crank_success_banner")
            ) {
                Text(
                    text = stringResource(
                        R.string.power_meter_crank_length_saved_format,
                        formatCrankLengthMm(opState.crankLengthMm)
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }
        is PowerMeterOperationState.CrankLengthFailure -> {
            PowerMeterErrorBanner(error = opState.error, maxCrankLengthMm = maxCrankLengthMm)
        }
        else -> Unit
    }
}

@Composable
private fun PowerMeterErrorBanner(
    error: PowerMeterCalibrationError,
    maxCrankLengthMm: Double = DevicesDatabaseMigrationV20Helper.MAX_CRANK_LENGTH_MM
) {
    val errorText = if (error == PowerMeterCalibrationError.INVALID_OPERAND) {
        stringResource(R.string.power_meter_crank_length_invalid_range, formatCrankLengthMm(maxCrankLengthMm))
    } else {
        stringResource(powerMeterErrorMessageRes(error))
    }
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("power_meter_error_banner")
    ) {
        Text(
            text = errorText,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun CrankLengthControlBlock(
    effectiveConnected: Boolean,
    isBusy: Boolean,
    isApplyingCrank: Boolean,
    hardwareCrankLengthMm: Double?,
    persistedCrankLengthMm: Double?,
    maxCrankLengthMm: Double,
    onApplyCrankLength: (Double) -> Unit
) {
    val seededMm = hardwareCrankLengthMm ?: persistedCrankLengthMm ?: DEFAULT_CRANK_LENGTH_MM
    var isCustomMode by remember { mutableStateOf(seededMm !in STANDARD_CRANK_LENGTH_PRESETS_MM) }
    var selectedPresetMm by remember {
        mutableStateOf(if (seededMm in STANDARD_CRANK_LENGTH_PRESETS_MM) seededMm else DEFAULT_CRANK_LENGTH_MM)
    }
    var customInput by remember { mutableStateOf(formatCrankLengthMm(seededMm)) }
    var userEdited by remember { mutableStateOf(false) }

    LaunchedEffect(hardwareCrankLengthMm, persistedCrankLengthMm) {
        val latest = if (userEdited) null else (hardwareCrankLengthMm ?: persistedCrankLengthMm)
        if (latest != null) {
            isCustomMode = latest !in STANDARD_CRANK_LENGTH_PRESETS_MM
            if (isCustomMode) customInput = formatCrankLengthMm(latest) else selectedPresetMm = latest
        }
    }

    val validCustomMm = LocaleNumberParser.parseFiniteDoubleOrNull(customInput)
        ?.takeIf { DevicesDatabaseMigrationV20Helper.isValidCrankLengthMm(it, maxCrankLengthMm) }
    val resolvedCrankLengthMm = if (isCustomMode) validCustomMm else selectedPresetMm
    val customInvalid = isCustomMode && customInput.isNotBlank() && validCustomMm == null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("power_meter_crank_length_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        CrankLengthDropdown(
            isBusy = isBusy,
            isCustomMode = isCustomMode,
            selectedPresetMm = selectedPresetMm,
            onSelectPreset = { preset ->
                userEdited = true
                isCustomMode = false
                selectedPresetMm = preset
            },
            onSelectCustom = {
                userEdited = true
                isCustomMode = true
            }
        )
        if (isCustomMode) {
            CrankLengthCustomField(
                value = customInput,
                isError = customInvalid,
                maxCrankLengthMm = maxCrankLengthMm,
                onValueChange = {
                    userEdited = true
                    customInput = it
                }
            )
        }
        CrankLengthApplyRow(
            enabled = effectiveConnected && !isBusy && resolvedCrankLengthMm != null,
            isApplying = isApplyingCrank,
            onApply = { resolvedCrankLengthMm?.let(onApplyCrankLength) }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CrankLengthDropdown(
    isBusy: Boolean,
    isCustomMode: Boolean,
    selectedPresetMm: Double,
    onSelectPreset: (Double) -> Unit,
    onSelectCustom: () -> Unit
) {
    var dropdownExpanded by remember { mutableStateOf(false) }
    val customLabel = stringResource(R.string.power_meter_crank_length_custom)
    val dropdownDisplayText = if (isCustomMode) customLabel else "${formatCrankLengthMm(selectedPresetMm)} mm"

    ExposedDropdownMenuBox(
        expanded = dropdownExpanded,
        onExpandedChange = { if (!isBusy) dropdownExpanded = it }
    ) {
        OutlinedTextField(
            value = dropdownDisplayText,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(stringResource(R.string.power_meter_crank_length_label)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = dropdownExpanded) },
            modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
                .testTag("power_meter_crank_dropdown")
        )
        ExposedDropdownMenu(
            expanded = dropdownExpanded,
            onDismissRequest = { dropdownExpanded = false }
        ) {
            STANDARD_CRANK_LENGTH_PRESETS_MM.forEach { preset ->
                DropdownMenuItem(
                    text = { Text("${formatCrankLengthMm(preset)} mm") },
                    onClick = {
                        onSelectPreset(preset)
                        dropdownExpanded = false
                    }
                )
            }
            DropdownMenuItem(
                text = { Text(customLabel) },
                onClick = {
                    onSelectCustom()
                    dropdownExpanded = false
                }
            )
        }
    }
}

@Composable
private fun CrankLengthCustomField(
    value: String,
    isError: Boolean,
    maxCrankLengthMm: Double,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        isError = isError,
        label = { Text(stringResource(R.string.power_meter_crank_length_label)) },
        supportingText = if (isError) {
            {
                Text(
                    stringResource(
                        R.string.power_meter_crank_length_invalid_range,
                        formatCrankLengthMm(maxCrankLengthMm)
                    )
                )
            }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("power_meter_crank_custom_input")
    )
}

@Composable
private fun CrankLengthApplyRow(
    enabled: Boolean,
    isApplying: Boolean,
    onApply: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Button(
            onClick = onApply,
            enabled = enabled,
            modifier = Modifier.testTag("power_meter_crank_apply_button")
        ) {
            if (isApplying) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = LocalContentColor.current
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = stringResource(R.string.power_meter_crank_length_apply),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Preview(name = "Pedal Power Meter — Light", showBackground = true)
@Composable
private fun PowerMeterCalibrationSectionLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        PowerMeterCalibrationSection(
            isConnected = true,
            snapshot = PowerMeterControlSnapshot(
                deviceId = 1L,
                isConnected = true,
                offsetCompensationSupported = true,
                crankLengthSupport = CrankLengthSupport.SUPPORTED,
                hardwareCrankLengthMm = 172.5,
                autoZeroState = AutoZeroState.ON,
                operationState = PowerMeterOperationState.CalibrationSuccess(offsetValue = 512, timestampMs = 1L)
            ),
            persistedCrankLengthMm = 172.5,
            onCalibrateClick = {},
            onApplyCrankLength = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(name = "Spider Power Meter — Dark", showBackground = true)
@Composable
private fun PowerMeterCalibrationSectionSpiderDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        PowerMeterCalibrationSection(
            isConnected = true,
            snapshot = PowerMeterControlSnapshot(
                deviceId = 2L,
                isConnected = true,
                offsetCompensationSupported = true,
                crankLengthSupport = CrankLengthSupport.UNSUPPORTED,
                operationState = PowerMeterOperationState.CalibrationFailure(
                    PowerMeterCalibrationError.INCORRECT_CALIBRATION_POSITION,
                    1L
                )
            ),
            persistedCrankLengthMm = null,
            onCalibrateClick = {},
            onApplyCrankLength = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(name = "Pedal Power Meter — AMOLED", showBackground = true)
@Composable
private fun PowerMeterCalibrationSectionAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        PowerMeterCalibrationSection(
            isConnected = true,
            snapshot = PowerMeterControlSnapshot(
                deviceId = 3L,
                isConnected = true,
                offsetCompensationSupported = true,
                crankLengthSupport = CrankLengthSupport.SUPPORTED,
                hardwareCrankLengthMm = 175.0,
                operationState = PowerMeterOperationState.Calibrating
            ),
            persistedCrankLengthMm = 175.0,
            onCalibrateClick = {},
            onApplyCrankLength = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(name = "Crank-Length Only — Light", showBackground = true)
@Composable
private fun PowerMeterCalibrationSectionCrankOnlyPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        PowerMeterCalibrationSection(
            isConnected = true,
            snapshot = PowerMeterControlSnapshot(
                deviceId = 4L,
                isConnected = true,
                offsetCompensationSupported = false,
                crankLengthSupport = CrankLengthSupport.SUPPORTED,
                hardwareCrankLengthMm = 170.0
            ),
            persistedCrankLengthMm = 170.0,
            onCalibrateClick = {},
            onApplyCrankLength = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}
