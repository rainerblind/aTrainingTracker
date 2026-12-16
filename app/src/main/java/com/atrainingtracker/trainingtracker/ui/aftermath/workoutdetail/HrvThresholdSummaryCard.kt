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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.atrainingtracker.banalservice.sensor.formater.PaceFormatter
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.components.MetricItem
import com.atrainingtracker.trainingtracker.ui.components.MetricLayout
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.zones.ConsensusGateStatus
import com.atrainingtracker.trainingtracker.zones.HrvSessionThreshold
import com.atrainingtracker.trainingtracker.zones.HrvZoneComparisonMath
import com.google.android.gms.maps.model.LatLng
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Resolves the modality-accurate subtitle for the Training Zone Comparison block in
 * [HrvThresholdSummaryCard] so non-power workouts never display `"Coggan Power"` copy (`REQ-PER-037.4`).
 */
@StringRes
internal fun resolveZoneComparisonSubtitleRes(
    showPowerComparison: Boolean,
    showHrComparison: Boolean
): Int = when {
    showPowerComparison && showHrComparison -> R.string.hrv_zone_comparison_subtitle
    showPowerComparison -> R.string.hrv_zone_comparison_subtitle_power_only
    else -> R.string.hrv_zone_comparison_subtitle_hr_only
}

/**
 * Workout Details card displaying lag-aligned, confidence-gated physiological thresholds
 * (HRVT1 aerobic, HRVT2 anaerobic) derived from centered post-workout DFA alpha 1 telemetry
 * and comparing them against configured Coggan Power and Heart Rate training zones
 * pursuant to REQ-PER-036, REQ-PER-037, Rule 23, and Rule 81.
 */
@Suppress("LongMethod", "CyclomaticComplexMethod")
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HrvThresholdSummaryCard(
    points: List<PathPoint>,
    protocolType: HrvProtocolType = HrvProtocolType.FREE_WORKOUT,
    dfaA1ThresholdT1: Float = TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T1,
    dfaA1ThresholdT2: Float = TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T2,
    configuredFtp: Int? = null,
    configuredHrMax: Int? = null,
    hrZoneThresholds: HeartRateZoneThresholds? = null,
    recentSessions: List<HrvSessionThreshold> = emptyList(),
    onUpdateFtp: ((newFtp: Int) -> Unit)? = null,
    onUpdatePowerThresholds: ((newFtp: Int, lt1PowerWatts: Int?) -> Unit)? = null,
    onUpdateHrZones: ((newHrvt1: Int, newHrvt2: Int) -> Unit)? = null,
    onCalibrateMader: ((pT1: Int?, pT2: Int?) -> Unit)? = null,
    selectedMode: HrvScatterIntensityMode? = null,
    onSelectMode: ((HrvScatterIntensityMode) -> Unit)? = null,
    currentWorkoutId: Long = 0L,
    currentTimestampMs: Long? = null,
    modifier: Modifier = Modifier
) {
    // Graceful omission for workouts without valid HRV data (REQ-PER-036.6)
    val hasHrv = remember(points) {
        points.any { it.hrvDfaA1 != null }
    }
    if (!hasHrv || points.isEmpty()) {
        return
    }

    val hasHr = remember(points) {
        points.any { it.hr != null && it.hr > 0 }
    }
    val hasPower = remember(points) {
        points.any { it.power != null && it.power > 0 }
    }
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
        availableModes.firstOrNull() ?: HrvScatterIntensityMode.HEART_RATE
    }

    val estimate = remember(points, effectiveMode, protocolType, dfaA1ThresholdT1, dfaA1ThresholdT2) {
        HrvThresholdEstimator.estimateThresholds(
            points = points,
            mode = effectiveMode,
            protocolType = protocolType,
            dfaA1ThresholdT1 = dfaA1ThresholdT1.toDouble(),
            dfaA1ThresholdT2 = dfaA1ThresholdT2.toDouble()
        )
    }

    // Power thresholds evaluation for Zone Comparison
    val powerEstimate = remember(points, protocolType, dfaA1ThresholdT1, dfaA1ThresholdT2, hasPower) {
        if (hasPower) {
            if (effectiveMode == HrvScatterIntensityMode.POWER) estimate else {
                HrvThresholdEstimator.estimateThresholds(
                    points = points,
                    mode = HrvScatterIntensityMode.POWER,
                    protocolType = protocolType,
                    dfaA1ThresholdT1 = dfaA1ThresholdT1.toDouble(),
                    dfaA1ThresholdT2 = dfaA1ThresholdT2.toDouble()
                )
            }
        } else null
    }

    // Heart rate thresholds evaluation for Zone Comparison
    val hrEstimate = remember(points, protocolType, dfaA1ThresholdT1, dfaA1ThresholdT2, hasHr) {
        if (hasHr) {
            if (effectiveMode == HrvScatterIntensityMode.HEART_RATE) estimate else {
                HrvThresholdEstimator.estimateThresholds(
                    points = points,
                    mode = HrvScatterIntensityMode.HEART_RATE,
                    protocolType = protocolType,
                    dfaA1ThresholdT1 = dfaA1ThresholdT1.toDouble(),
                    dfaA1ThresholdT2 = dfaA1ThresholdT2.toDouble()
                )
            }
        } else null
    }

    val comparison = remember(
        powerEstimate,
        hrEstimate,
        configuredFtp,
        configuredHrMax,
        hrZoneThresholds,
        recentSessions,
        protocolType,
        currentWorkoutId,
        currentTimestampMs
    ) {
        HrvZoneComparisonMath.computeComparison(
            hrvt1Watts = powerEstimate?.hrvt1?.intensity,
            hrvt2Watts = powerEstimate?.hrvt2?.intensity,
            configuredFtp = configuredFtp,
            hrvt1Bpm = hrEstimate?.hrvt1?.intensity,
            hrvt2Bpm = hrEstimate?.hrvt2?.intensity,
            configuredHrMax = configuredHrMax,
            hrZoneThresholds = hrZoneThresholds,
            currentProtocol = protocolType,
            currentConfidence = powerEstimate?.overallConfidence ?: estimate.overallConfidence,
            currentTimestampMs = currentTimestampMs ?: System.currentTimeMillis(),
            recentSessions = recentSessions,
            currentHrConfidence = hrEstimate?.overallConfidence ?: estimate.overallConfidence,
            currentWorkoutId = currentWorkoutId
        )
    }

    var showConfirmDialog by rememberSaveable { mutableStateOf(false) }
    var showHrConfirmDialog by rememberSaveable { mutableStateOf(false) }

    val paceFormatter = remember { PaceFormatter() }

    val unitStr = when (effectiveMode) {
        HrvScatterIntensityMode.HEART_RATE -> "bpm"
        HrvScatterIntensityMode.POWER -> "W"
        HrvScatterIntensityMode.PACE -> ""
    }

    val noEstimateStr = stringResource(R.string.hrv_threshold_no_estimate)

    fun formatIntensity(intensity: Double?): String {
        if (intensity == null || !intensity.isFinite()) return noEstimateStr
        return if (effectiveMode == HrvScatterIntensityMode.PACE) {
            paceFormatter.format_with_units(intensity)
        } else {
            "${intensity.toInt()} $unitStr"
        }
    }

    val hrvt1Formatted = formatIntensity(estimate.hrvt1.intensity)
    val hrvt2Formatted = formatIntensity(estimate.hrvt2.intensity)
    val r2Formatted = estimate.rSquared?.takeIf { it.isFinite() }?.let { String.format(Locale.US, "%.2f", it) }
        ?: stringResource(R.string.hrv_threshold_no_estimate)

    ElevatedCard(
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.testTag("hrv_threshold_summary_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header Row: Icon, Titles & Provenance Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Timeline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.hrv_threshold_card_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.hrv_threshold_card_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Protocol Provenance Badge Row
            val provenanceText = when (protocolType) {
                HrvProtocolType.FREE_WORKOUT -> stringResource(R.string.hrv_threshold_provenance_free)
                HrvProtocolType.GUIDED_STEP -> stringResource(R.string.hrv_threshold_provenance_step)
                HrvProtocolType.GUIDED_RAMP -> stringResource(R.string.hrv_threshold_provenance_ramp)
            }
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.testTag("hrv_threshold_provenance_badge")
            ) {
                Text(
                    text = provenanceText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            // Mode Selector Segmented Buttons (if multiple telemetry modalities exist)
            if (availableModes.size > 1) {
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                        .testTag("hrv_threshold_mode_selector")
                ) {
                    availableModes.forEachIndexed { index, mode ->
                        val labelRes = when (mode) {
                            HrvScatterIntensityMode.HEART_RATE -> R.string.hrv_scatter_toggle_hr
                            HrvScatterIntensityMode.POWER -> R.string.hrv_scatter_toggle_power
                            HrvScatterIntensityMode.PACE -> R.string.hrv_scatter_toggle_pace
                        }
                        val tag = when (mode) {
                            HrvScatterIntensityMode.HEART_RATE -> "hrv_threshold_mode_hr_chip"
                            HrvScatterIntensityMode.POWER -> "hrv_threshold_mode_power_chip"
                            HrvScatterIntensityMode.PACE -> "hrv_threshold_mode_pace_chip"
                        }
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = availableModes.size),
                            onClick = {
                                internalSelectedMode = mode
                                onSelectMode?.invoke(mode)
                            },
                            selected = effectiveMode == mode,
                            icon = {},
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            modifier = Modifier.testTag(tag),
                            label = {
                                Text(
                                    text = stringResource(labelRes),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (effectiveMode == mode) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }
            }

            // Metrics Row: modality-appropriate T1, T2, R²
            val t1LabelRes = when (effectiveMode) {
                HrvScatterIntensityMode.HEART_RATE -> R.string.hrv_threshold_hrvt1_label
                HrvScatterIntensityMode.POWER -> R.string.hrv_threshold_power_t1_label
                HrvScatterIntensityMode.PACE -> R.string.hrv_threshold_pace_t1_label
            }
            val t2LabelRes = when (effectiveMode) {
                HrvScatterIntensityMode.HEART_RATE -> R.string.hrv_threshold_hrvt2_label
                HrvScatterIntensityMode.POWER -> R.string.hrv_threshold_power_t2_label
                HrvScatterIntensityMode.PACE -> R.string.hrv_threshold_pace_t2_label
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricItem(
                    iconRes = null,
                    label = stringResource(t1LabelRes),
                    value = hrvt1Formatted,
                    layout = MetricLayout.VERTICAL,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("hrv_threshold_hrvt1_metric")
                )
                MetricItem(
                    iconRes = null,
                    label = stringResource(t2LabelRes),
                    value = hrvt2Formatted,
                    layout = MetricLayout.VERTICAL,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("hrv_threshold_hrvt2_metric")
                )
                MetricItem(
                    iconRes = null,
                    label = "R²",
                    value = r2Formatted,
                    layout = MetricLayout.VERTICAL,
                    modifier = Modifier
                        .weight(0.6f)
                        .testTag("hrv_threshold_r2_metric")
                )
            }

            HorizontalDivider()

            // Confidence & Quality Statistics FlowRow (guarantees >= 8 dp clearance & clean wrap)
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("hrv_threshold_confidence_row"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                // Confidence Chip
                val badgeStyle = when (estimate.overallConfidence) {
                    ThresholdConfidence.HIGH -> Quadruple(
                        MaterialTheme.colorScheme.primaryContainer,
                        MaterialTheme.colorScheme.onPrimaryContainer,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.3f),
                        R.string.hrv_threshold_confidence_high
                    )
                    ThresholdConfidence.MEDIUM -> Quadruple(
                        TTColor.ArtifactWarningContainer,
                        TTColor.ArtifactWarningTitle,
                        TTColor.ArtifactWarningBorder,
                        R.string.hrv_threshold_confidence_medium
                    )
                    ThresholdConfidence.LOW -> Quadruple(
                        MaterialTheme.colorScheme.surfaceVariant,
                        MaterialTheme.colorScheme.onSurfaceVariant,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                        R.string.hrv_threshold_confidence_low
                    )
                    ThresholdConfidence.INSUFFICIENT_SPAN -> Quadruple(
                        MaterialTheme.colorScheme.surfaceVariant,
                        MaterialTheme.colorScheme.onSurfaceVariant,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                        R.string.hrv_threshold_insufficient_span
                    )
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = badgeStyle.first,
                    modifier = Modifier
                        .border(1.dp, badgeStyle.third, RoundedCornerShape(8.dp))
                        .testTag("hrv_threshold_confidence_badge")
                ) {
                    Text(
                        text = stringResource(badgeStyle.fourth),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = badgeStyle.second,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }

                // Sample count & Mean artifact percentage
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.testTag("hrv_threshold_stats_group")
                ) {
                    val nLabel = if (protocolType == HrvProtocolType.GUIDED_STEP) {
                        stringResource(R.string.hrv_threshold_stat_neff_steps, estimate.effectiveSampleSize)
                    } else {
                        stringResource(R.string.hrv_threshold_stat_neff, estimate.effectiveSampleSize)
                    }
                    Text(
                        text = nLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = "•",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(R.string.hrv_threshold_stat_artifact, estimate.meanArtifactRate),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            // Diagnostic Feedback / Informational Warning Notice
            val diagnosticRes = estimate.hrvt1.diagnosticReasonRes ?: estimate.hrvt2.diagnosticReasonRes
            if (diagnosticRes != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("hrv_threshold_diagnostic_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    val minMedN = if (protocolType == HrvProtocolType.GUIDED_STEP) 4 else 8
                    val diagnosticText = when (diagnosticRes) {
                        R.string.hrv_threshold_diag_high_artifact -> stringResource(diagnosticRes, estimate.meanArtifactRate)
                        R.string.hrv_threshold_diag_short_duration -> stringResource(diagnosticRes, estimate.effectiveSampleSize, minMedN)
                        R.string.hrv_threshold_diag_low_r2 -> stringResource(diagnosticRes, estimate.rSquared ?: 0.0, 0.55)
                        else -> stringResource(diagnosticRes)
                    }
                    Text(
                        text = diagnosticText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (estimate.overallConfidence != ThresholdConfidence.HIGH) {
                Text(
                    text = stringResource(R.string.hrv_threshold_informative_only),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }

            // Training Zone Comparison & Multi-Session Consensus Section (REQ-PER-037 / REQ-UI-527.5)
            // Scoped off in PACE mode where HR/Power zone comparisons do not apply.
            val showPowerComparison = effectiveMode != HrvScatterIntensityMode.PACE &&
                hasPower && configuredFtp != null && configuredFtp > 0
            val showHrComparison = effectiveMode != HrvScatterIntensityMode.PACE &&
                hasHr && configuredHrMax != null && configuredHrMax > 0
            val hasZoneData = showPowerComparison || showHrComparison
            if (hasZoneData) {
                HorizontalDivider()

                val zoneComparisonSubtitleRes = resolveZoneComparisonSubtitleRes(
                    showPowerComparison = showPowerComparison,
                    showHrComparison = showHrComparison
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("hrv_zone_comparison_section"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Section Title Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.hrv_zone_comparison_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(zoneComparisonSubtitleRes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("hrv_zone_comparison_subtitle")
                            )
                        }
                    }

                    // Power Zone Delta Comparison & Consensus
                    if (showPowerComparison) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.hrv_zone_comparison_power_header),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = stringResource(R.string.hrv_zone_comparison_configured_ftp, configuredFtp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                comparison.powerT1Delta?.let { delta ->
                                    val sign = if (delta.deltaWatts >= 0) "+${delta.deltaWatts}" else "${delta.deltaWatts}"
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.testTag("hrv_power_delta_t1")
                                    ) {
                                        Text(
                                            text = stringResource(R.string.hrv_zone_comparison_hrvt1_power_delta, sign),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                                comparison.powerT2Delta?.let { delta ->
                                    val sign = if (delta.deltaWatts >= 0) "+${delta.deltaWatts}" else "${delta.deltaWatts}"
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.testTag("hrv_power_delta_t2")
                                    ) {
                                        Text(
                                            text = stringResource(R.string.hrv_zone_comparison_hrvt2_power_delta, sign),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Power Consensus Status Indicator Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val isUnlocked = comparison.consensusGate.status == ConsensusGateStatus.UNLOCKED
                            val badgeBg = if (isUnlocked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                            val badgeFg = if (isUnlocked) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            val badgeText = if (isUnlocked) stringResource(R.string.hrv_consensus_badge_unlocked) else stringResource(R.string.hrv_consensus_badge_locked)

                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = badgeBg,
                                modifier = Modifier.testTag("hrv_consensus_badge")
                            ) {
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = badgeFg,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }

                            val reasonText = if (comparison.consensusGate.reasonParam != null) {
                                stringResource(comparison.consensusGate.reasonResId, comparison.consensusGate.reasonParam)
                            } else {
                                stringResource(comparison.consensusGate.reasonResId)
                            }
                            Text(
                                text = reasonText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Heart Rate Zone Informational Comparison
                    if (showHrComparison) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.hrv_zone_comparison_hr_header),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )

                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                comparison.hrT1Delta?.let { delta ->
                                    val sign = if (delta.deltaBpm >= 0) "+${delta.deltaBpm}" else "${delta.deltaBpm}"
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.testTag("hrv_hr_delta_t1")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = stringResource(R.string.hrv_zone_comparison_hrvt1_hr_delta, sign),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Medium
                                            )
                                            if (delta.percentHrMax.isFinite()) {
                                                Text(
                                                    text = "(${stringResource(R.string.hrv_zone_comparison_hrvt1_pct_hrmax, delta.percentHrMax.roundToInt())})",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                                comparison.hrT2Delta?.let { delta ->
                                    val sign = if (delta.deltaBpm >= 0) "+${delta.deltaBpm}" else "${delta.deltaBpm}"
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.testTag("hrv_hr_delta_t2")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = stringResource(R.string.hrv_zone_comparison_hrvt2_hr_delta, sign),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Medium
                                            )
                                            if (delta.percentHrMax.isFinite()) {
                                                Text(
                                                    text = "(${stringResource(R.string.hrv_zone_comparison_hrvt2_pct_hrmax, delta.percentHrMax.roundToInt())})",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Tooltip for HR informational invariant
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 2.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = stringResource(R.string.hrv_zone_comparison_hr_tooltip),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            // HR Consensus Status Row
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val isHrUnlocked = comparison.hrConsensusGate.status == ConsensusGateStatus.UNLOCKED
                                val hrBadgeBg = if (isHrUnlocked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                                val hrBadgeFg = if (isHrUnlocked) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                val hrBadgeText = if (isHrUnlocked) stringResource(R.string.hrv_consensus_badge_unlocked) else stringResource(R.string.hrv_consensus_badge_locked)

                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = hrBadgeBg,
                                    modifier = Modifier.testTag("hrv_hr_consensus_badge")
                                ) {
                                    Text(
                                        text = hrBadgeText,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = hrBadgeFg,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }

                                val hrReasonText = if (comparison.hrConsensusGate.reasonParam != null) {
                                    stringResource(comparison.hrConsensusGate.reasonResId, comparison.hrConsensusGate.reasonParam)
                                } else {
                                    stringResource(comparison.hrConsensusGate.reasonResId)
                                }
                                Text(
                                    text = hrReasonText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // Action Buttons Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (showPowerComparison) {
                            val isUnlocked = comparison.consensusGate.status == ConsensusGateStatus.UNLOCKED
                            val suggestedFtp = comparison.consensusGate.suggestedFtp
                            Button(
                                onClick = { showConfirmDialog = true },
                                enabled = isUnlocked && suggestedFtp != null && (onUpdatePowerThresholds != null || onUpdateFtp != null),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("hrv_btn_update_power_zones")
                            ) {
                                Text(stringResource(R.string.hrv_zone_comparison_btn_update_power))
                            }
                        }

                        if (showHrComparison) {
                            val isHrUnlocked = comparison.hrConsensusGate.status == ConsensusGateStatus.UNLOCKED
                            val suggestedT1 = comparison.hrConsensusGate.suggestedHrvt1Bpm
                            val suggestedT2 = comparison.hrConsensusGate.suggestedHrvt2Bpm
                            Button(
                                onClick = { showHrConfirmDialog = true },
                                enabled = isHrUnlocked && suggestedT1 != null && suggestedT2 != null && onUpdateHrZones != null,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("hrv_btn_update_hr_zones")
                            ) {
                                Text(stringResource(R.string.hrv_zone_comparison_btn_update_hr))
                            }
                        }

                        if (showPowerComparison) {
                            val pT1 = powerEstimate?.hrvt1?.intensity?.takeIf { it.isFinite() }?.roundToInt()
                            val pT2 = powerEstimate?.hrvt2?.intensity?.takeIf { it.isFinite() }?.roundToInt()
                            if (onCalibrateMader != null && (pT1 != null || pT2 != null)) {
                                OutlinedButton(
                                    onClick = { onCalibrateMader(pT1, pT2) },
                                    modifier = Modifier.testTag("hrv_btn_calibrate_mader")
                                ) {
                                    Text(stringResource(R.string.hrv_zone_comparison_forward_mader))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Modal Confirmation Dialog for Updating Power Zones (REQ-PER-037.5)
    if (showConfirmDialog && comparison.consensusGate.suggestedFtp != null) {
        val targetFtp = comparison.consensusGate.suggestedFtp
        val oldFtp = configuredFtp ?: 0
        val protocolStr = when (protocolType) {
            HrvProtocolType.GUIDED_STEP -> stringResource(R.string.hrv_test_protocol_step)
            HrvProtocolType.GUIDED_RAMP -> stringResource(R.string.hrv_test_protocol_ramp)
            HrvProtocolType.FREE_WORKOUT -> stringResource(R.string.hrv_threshold_provenance_free)
        }
        val adjustmentStr = when (protocolType) {
            HrvProtocolType.GUIDED_RAMP -> stringResource(R.string.hrv_zone_comparison_adjustment_ramp)
            HrvProtocolType.GUIDED_STEP -> stringResource(R.string.hrv_zone_comparison_adjustment_step)
            HrvProtocolType.FREE_WORKOUT -> stringResource(R.string.hrv_zone_comparison_adjustment_free)
        }

        AlertDialog(
            onDismissRequest = { showConfirmDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            title = {
                Text(stringResource(R.string.hrv_zone_comparison_dialog_title))
            },
            text = {
                Text(
                    text = stringResource(
                        R.string.hrv_zone_comparison_dialog_body,
                        oldFtp,
                        targetFtp,
                        protocolStr,
                        adjustmentStr
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val estimatedLt1Watts = powerEstimate?.hrvt1?.intensity?.takeIf { it.isFinite() }?.roundToInt()
                        if (onUpdatePowerThresholds != null) {
                            onUpdatePowerThresholds.invoke(targetFtp, estimatedLt1Watts)
                        } else {
                            onUpdateFtp?.invoke(targetFtp)
                        }
                        showConfirmDialog = false
                    },
                    modifier = Modifier.testTag("hrv_btn_dialog_confirm")
                ) {
                    Text(stringResource(R.string.hrv_zone_comparison_dialog_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showConfirmDialog = false },
                    modifier = Modifier.testTag("hrv_btn_dialog_cancel")
                ) {
                    Text(stringResource(R.string.hrv_zone_comparison_dialog_cancel))
                }
            },
            modifier = Modifier.testTag("hrv_power_zone_confirm_dialog")
        )
    }

    // Modal Confirmation Dialog for Updating Heart Rate Zones (REQ-PER-037.7)
    if (showHrConfirmDialog && comparison.hrConsensusGate.suggestedHrvt1Bpm != null && comparison.hrConsensusGate.suggestedHrvt2Bpm != null) {
        val targetT1 = comparison.hrConsensusGate.suggestedHrvt1Bpm
        val targetT2 = comparison.hrConsensusGate.suggestedHrvt2Bpm
        val currentZ2 = hrZoneThresholds?.z2Max ?: configuredHrMax?.let { (0.69 * it).roundToInt() } ?: 0
        val currentZ4 = hrZoneThresholds?.z4Max ?: configuredHrMax?.let { (0.89 * it).roundToInt() } ?: 0
        val protocolStr = when (protocolType) {
            HrvProtocolType.GUIDED_STEP -> stringResource(R.string.hrv_test_protocol_step)
            HrvProtocolType.GUIDED_RAMP -> stringResource(R.string.hrv_test_protocol_ramp)
            HrvProtocolType.FREE_WORKOUT -> stringResource(R.string.hrv_threshold_provenance_free)
        }

        AlertDialog(
            onDismissRequest = { showHrConfirmDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            title = {
                Text(stringResource(R.string.hrv_zone_comparison_dialog_hr_title))
            },
            text = {
                Text(
                    text = stringResource(
                        R.string.hrv_zone_comparison_dialog_hr_body,
                        targetT1,
                        currentZ2,
                        targetT2,
                        currentZ4,
                        protocolStr
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateHrZones?.invoke(targetT1, targetT2)
                        showHrConfirmDialog = false
                    },
                    modifier = Modifier.testTag("hrv_btn_dialog_confirm_hr")
                ) {
                    Text(stringResource(R.string.hrv_zone_comparison_dialog_hr_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showHrConfirmDialog = false },
                    modifier = Modifier.testTag("hrv_btn_dialog_cancel_hr")
                ) {
                    Text(stringResource(R.string.hrv_zone_comparison_dialog_hr_cancel))
                }
            },
            modifier = Modifier.testTag("hrv_hr_zone_confirm_dialog")
        )
    }
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Preview(name = "HRV Threshold Summary Card — Light", showBackground = true)
@Composable
private fun HrvThresholdSummaryCardPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        val dummyPoints = listOf(
            PathPoint(
                distance = 0.0,
                latLng = LatLng(48.0, 11.0),
                altitude = 500.0,
                timeSec = 600L,
                hr = 135,
                power = 180,
                speedMps = 2.0,
                hrvDfaA1 = 0.90,
                hrvArtifactRate = 1.2
            ),
            PathPoint(
                distance = 1000.0,
                latLng = LatLng(48.01, 11.01),
                altitude = 500.0,
                timeSec = 1800L,
                hr = 170,
                power = 260,
                speedMps = 2.7,
                hrvDfaA1 = 0.44,
                hrvArtifactRate = 1.5
            )
        )
        HrvThresholdSummaryCard(
            points = dummyPoints,
            configuredFtp = 250,
            configuredHrMax = 190
        )
    }
}

@Preview(name = "HRV Threshold Summary Card — Running AMOLED", showBackground = true)
@Composable
private fun HrvThresholdSummaryCardRunningAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        val dummyPoints = listOf(
            PathPoint(
                distance = 0.0,
                latLng = LatLng(48.0, 11.0),
                altitude = 500.0,
                timeSec = 600L,
                hr = 135,
                speedMps = 1.9,
                hrvDfaA1 = 0.90,
                hrvArtifactRate = 0.7
            ),
            PathPoint(
                distance = 1000.0,
                latLng = LatLng(48.01, 11.01),
                altitude = 500.0,
                timeSec = 1800L,
                hr = 165,
                speedMps = 2.5,
                hrvDfaA1 = 0.62,
                hrvArtifactRate = 0.8
            )
        )
        HrvThresholdSummaryCard(
            points = dummyPoints,
            configuredFtp = 250,
            configuredHrMax = 190
        )
    }
}
