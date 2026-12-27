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

package com.atrainingtracker.trainingtracker.ui.hrv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.formater.SpeedFormatter
import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.util.Locale

private val ACTIVE_MIN_TOUCH_HEIGHT = 48.dp
private const val ACTIVE_SECONDS_PER_MINUTE = 60

/**
 * Active-phase pacing guidance card showing target vs. actual intensity, countdown timer,
 * live HRV/power/speed telemetry, sub-exhaustion early-completion banner, and touch-safe controls
 * (`REQ-TRK-072.4`, `REQ-TRK-072.5`, `REQ-STB-059.4`).
 */
@Composable
internal fun ActivePacingGuidanceCard(
    uiState: HrvRampTestUiState,
    unit: MyUnits,
    onTransitionCooldown: () -> Unit,
    onFinishTest: () -> Unit,
    onCancelTest: () -> Unit
) {
    val speedFormatter = remember { SpeedFormatter() }
    val locale = LocalConfiguration.current.safePrimaryLocale()
    val powerUnit = stringResource(R.string.units_power)
    val hrUnit = stringResource(R.string.units_heart_rate)
    val effectiveSpeedMps = uiState.currentSpeedMps
        ?: uiState.currentSpeedKmh?.let { MyHelper.UserUnit2mps(it, MyUnits.METRIC) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hrv_test_active_card"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ActivePhaseBadge(uiState = uiState)

            PacingComparisonBlock(
                uiState = uiState,
                effectiveSpeedMps = effectiveSpeedMps,
                speedFormatter = speedFormatter,
                unit = unit,
                locale = locale,
                powerUnit = powerUnit
            )

            Text(
                text = stringResource(R.string.hrv_test_time_remaining, formatTimer(uiState.stepRemainingSec, locale)),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.testTag("hrv_test_timer")
            )

            LiveTelemetryRow(
                uiState = uiState,
                effectiveSpeedMps = effectiveSpeedMps,
                speedFormatter = speedFormatter,
                unit = unit,
                locale = locale,
                powerUnit = powerUnit,
                hrUnit = hrUnit
            )

            EarlyCompletionBanner(
                visible = uiState.phase == HrvTestPhase.EARLY_COMPLETION || uiState.earlyCompletionDetected,
                onTransitionCooldown = onTransitionCooldown
            )

            PacingActionButtons(
                isCooldown = uiState.phase == HrvTestPhase.COOLDOWN,
                onTransitionCooldown = onTransitionCooldown,
                onFinishTest = onFinishTest,
                onCancelTest = onCancelTest
            )
        }
    }
}

@Composable
private fun ActivePhaseBadge(uiState: HrvRampTestUiState) {
    val phaseText = when (uiState.phase) {
        HrvTestPhase.WARMUP -> stringResource(R.string.hrv_test_phase_warmup)
        HrvTestPhase.TESTING, HrvTestPhase.EARLY_COMPLETION -> {
            if (uiState.config.protocolType == HrvTestProtocolType.GUIDED_STEP) {
                stringResource(R.string.hrv_test_phase_step, uiState.currentStepNumber)
            } else {
                stringResource(R.string.hrv_test_phase_ramp)
            }
        }
        HrvTestPhase.COOLDOWN -> stringResource(R.string.hrv_test_phase_cooldown)
        else -> ""
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Text(
            text = phaseText,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

@Composable
private fun PacingComparisonBlock(
    uiState: HrvRampTestUiState,
    effectiveSpeedMps: Double?,
    speedFormatter: SpeedFormatter,
    unit: MyUnits,
    locale: Locale,
    powerUnit: String
) {
    val targetValueStr = if (uiState.config.sport == HrvTestSport.CYCLING) {
        "${uiState.targetIntensity.toInt()} $powerUnit"
    } else {
        val targetMps = MyHelper.UserUnit2mps(uiState.targetIntensity, MyUnits.METRIC)
        speedFormatter.formatMpsWithShortUnits(targetMps, unit = unit, locale = locale)
    }
    val actualValueStr = if (uiState.config.sport == HrvTestSport.CYCLING) {
        uiState.currentPower?.let { "${it.toInt()} $powerUnit" } ?: "--"
    } else {
        effectiveSpeedMps?.let {
            speedFormatter.formatMpsWithShortUnits(it, unit = unit, locale = locale)
        } ?: "--"
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hrv_test_pacing_comparison_card"),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            PacingMetricColumn(
                header = stringResource(R.string.hrv_test_pacing_target_header),
                value = targetValueStr,
                valueColor = MaterialTheme.colorScheme.primary,
                tag = "hrv_test_target_intensity",
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(48.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant)
            )
            PacingMetricColumn(
                header = stringResource(R.string.hrv_test_pacing_actual_header),
                value = actualValueStr,
                valueColor = MaterialTheme.colorScheme.onSurface,
                tag = "hrv_test_actual_intensity",
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun PacingMetricColumn(
    header: String,
    value: String,
    valueColor: Color,
    tag: String,
    modifier: Modifier = Modifier
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        Text(
            text = header,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.ExtraBold,
            color = valueColor,
            modifier = Modifier.testTag(tag)
        )
    }
}

@Composable
private fun LiveTelemetryRow(
    uiState: HrvRampTestUiState,
    effectiveSpeedMps: Double?,
    speedFormatter: SpeedFormatter,
    unit: MyUnits,
    locale: Locale,
    powerUnit: String,
    hrUnit: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Default.Favorite,
                contentDescription = null,
                tint = TTColor.HrvHeartRateRed,
                modifier = Modifier.size(24.dp)
            )
            Text(
                text = uiState.currentHr?.let { "$it $hrUnit" } ?: "--",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag("hrv_test_live_hr")
            )
        }
        TelemetryValueColumn(
            label = stringResource(R.string.graph_heading_power),
            value = uiState.currentPower?.let { "${it.toInt()} $powerUnit" } ?: "--",
            tag = "hrv_test_live_power",
            emphasized = true
        )
        TelemetryValueColumn(
            label = stringResource(R.string.graph_heading_speed),
            value = effectiveSpeedMps?.let {
                speedFormatter.formatMpsWithShortUnits(it, unit = unit, locale = locale)
            } ?: "--",
            tag = "hrv_test_live_speed",
            emphasized = true
        )
        TelemetryValueColumn(
            label = stringResource(R.string.hrv_dfa_a1),
            value = uiState.currentDfaA1?.let { String.format(locale, "%.2f", it) } ?: "--",
            tag = "hrv_test_live_a1",
            emphasized = true
        )
        TelemetryValueColumn(
            label = stringResource(R.string.hrv_artifact_rate_short),
            value = uiState.currentArtifactRate?.let { String.format(locale, "%.1f%%", it) } ?: "--",
            tag = "hrv_test_live_artifacts",
            emphasized = false
        )
    }
}

@Composable
private fun TelemetryValueColumn(
    label: String,
    value: String,
    tag: String,
    emphasized: Boolean
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = if (emphasized) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag(tag)
        )
    }
}

@Composable
private fun EarlyCompletionBanner(
    visible: Boolean,
    onTransitionCooldown: () -> Unit
) {
    AnimatedVisibility(visible = visible) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("hrv_test_early_complete_banner"),
            shape = RoundedCornerShape(8.dp),
            colors = CardDefaults.cardColors(containerColor = TTColor.HrvSuccessGreen.copy(alpha = 0.15f))
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.hrv_test_early_complete_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TTColor.HrvSuccessGreen
                )
                Text(
                    text = stringResource(R.string.hrv_test_early_complete_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Button(
                    onClick = onTransitionCooldown,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = ACTIVE_MIN_TOUCH_HEIGHT)
                        .testTag("hrv_test_cooldown_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TTColor.HrvSuccessGreen,
                        contentColor = Color.White
                    )
                ) {
                    Text(
                        text = stringResource(R.string.hrv_test_btn_cooldown),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun PacingActionButtons(
    isCooldown: Boolean,
    onTransitionCooldown: () -> Unit,
    onFinishTest: () -> Unit,
    onCancelTest: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!isCooldown) {
            OutlinedButton(
                onClick = onTransitionCooldown,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = ACTIVE_MIN_TOUCH_HEIGHT)
                    .testTag("hrv_test_row_cooldown_button")
            ) {
                Text(
                    text = stringResource(R.string.hrv_test_btn_cooldown),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Button(
            onClick = onFinishTest,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = ACTIVE_MIN_TOUCH_HEIGHT)
                .testTag("hrv_test_finish_button")
        ) {
            Text(
                text = stringResource(R.string.hrv_test_btn_finish),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        OutlinedButton(
            onClick = onCancelTest,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = ACTIVE_MIN_TOUCH_HEIGHT)
                .testTag("hrv_test_cancel_button")
        ) {
            Text(
                text = stringResource(R.string.hrv_test_btn_cancel),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatTimer(seconds: Int, locale: Locale): String {
    val safeSeconds = seconds.coerceAtLeast(0)
    val m = safeSeconds / ACTIVE_SECONDS_PER_MINUTE
    val s = safeSeconds % ACTIVE_SECONDS_PER_MINUTE
    return String.format(locale, "%02d:%02d", m, s)
}
