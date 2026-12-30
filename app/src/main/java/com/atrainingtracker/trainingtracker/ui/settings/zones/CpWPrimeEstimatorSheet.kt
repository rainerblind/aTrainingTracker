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

package com.atrainingtracker.trainingtracker.ui.settings.zones

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.physiology.CpWPrimeEstimate
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore.ZoneType
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet

private data class CpEstimatorValidation(
    val estimate: CpWPrimeEstimate?,
    val shortPowerError: Boolean,
    val shortSecError: Boolean,
    val longPowerError: Boolean,
    val longSecError: Boolean
) {
    val hasError: Boolean get() = estimate == null
}

private fun parsePositiveDouble(raw: String): Double? =
    raw.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 }

private fun parsePositiveInt(raw: String): Int? =
    raw.trim().toIntOrNull()?.takeIf { it > 0 }

private fun computeCpEstimateOrNull(
    p1: Double?,
    t1: Int?,
    p2: Double?,
    t2: Int?
): CpWPrimeEstimate? {
    val shortPair = if (p1 != null && t1 != null) p1 to t1 else null
    val longPair = if (p2 != null && t2 != null) p2 to t2 else null
    return if (shortPair != null && longPair != null) {
        PowerPhysiologyCalculator.estimateCpAndWPrime(
            shortPair.first,
            shortPair.second,
            longPair.first,
            longPair.second
        )
    } else {
        null
    }
}

private fun isPowerOrderInvalid(shortPower: Double?, longPower: Double?): Boolean =
    shortPower != null && longPower != null && shortPower <= longPower

private fun isTimeOrderInvalid(shortSec: Int?, longSec: Int?): Boolean =
    shortSec != null && longSec != null && shortSec >= longSec

private fun evaluateCpEstimatorInputs(
    shortPowerInput: String,
    shortSecInput: String,
    longPowerInput: String,
    longSecInput: String
): CpEstimatorValidation {
    val p1 = parsePositiveDouble(shortPowerInput)
    val t1 = parsePositiveInt(shortSecInput)
    val p2 = parsePositiveDouble(longPowerInput)
    val t2 = parsePositiveInt(longSecInput)
    val estimate = computeCpEstimateOrNull(p1, t1, p2, t2)
    val hasError = estimate == null
    val powerInvalid = isPowerOrderInvalid(p1, p2)
    val timeInvalid = isTimeOrderInvalid(t1, t2)
    return CpEstimatorValidation(
        estimate = estimate,
        shortPowerError = hasError && (p1 == null || powerInvalid),
        shortSecError = hasError && (t1 == null || timeInvalid),
        longPowerError = hasError && (p2 == null || powerInvalid),
        longSecError = hasError && (t2 == null || timeInvalid)
    )
}

@Composable
private fun RowScope.CpEstimatorInputField(
    value: String,
    onValueChange: (String) -> Unit,
    labelRes: Int,
    isError: Boolean,
    keyboardType: KeyboardType,
    tag: String
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = {
            Text(
                text = stringResource(labelRes),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        isError = isError,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        singleLine = true,
        modifier = Modifier
            .weight(1f)
            .testTag(tag)
    )
}

/**
 * Embedded 2-Point Critical Power & W' Estimator modal bottom sheet triggered from
 * `Zones -> Power (Bike)` when `enableCriticalPowerModel` is enabled (`REQ-SET-136.1`,
 * `REQ-SET-158.3`, `REQ-SET-159.3`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CpWPrimeEstimatorDialog(
    onDismiss: () -> Unit,
    onApply: (cpWatts: Int, wPrimeKj: Double) -> Unit
) {
    var shortPowerInput by remember { mutableStateOf("400") }
    var shortSecInput by remember { mutableStateOf("180") }
    var longPowerInput by remember { mutableStateOf("310") }
    var longSecInput by remember { mutableStateOf("720") }

    val validation = remember(shortPowerInput, shortSecInput, longPowerInput, longSecInput) {
        evaluateCpEstimatorInputs(shortPowerInput, shortSecInput, longPowerInput, longSecInput)
    }

    AppModalBottomSheet(
        title = stringResource(R.string.athlete_profile_cp_estimator_title),
        icon = Icons.Default.Tune,
        onDismissRequest = onDismiss,
        showCloseButton = true,
        modifier = Modifier.testTag("cp_w_prime_estimator_sheet")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CpEstimatorInputRows(
                shortPowerInput = shortPowerInput,
                onShortPowerChange = { shortPowerInput = it },
                shortSecInput = shortSecInput,
                onShortSecChange = { shortSecInput = it },
                longPowerInput = longPowerInput,
                onLongPowerChange = { longPowerInput = it },
                longSecInput = longSecInput,
                onLongSecChange = { longSecInput = it },
                validation = validation
            )
            if (validation.hasError) {
                Text(
                    text = stringResource(R.string.athlete_profile_cp_estimator_invalid_input),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("cp_estimator_validation_error")
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            CpEstimatorActionButtons(
                estimate = validation.estimate,
                onApply = onApply,
                onDismiss = onDismiss
            )
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun CpEstimatorInputRows(
    shortPowerInput: String,
    onShortPowerChange: (String) -> Unit,
    shortSecInput: String,
    onShortSecChange: (String) -> Unit,
    longPowerInput: String,
    onLongPowerChange: (String) -> Unit,
    longSecInput: String,
    onLongSecChange: (String) -> Unit,
    validation: CpEstimatorValidation
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        CpEstimatorInputField(
            value = shortPowerInput,
            onValueChange = onShortPowerChange,
            labelRes = R.string.athlete_profile_cp_estimator_short_power,
            isError = validation.shortPowerError,
            keyboardType = KeyboardType.Decimal,
            tag = "cp_estimator_short_power"
        )
        CpEstimatorInputField(
            value = shortSecInput,
            onValueChange = onShortSecChange,
            labelRes = R.string.athlete_profile_cp_estimator_short_sec,
            isError = validation.shortSecError,
            keyboardType = KeyboardType.Number,
            tag = "cp_estimator_short_sec"
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        CpEstimatorInputField(
            value = longPowerInput,
            onValueChange = onLongPowerChange,
            labelRes = R.string.athlete_profile_cp_estimator_long_power,
            isError = validation.longPowerError,
            keyboardType = KeyboardType.Decimal,
            tag = "cp_estimator_long_power"
        )
        CpEstimatorInputField(
            value = longSecInput,
            onValueChange = onLongSecChange,
            labelRes = R.string.athlete_profile_cp_estimator_long_sec,
            isError = validation.longSecError,
            keyboardType = KeyboardType.Number,
            tag = "cp_estimator_long_sec"
        )
    }
}

@Composable
private fun CpEstimatorActionButtons(
    estimate: CpWPrimeEstimate?,
    onApply: (cpWatts: Int, wPrimeKj: Double) -> Unit,
    onDismiss: () -> Unit
) {
    Button(
        enabled = estimate != null,
        onClick = { estimate?.let { onApply(it.cpWattsRounded, it.wPrimeKj) } },
        modifier = Modifier
            .fillMaxWidth()
            .testTag("cp_estimator_apply_button")
    ) {
        Text(
            text = estimate?.let {
                stringResource(R.string.athlete_profile_cp_estimator_apply, it.cpWattsRounded, it.wPrimeKj)
            } ?: stringResource(R.string.athlete_weight_save),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
    TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.zone_calc_cancel_button),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Plain-language explanatory bottom sheet clarifying AeT (LT1), LTHR (LT2) (or FTP),
 * ascending physiological order, and optional automatic defaults (`REQ-SET-136.1`, `REQ-SET-159.3`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThresholdsInfoBottomSheet(
    zoneType: ZoneType,
    onDismiss: () -> Unit
) {
    val isPower = zoneType == ZoneType.PWR_BIKE
    AppModalBottomSheet(
        title = stringResource(
            if (isPower) R.string.zone_thresholds_info_title_pwr else R.string.zone_thresholds_info_title
        ),
        icon = Icons.AutoMirrored.Filled.HelpOutline,
        onDismissRequest = onDismiss,
        showCloseButton = true,
        modifier = Modifier.testTag("thresholds_info_sheet")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(
                    if (isPower) R.string.zone_thresholds_info_lt1_pwr else R.string.zone_thresholds_info_lt1_hr
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(
                    if (isPower) R.string.zone_thresholds_info_ftp_pwr else R.string.zone_thresholds_info_lt2_hr
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(
                    if (isPower) R.string.zone_thresholds_info_order_pwr else R.string.zone_thresholds_info_order_hr
                ),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = stringResource(R.string.zone_thresholds_info_optional),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("thresholds_info_dismiss_button")
            ) {
                Text(
                    text = stringResource(android.R.string.ok),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
