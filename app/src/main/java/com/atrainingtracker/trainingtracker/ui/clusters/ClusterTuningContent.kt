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

package com.atrainingtracker.trainingtracker.ui.clusters

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningSliderItem
import com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningToggleItem
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults

/**
 * Reusable, canonical workout route clustering tuning content (REQ-SET-075, Rule 36).
 * Single Source of Truth for clustering parameters shared across Advanced Settings,
 * standalone tuning screen, and import backup tabs.
 */
@Composable
fun ClusterTuningContent(
    endpointTolerance: Float,
    onEndpointToleranceChange: (Float) -> Unit,
    apexTolerance: Float,
    onApexToleranceChange: (Float) -> Unit,
    distanceTolerance: Float,
    onDistanceToleranceChange: (Float) -> Unit,
    altitudePositionTolerance: Float = 400f,
    onAltitudePositionToleranceChange: (Float) -> Unit = {},
    useSportTypeForClustering: Boolean = true,
    onUseSportTypeChange: (Boolean) -> Unit = {},
    useAltitudePosForClustering: Boolean = true,
    onUseAltitudePosChange: (Boolean) -> Unit = {},
    clusterScoreThreshold: Float = TuningPreferencesDefaults.CLUSTER_SCORE_THRESHOLD,
    onClusterScoreThresholdChange: (Float) -> Unit = {},
    askOnNewClusterDuringImport: Boolean = TuningPreferencesDefaults.CLUSTER_ASK_ON_NEW_DURING_IMPORT,
    onAskOnNewClusterDuringImportChange: (Boolean) -> Unit = {},
    onValueChangeFinished: () -> Unit = {},
    isDialog: Boolean = false,
    enabled: Boolean = true
) {
    var showDetails by remember { mutableStateOf(false) }

    // Constants for mapping
    val endRange = 10f..500f
    val apexRange = 10f..500f
    val distRange = 0.01f..0.2f
    val altRange = 10f..500f
    val scoreRange = TuningPreferencesDefaults.MIN_CLUSTER_SCORE_THRESHOLD..
        TuningPreferencesDefaults.MAX_CLUSTER_SCORE_THRESHOLD

    // Derived master sensitivity (average of normalized values)
    val currentMasterValue = remember(
        endpointTolerance, apexTolerance, distanceTolerance,
        altitudePositionTolerance, clusterScoreThreshold, useAltitudePosForClustering
    ) {
        val nEnd = (endpointTolerance - endRange.start) / (endRange.endInclusive - endRange.start)
        val nApex = (apexTolerance - apexRange.start) / (apexRange.endInclusive - apexRange.start)
        val nDist = (distanceTolerance - distRange.start) / (distRange.endInclusive - distRange.start)
        val nScore = (clusterScoreThreshold - scoreRange.start) / (scoreRange.endInclusive - scoreRange.start)
        if (useAltitudePosForClustering) {
            val nAlt = (altitudePositionTolerance - altRange.start) / (altRange.endInclusive - altRange.start)
            (nEnd + nApex + nDist + nAlt + nScore) / 5f
        } else {
            (nEnd + nApex + nDist + nScore) / 4f
        }
    }

    val verticalSpacing = if (isDialog) 12.dp else 24.dp

    Column(verticalArrangement = Arrangement.spacedBy(verticalSpacing)) {
        // 1. Master Slider
        Column {
            Text(
                text = stringResource(R.string.cluster_tuning_master_label),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Slider(
                value = currentMasterValue,
                onValueChange = { sensitivity ->
                    onEndpointToleranceChange(endRange.start + (endRange.endInclusive - endRange.start) * sensitivity)
                    onApexToleranceChange(apexRange.start + (apexRange.endInclusive - apexRange.start) * sensitivity)
                    val nextDist = distRange.start + (distRange.endInclusive - distRange.start) * sensitivity
                    onDistanceToleranceChange(nextDist)
                    val nextScore = scoreRange.start + (scoreRange.endInclusive - scoreRange.start) * sensitivity
                    onClusterScoreThresholdChange(nextScore)
                    if (useAltitudePosForClustering) {
                        val nextAlt = altRange.start + (altRange.endInclusive - altRange.start) * sensitivity
                        onAltitudePositionToleranceChange(nextAlt)
                    }
                },
                onValueChangeFinished = onValueChangeFinished,
                valueRange = 0f..1f,
                enabled = enabled
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(stringResource(R.string.cluster_tuning_strict), style = MaterialTheme.typography.labelSmall)
                Text(stringResource(R.string.cluster_tuning_relaxed), style = MaterialTheme.typography.labelSmall)
            }
        }

        // 2. Import Route Prompting Toggle (ATT-9013 / REQ-MIG-060)
        TuningToggleItem(
            title = stringResource(R.string.cluster_tuning_ask_on_new_import_label),
            summary = stringResource(R.string.cluster_tuning_ask_on_new_import_summary),
            isChecked = askOnNewClusterDuringImport,
            onCheckedChange = onAskOnNewClusterDuringImportChange,
            enabled = enabled,
            modifier = Modifier.testTag("cluster_tuning_ask_on_new_import_toggle")
        )

        // 3. Details Toggle
        TuningToggleItem(
            title = stringResource(R.string.cluster_tuning_show_details),
            isChecked = showDetails,
            onCheckedChange = { showDetails = it },
            enabled = enabled,
            modifier = Modifier.testTag("cluster_tuning_show_details_toggle")
        )

        // 3. Detailed Parameters (Optional)
        if (showDetails) {
            val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
            val isImperial = TrainingApplication.getUnit() == MyUnits.IMPERIAL
            val lengthUnit = stringResource(
                if (isImperial) R.string.units_distance_imperial else R.string.units_distance_metric
            )
            val lengthMultiplier = if (isImperial) (1.0 / BANALService.METER_PER_MILE).toFloat() else 0.001f

            // A. Switches above sliders
            // Sport Type Awareness (ATT-350)
            TuningToggleItem(
                title = stringResource(R.string.cluster_tuning_use_sport_type_label),
                summary = stringResource(R.string.cluster_tuning_use_sport_type_summary),
                isChecked = useSportTypeForClustering,
                onCheckedChange = onUseSportTypeChange,
                enabled = enabled
            )

            // Altitude Extrema Awareness (ATT-502, REQ-SET-065)
            TuningToggleItem(
                title = stringResource(R.string.cluster_tuning_use_altitude_label),
                summary = stringResource(R.string.cluster_tuning_use_altitude_summary),
                isChecked = useAltitudePosForClustering,
                onCheckedChange = onUseAltitudePosChange,
                enabled = enabled
            )

            // B. Tolerance Sliders
            TuningSliderItem(
                title = stringResource(R.string.cluster_tuning_endpoint_label),
                valueText = String.format(locale, "%.3f %s", endpointTolerance * lengthMultiplier, lengthUnit),
                helperText = "",
                defaultText = "",
                value = endpointTolerance,
                onValueChange = onEndpointToleranceChange,
                onValueChangeFinished = onValueChangeFinished,
                valueRange = endRange,
                enabled = enabled
            )

            TuningSliderItem(
                title = stringResource(R.string.cluster_tuning_apex_label),
                valueText = String.format(locale, "%.3f %s", apexTolerance * lengthMultiplier, lengthUnit),
                helperText = "",
                defaultText = "",
                value = apexTolerance,
                onValueChange = onApexToleranceChange,
                onValueChangeFinished = onValueChangeFinished,
                valueRange = apexRange,
                enabled = enabled
            )

            TuningSliderItem(
                title = stringResource(R.string.cluster_tuning_distance_label),
                valueText = String.format(
                    locale, "%.0f %s", distanceTolerance * 100f, stringResource(R.string.units_percent)
                ),
                helperText = "",
                defaultText = "",
                value = distanceTolerance,
                onValueChange = onDistanceToleranceChange,
                onValueChangeFinished = onValueChangeFinished,
                valueRange = distRange,
                enabled = enabled
            )

            TuningSliderItem(
                title = stringResource(R.string.cluster_tuning_altitude_pos_label),
                valueText = String.format(locale, "%.3f %s", altitudePositionTolerance * lengthMultiplier, lengthUnit),
                helperText = "",
                defaultText = "",
                value = altitudePositionTolerance,
                onValueChange = onAltitudePositionToleranceChange,
                onValueChangeFinished = onValueChangeFinished,
                valueRange = altRange,
                enabled = enabled && useAltitudePosForClustering
            )

            TuningSliderItem(
                title = stringResource(R.string.cluster_tuning_score_threshold_label),
                valueText = String.format(locale, "%.1f", clusterScoreThreshold),
                helperText = stringResource(R.string.cluster_tuning_score_threshold_helper),
                defaultText = "",
                value = clusterScoreThreshold,
                onValueChange = onClusterScoreThresholdChange,
                onValueChangeFinished = onValueChangeFinished,
                valueRange = scoreRange,
                steps = 19,
                enabled = enabled
            )
        }
    }
}
