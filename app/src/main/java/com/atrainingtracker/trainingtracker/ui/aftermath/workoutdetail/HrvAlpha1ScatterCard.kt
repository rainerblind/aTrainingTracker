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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail

import androidx.annotation.StringRes
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.formater.PaceFormatter
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.ui.components.MetricItem
import com.atrainingtracker.trainingtracker.ui.components.MetricLayout
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.LatLng
import java.util.Locale

/**
 * Resolves the modality-accurate subtitle resource for [HrvAlpha1ScatterCard] so running workouts
 * without power never display cycling power copy (`REQ-PER-035.4`).
 */
@StringRes
internal fun resolveHrvScatterSubtitleRes(
    hasHr: Boolean,
    hasPower: Boolean,
    hasPace: Boolean
): Int = when {
    hasHr && hasPower && hasPace -> R.string.hrv_scatter_card_subtitle_hr_power_pace
    hasHr && hasPower -> R.string.hrv_scatter_card_subtitle
    hasHr && hasPace -> R.string.hrv_scatter_card_subtitle_hr_pace
    hasHr -> R.string.hrv_scatter_card_subtitle_hr_only
    hasPower && hasPace -> R.string.hrv_scatter_card_subtitle_power_pace
    hasPower -> R.string.hrv_scatter_card_subtitle_power_only
    hasPace -> R.string.hrv_scatter_card_subtitle_pace_only
    else -> R.string.hrv_scatter_card_subtitle_hr_only
}

/**
 * Dedicated Workout Details card displaying DFA alpha 1 aerobic threshold dynamics,
 * ordinary least-squares regression line, threshold crosshairs, and toggleable HR/Power/Pace
 * intensity conforming to REQ-PER-035.4, REQ-PER-035.5, Rule 48, and Rule 64.
 */
@Composable
fun HrvAlpha1ScatterCard(
    points: List<PathPoint>,
    isSmoothedStream: Boolean = false,
    dfaA1ThresholdT1: Float = TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T1,
    dfaA1ThresholdT2: Float = TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T2,
    selectedMode: HrvScatterIntensityMode? = null,
    onSelectMode: ((HrvScatterIntensityMode) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val hasHr = remember(points) { points.any { it.hr != null && it.hr > 0 } }
    val hasPower = remember(points) { points.any { it.power != null && it.power > 0 } }
    val hasPace = remember(points) {
        points.any { it.speedMps != null && it.speedMps.isFinite() && it.speedMps >= HrvScatterMath.MIN_PACE_SPEED_MPS }
    }
    val availableModes = remember(hasHr, hasPower, hasPace) {
        HrvScatterMath.availableModes(hasHr = hasHr, hasPower = hasPower, hasPace = hasPace)
    }
    var internalSelectedMode by rememberSaveable(hasHr, hasPower, hasPace) {
        mutableStateOf(HrvScatterMath.defaultIntensityMode(hasHr = hasHr, hasPower = hasPower, hasPace = hasPace))
    }
    val requestedMode = selectedMode ?: internalSelectedMode
    val effectiveMode = if (requestedMode in availableModes) {
        requestedMode
    } else {
        availableModes.firstOrNull() ?: requestedMode
    }
    val scatterPoints = remember(points, effectiveMode) { HrvScatterMath.filterScatterPoints(points, effectiveMode) }
    val regression = remember(scatterPoints, dfaA1ThresholdT1, dfaA1ThresholdT2, effectiveMode) {
        HrvScatterMath.calculateLinearRegression(
            points = scatterPoints,
            t1 = dfaA1ThresholdT1.toDouble(),
            t2 = dfaA1ThresholdT2.toDouble(),
            mode = effectiveMode
        )
    }

    ElevatedCard(
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("hrv_alpha1_scatter_card")
    ) {
        HrvScatterCardContent(
            state = HrvScatterCardUiState(
                points = points,
                subtitleRes = resolveHrvScatterSubtitleRes(hasHr = hasHr, hasPower = hasPower, hasPace = hasPace),
                isSmoothedStream = isSmoothedStream,
                availableModes = availableModes,
                effectiveMode = effectiveMode,
                regression = regression,
                dfaA1ThresholdT1 = dfaA1ThresholdT1,
                dfaA1ThresholdT2 = dfaA1ThresholdT2
            ),
            onModeSelected = { mode ->
                internalSelectedMode = mode
                onSelectMode?.invoke(mode)
            }
        )
    }
}

private data class HrvScatterCardUiState(
    val points: List<PathPoint>,
    @StringRes val subtitleRes: Int,
    val isSmoothedStream: Boolean,
    val availableModes: List<HrvScatterIntensityMode>,
    val effectiveMode: HrvScatterIntensityMode,
    val regression: HrvScatterRegression?,
    val dfaA1ThresholdT1: Float,
    val dfaA1ThresholdT2: Float
)

@Composable
private fun HrvScatterCardContent(
    state: HrvScatterCardUiState,
    onModeSelected: (HrvScatterIntensityMode) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        HrvScatterCardHeaderRow(subtitleRes = state.subtitleRes)
        if (state.isSmoothedStream) {
            HrvScatterSmoothedWarningBanner()
        }
        if (state.availableModes.size > 1) {
            HrvScatterModeSelectorRow(
                availableModes = state.availableModes,
                effectiveMode = state.effectiveMode,
                onModeSelected = onModeSelected
            )
        }
        HrvScatterMetricsRow(
            regression = state.regression,
            effectiveMode = state.effectiveMode,
            dfaA1ThresholdT1 = state.dfaA1ThresholdT1,
            dfaA1ThresholdT2 = state.dfaA1ThresholdT2
        )
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            thickness = 1.dp
        )
        HrvAlpha1ScatterChart(
            points = state.points,
            intensityMode = state.effectiveMode,
            t1 = state.dfaA1ThresholdT1,
            t2 = state.dfaA1ThresholdT2,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = stringResource(R.string.hrv_scatter_artifact_suppressed),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("hrv_scatter_artifact_footnote")
        )
    }
}

@Composable
private fun HrvScatterCardHeaderRow(@StringRes subtitleRes: Int) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(id = R.drawable.ic_heart_rate),
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.hrv_scatter_card_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(subtitleRes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("hrv_scatter_subtitle")
            )
        }
    }
}

@Composable
private fun HrvScatterSmoothedWarningBanner() {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = TTColor.ArtifactWarningContainer,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, TTColor.ArtifactWarningBorder, RoundedCornerShape(8.dp))
            .testTag("hrv_scatter_smoothed_warning_banner")
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.WarningAmber,
                contentDescription = null,
                tint = TTColor.ArtifactWarningTitle,
                modifier = Modifier.size(20.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.hrv_scatter_smoothed_warning_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TTColor.ArtifactWarningTitle
                )
                Text(
                    text = stringResource(R.string.hrv_scatter_smoothed_warning_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = TTColor.ArtifactWarningDesc
                )
            }
        }
    }
}

@Composable
private fun HrvScatterModeSelectorRow(
    availableModes: List<HrvScatterIntensityMode>,
    effectiveMode: HrvScatterIntensityMode,
    onModeSelected: (HrvScatterIntensityMode) -> Unit
) {
    SingleChoiceSegmentedButtonRow(
        modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .testTag("hrv_scatter_mode_segmented_buttons")
    ) {
        availableModes.forEachIndexed { index, mode ->
            val label = when (mode) {
                HrvScatterIntensityMode.HEART_RATE -> stringResource(R.string.hrv_scatter_toggle_hr)
                HrvScatterIntensityMode.POWER -> stringResource(R.string.hrv_scatter_toggle_power)
                HrvScatterIntensityMode.PACE -> stringResource(R.string.hrv_scatter_toggle_pace)
            }
            val tag = when (mode) {
                HrvScatterIntensityMode.HEART_RATE -> "hrv_scatter_mode_hr_chip"
                HrvScatterIntensityMode.POWER -> "hrv_scatter_mode_power_chip"
                HrvScatterIntensityMode.PACE -> "hrv_scatter_mode_pace_chip"
            }
            SegmentedButton(
                selected = effectiveMode == mode,
                onClick = { onModeSelected(mode) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = availableModes.size),
                icon = {},
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                modifier = Modifier.testTag(tag)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (effectiveMode == mode) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun HrvScatterMetricsRow(
    regression: HrvScatterRegression?,
    effectiveMode: HrvScatterIntensityMode,
    dfaA1ThresholdT1: Float,
    dfaA1ThresholdT2: Float
) {
    val paceFormatter = remember { PaceFormatter() }
    val t1Formatted = formatScatterThreshold(regression?.intensityAtT1, effectiveMode, paceFormatter)
    val t2Formatted = formatScatterThreshold(regression?.intensityAtT2, effectiveMode, paceFormatter)
    val r2Val = regression?.rSquared?.takeIf { it.isFinite() }
    val r2Formatted = if (r2Val != null) String.format(Locale.US, "%.2f", r2Val) else "--"

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MetricItem(
            iconRes = null,
            label = stringResource(R.string.hrv_scatter_aerobic_threshold_fmt, dfaA1ThresholdT1),
            value = t1Formatted,
            layout = MetricLayout.VERTICAL,
            modifier = Modifier
                .weight(1f)
                .testTag("hrv_scatter_t1_metric")
        )
        MetricItem(
            iconRes = null,
            label = stringResource(R.string.hrv_scatter_anaerobic_threshold_fmt, dfaA1ThresholdT2),
            value = t2Formatted,
            layout = MetricLayout.VERTICAL,
            modifier = Modifier
                .weight(1f)
                .testTag("hrv_scatter_t2_metric")
        )
        MetricItem(
            iconRes = null,
            label = "R²",
            value = r2Formatted,
            layout = MetricLayout.VERTICAL,
            modifier = Modifier
                .weight(0.6f)
                .testTag("hrv_scatter_r2_metric")
        )
    }
}

private fun formatScatterThreshold(
    intensity: Double?,
    mode: HrvScatterIntensityMode,
    paceFormatter: PaceFormatter
): String {
    if (intensity == null || !intensity.isFinite()) return "--"
    return when (mode) {
        HrvScatterIntensityMode.PACE -> paceFormatter.format_with_units(1.0 / intensity)
        HrvScatterIntensityMode.HEART_RATE -> "${intensity.toInt()} bpm"
        HrvScatterIntensityMode.POWER -> "${intensity.toInt()} W"
    }
}

@Preview(name = "HRV Alpha1 Scatter Card — Running Pace (Light)", showBackground = true)
@Composable
private fun HrvAlpha1ScatterCardPreview() {
    val origin = LatLng(0.0, 0.0)
    val samplePoints = listOf(
        PathPoint(distance = 0.0, latLng = origin, hr = 125, speedMps = 1.85, hrvDfaA1 = 0.94, hrvArtifactRate = 0.0),
        PathPoint(distance = 100.0, latLng = origin, hr = 138, speedMps = 2.05, hrvDfaA1 = 0.84, hrvArtifactRate = 0.8),
        PathPoint(distance = 200.0, latLng = origin, hr = 148, speedMps = 2.25, hrvDfaA1 = 0.74, hrvArtifactRate = 0.2),
        PathPoint(distance = 300.0, latLng = origin, hr = 158, speedMps = 2.45, hrvDfaA1 = 0.60, hrvArtifactRate = 1.5),
        PathPoint(distance = 400.0, latLng = origin, hr = 170, speedMps = 2.65, hrvDfaA1 = 0.44, hrvArtifactRate = 0.5)
    )

    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        HrvAlpha1ScatterCard(points = samplePoints, selectedMode = HrvScatterIntensityMode.PACE)
    }
}

@Preview(name = "HRV Alpha1 Scatter Card — Dark AMOLED", showBackground = true)
@Composable
private fun HrvAlpha1ScatterCardAmoledPreview() {
    val origin = LatLng(0.0, 0.0)
    val samplePoints = listOf(
        PathPoint(
            distance = 0.0, latLng = origin, hr = 125, power = 170, speedMps = 2.0,
            hrvDfaA1 = 0.94, hrvArtifactRate = 0.0
        ),
        PathPoint(
            distance = 100.0, latLng = origin, hr = 145, power = 220, speedMps = 2.4,
            hrvDfaA1 = 0.75, hrvArtifactRate = 0.2
        ),
        PathPoint(
            distance = 200.0, latLng = origin, hr = 170, power = 290, speedMps = 2.8,
            hrvDfaA1 = 0.44, hrvArtifactRate = 0.5
        )
    )

    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        HrvAlpha1ScatterCard(points = samplePoints, selectedMode = HrvScatterIntensityMode.HEART_RATE)
    }
}
