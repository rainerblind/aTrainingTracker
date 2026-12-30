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

package com.atrainingtracker.trainingtracker.ui.settings.tuning.categories

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.ui.clusters.ClusterTuningContent
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningSliderItem
import kotlin.math.roundToInt

/**
 * Workout route clustering tuning category composable (REQ-SET-075, Rule 36, ATT-3452).
 * Single Source of Truth for algorithmic route matching preferences embedded in Advanced Settings.
 *
 * Provides:
 * - Direct route clustering tuning controls via [ClusterTuningContent].
 * - Recalculate action button guarded by a high-contrast Material 3 [AlertDialog] confirmation.
 * - Architectural decoupling: persists parameters and executes background recalculation via
 *   [WorkoutClusterRepository.recalculateClustersAsync] on the persistent repository CoroutineScope.
 * - Reactive UI state observation: disables sliders and action button during active calculation,
 *   rendering an inline indeterminate progress indicator.
 *
 * @param endpointTolerance Active endpoint tolerance in meters.
 * @param onEndpointToleranceChange Callback when endpoint tolerance changes.
 * @param apexTolerance Active apex/shape tolerance in meters.
 * @param onApexToleranceChange Callback when apex tolerance changes.
 * @param distanceTolerance Active total distance tolerance in percent.
 * @param onDistanceToleranceChange Callback when distance tolerance changes.
 * @param altitudePositionTolerance Active elevation/ascent tolerance in percent.
 * @param onAltitudePositionToleranceChange Callback when altitude tolerance changes.
 * @param useSportTypeForClustering Flag indicating whether sport type partition is enforced.
 * @param onUseSportTypeChange Callback when sport type partition toggle changes.
 * @param useAltitudePosForClustering Flag indicating whether altitude position is compared.
 * @param onUseAltitudePosChange Callback when altitude position toggle changes.
 * @param onValueChangeFinished Optional callback when slider adjustment finishes.
 */
@Composable
fun ClusterTuningSection(
    endpointTolerance: Float,
    onEndpointToleranceChange: (Float) -> Unit,
    apexTolerance: Float,
    onApexToleranceChange: (Float) -> Unit,
    distanceTolerance: Float,
    onDistanceToleranceChange: (Float) -> Unit,
    altitudePositionTolerance: Float,
    onAltitudePositionToleranceChange: (Float) -> Unit,
    useSportTypeForClustering: Boolean,
    onUseSportTypeChange: (Boolean) -> Unit,
    useAltitudePosForClustering: Boolean,
    onUseAltitudePosChange: (Boolean) -> Unit,
    clusterScoreThreshold: Float = TuningPreferencesDefaults.CLUSTER_SCORE_THRESHOLD,
    onClusterScoreThresholdChange: (Float) -> Unit = {},
    askOnNewClusterDuringImport: Boolean = TuningPreferencesDefaults.CLUSTER_ASK_ON_NEW_DURING_IMPORT,
    onAskOnNewClusterDuringImportChange: (Boolean) -> Unit = {},
    knownLocationsMinStarts: Int = TuningPreferencesDefaults.DEFAULT_KNOWN_LOCATIONS_MIN_STARTS,
    onKnownLocationsMinStartsChange: (Int) -> Unit = {},
    onValueChangeFinished: () -> Unit = {}
) {
    val context = LocalContext.current
    val repository = remember { WorkoutClusterRepository.getInstance(context) }
    val migrationStatus by repository.migrationStatus.collectAsStateWithLifecycle()
    val isRecalculating = migrationStatus != null

    var showConfirmDialog by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ClusterTuningContent(
            endpointTolerance = endpointTolerance, onEndpointToleranceChange = onEndpointToleranceChange,
            apexTolerance = apexTolerance, onApexToleranceChange = onApexToleranceChange,
            distanceTolerance = distanceTolerance, onDistanceToleranceChange = onDistanceToleranceChange,
            altitudePositionTolerance = altitudePositionTolerance,
            onAltitudePositionToleranceChange = onAltitudePositionToleranceChange,
            useSportTypeForClustering = useSportTypeForClustering, onUseSportTypeChange = onUseSportTypeChange,
            useAltitudePosForClustering = useAltitudePosForClustering, onUseAltitudePosChange = onUseAltitudePosChange,
            clusterScoreThreshold = clusterScoreThreshold,
            onClusterScoreThresholdChange = onClusterScoreThresholdChange,
            askOnNewClusterDuringImport = askOnNewClusterDuringImport,
            onAskOnNewClusterDuringImportChange = onAskOnNewClusterDuringImportChange,
            onValueChangeFinished = onValueChangeFinished, isDialog = false, enabled = !isRecalculating
        )
        ClusterRecalculateActionButton(isRecalculating = isRecalculating, onClick = { showConfirmDialog = true })
        KnownLocationsMinStartsSubSection(
            knownLocationsMinStarts = knownLocationsMinStarts,
            onKnownLocationsMinStartsChange = onKnownLocationsMinStartsChange,
            onValueChangeFinished = onValueChangeFinished
        )
    }

    if (showConfirmDialog) {
        ClusterRecalculateConfirmDialog(
            onConfirm = {
                showConfirmDialog = false
                repository.recalculateClustersAsync(
                    endpointTol = endpointTolerance, apexTol = apexTolerance, distTol = distanceTolerance,
                    altPosTol = altitudePositionTolerance, useSport = useSportTypeForClustering,
                    useAlt = useAltitudePosForClustering, scoreThreshold = clusterScoreThreshold
                )
                onValueChangeFinished()
            },
            onDismiss = { showConfirmDialog = false }
        )
    }
}

@Composable
private fun ClusterRecalculateActionButton(
    isRecalculating: Boolean,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = !isRecalculating,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError,
            disabledContainerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.6f),
            disabledContentColor = MaterialTheme.colorScheme.onError
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        if (isRecalculating) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onError
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = stringResource(R.string.cluster_tuning_recalculating))
        } else {
            Text(text = stringResource(R.string.cluster_tuning_recalculate_button))
        }
    }
}

@Composable
private fun KnownLocationsMinStartsSubSection(
    knownLocationsMinStarts: Int,
    onKnownLocationsMinStartsChange: (Int) -> Unit,
    onValueChangeFinished: () -> Unit
) {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    )

    Text(
        text = stringResource(R.string.known_locations_title),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface
    )

    TuningSliderItem(
        title = stringResource(R.string.tuning_known_locations_min_starts_label),
        valueText = stringResource(R.string.filter_min_starts_chip_format, knownLocationsMinStarts),
        helperText = stringResource(R.string.tuning_known_locations_min_starts_helper),
        defaultText = stringResource(
            R.string.tuning_default_format,
            stringResource(
                R.string.filter_min_starts_chip_format,
                TuningPreferencesDefaults.DEFAULT_KNOWN_LOCATIONS_MIN_STARTS
            )
        ),
        value = knownLocationsMinStarts.toFloat(),
        onValueChange = { raw ->
            onKnownLocationsMinStartsChange(
                raw.roundToInt().coerceIn(
                    TuningPreferencesDefaults.MIN_KNOWN_LOCATIONS_MIN_STARTS,
                    TuningPreferencesDefaults.MAX_KNOWN_LOCATIONS_MIN_STARTS
                )
            )
        },
        valueRange = TuningPreferencesDefaults.MIN_KNOWN_LOCATIONS_MIN_STARTS.toFloat()..
            TuningPreferencesDefaults.MAX_KNOWN_LOCATIONS_MIN_STARTS.toFloat(),
        steps = TuningPreferencesDefaults.MAX_KNOWN_LOCATIONS_MIN_STARTS -
            TuningPreferencesDefaults.MIN_KNOWN_LOCATIONS_MIN_STARTS - 1,
        onValueChangeFinished = onValueChangeFinished,
        modifier = Modifier.testTag("tuning_known_locations_min_starts_slider")
    )
}

@Composable
private fun ClusterRecalculateConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        title = {
            Text(text = stringResource(R.string.cluster_tuning_recalculate_button))
        },
        text = {
            Text(text = stringResource(R.string.cluster_tuning_warning))
        },
        confirmButton = {
            AppDialogActions.DestructiveConfirmButton(
                onClick = onConfirm,
                text = stringResource(R.string.cluster_tuning_recalculate_button),
                maxLines = 2
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.cancel))
            }
        }
    )
}
