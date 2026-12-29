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

package com.atrainingtracker.trainingtracker.ui.components.workoutlaps

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.domain.laps.LapSplitAndMoveCalculator
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.components.MetricItem
import com.atrainingtracker.trainingtracker.ui.components.MetricLayout
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter

private const val MIN_VALID_PACE_SPEED_MPS = 0.001
private const val PREVIEW_CARD_SURFACE_ALPHA = 0.5f
private const val CONFIRM_BUTTON_MAX_LINES = 2

/**
 * Direction indicator for merging an interior lap (Option A per REQ-UI-454.1).
 */
enum class MergeDirection {
    PREVIOUS,
    NEXT
}

/**
 * Confirmation dialog for deleting a lap boundary and merging adjacent laps (REQ-UI-454.1 / REQ-UI-454.2).
 *
 * Implements Option A boundary direction selection:
 * - First lap (k == 1): merges Lap 1 with Lap 2.
 * - Last lap (k == N): merges Lap N-1 with Lap N.
 * - Interior laps (1 < k < N): Material 3 SingleChoiceSegmentedButtonRow allows toggling
 *   between merging with the previous lap (k-1 + k) and the next lap (k + k+1).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeleteLapConfirmationDialog(
    currentLap: LapData,
    allLaps: List<LapData>,
    isRunningSport: Boolean,
    onConfirm: (boundaryLapNr: Long) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val currentLapNr = currentLap.lapNr
    val isFirstLap = (currentLapNr == 1L)
    val isLastLap = (currentLapNr == allLaps.size.toLong())
    var mergeDirection by remember(currentLapNr) {
        mutableStateOf(if (isFirstLap) MergeDirection.NEXT else MergeDirection.PREVIOUS)
    }
    val removedBoundaryLapNr = resolveRemovedBoundaryLapNr(
        currentLapNr = currentLapNr,
        totalLaps = allLaps.size,
        mergeDirection = mergeDirection
    )
    val previewLap = remember(allLaps, removedBoundaryLapNr) {
        resolveMergedLapPreview(allLaps, removedBoundaryLapNr)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        title = {
            Text(
                text = stringResource(R.string.delete_lap_dialog_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            DeleteLapDialogBody(
                removedBoundaryLapNr, currentLapNr, !isFirstLap && !isLastLap,
                mergeDirection, { mergeDirection = it }, previewLap, isRunningSport
            )
        },
        confirmButton = {
            AppDialogActions.DestructiveConfirmButton(
                onClick = { confirmDeleteAndDismiss(removedBoundaryLapNr, onConfirm, onDismiss) },
                text = stringResource(R.string.delete_lap_confirm),
                maxLines = CONFIRM_BUTTON_MAX_LINES
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.cancel),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

private fun confirmDeleteAndDismiss(
    removedBoundaryLapNr: Long,
    onConfirm: (boundaryLapNr: Long) -> Unit,
    onDismiss: () -> Unit
) {
    onConfirm(removedBoundaryLapNr)
    onDismiss()
}

private fun resolveRemovedBoundaryLapNr(
    currentLapNr: Long,
    totalLaps: Int,
    mergeDirection: MergeDirection
): Long = when {
    currentLapNr == 1L -> 1L
    currentLapNr == totalLaps.toLong() -> (totalLaps - 1).toLong().coerceAtLeast(1L)
    mergeDirection == MergeDirection.PREVIOUS -> currentLapNr - 1L
    else -> currentLapNr
}

private fun resolveMergedLapPreview(allLaps: List<LapData>, removedBoundaryLapNr: Long): LapData? {
    val lapA = allLaps.find { it.lapNr == removedBoundaryLapNr }
    val lapB = allLaps.find { it.lapNr == removedBoundaryLapNr + 1L }
    return if (lapA != null && lapB != null) {
        LapSplitAndMoveCalculator.calculateMergePreview(lapA, lapB)
    } else {
        null
    }
}

@Composable
private fun DeleteLapDialogBody(
    removedBoundaryLapNr: Long,
    currentLapNr: Long,
    isInteriorLap: Boolean,
    mergeDirection: MergeDirection,
    onMergeDirectionChange: (MergeDirection) -> Unit,
    previewLap: LapData?,
    isRunningSport: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(
                R.string.delete_lap_warning_description,
                removedBoundaryLapNr,
                removedBoundaryLapNr + 1L
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (isInteriorLap) {
            MergeDirectionSelector(
                currentLapNr = currentLapNr,
                mergeDirection = mergeDirection,
                onMergeDirectionChange = onMergeDirectionChange
            )
        }

        if (previewLap != null) {
            MergedLapPreviewCard(
                previewLap = previewLap,
                isRunningSport = isRunningSport
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MergeDirectionSelector(
    currentLapNr: Long,
    mergeDirection: MergeDirection,
    onMergeDirectionChange: (MergeDirection) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.delete_lap_direction_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = mergeDirection == MergeDirection.PREVIOUS,
                onClick = { onMergeDirectionChange(MergeDirection.PREVIOUS) },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                icon = {}
            ) {
                Text(
                    text = stringResource(
                        R.string.delete_lap_merge_with_previous,
                        currentLapNr - 1L,
                        currentLapNr
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
            SegmentedButton(
                selected = mergeDirection == MergeDirection.NEXT,
                onClick = { onMergeDirectionChange(MergeDirection.NEXT) },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                icon = {}
            ) {
                Text(
                    text = stringResource(
                        R.string.delete_lap_merge_with_next,
                        currentLapNr,
                        currentLapNr + 1L
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun MergedLapPreviewCard(
    previewLap: LapData,
    isRunningSport: Boolean
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = PREVIEW_CARD_SURFACE_ALPHA)
        ),
        shape = RoundedCornerShape(8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.delete_lap_preview_title),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            if (!previewLap.name.isNullOrBlank()) {
                Text(
                    text = previewLap.name,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium
                )
            }
            MergedLapPreviewMetricsRow(previewLap = previewLap, isRunningSport = isRunningSport)
        }
    }
}

@Composable
private fun MergedLapPreviewMetricsRow(
    previewLap: LapData,
    isRunningSport: Boolean
) {
    val formatters = LocalMetricFormatter.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceAround
    ) {
        MetricItem(
            iconRes = R.drawable.ic_time_active,
            label = stringResource(R.string.time_active),
            value = formatters.time.format(previewLap.timeTotalS.toLong()),
            layout = MetricLayout.VERTICAL,
            iconSize = 18.dp,
            modifier = Modifier.weight(1f)
        )
        MetricItem(
            iconRes = R.drawable.ic_distance,
            label = stringResource(R.string.distance),
            value = formatters.distance.format_with_units(previewLap.distanceTotalM),
            layout = MetricLayout.VERTICAL,
            iconSize = 18.dp,
            modifier = Modifier.weight(1f)
        )
        MetricItem(
            iconRes = R.drawable.ic_speed,
            label = stringResource(if (isRunningSport) R.string.pace else R.string.speed),
            value = formatMergedLapSpeedOrPace(previewLap.speedAverageMps, isRunningSport),
            layout = MetricLayout.VERTICAL,
            iconSize = 18.dp,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun formatMergedLapSpeedOrPace(speedMps: Double, isRunningSport: Boolean): String {
    val formatters = LocalMetricFormatter.current
    return if (isRunningSport) {
        if (speedMps.isFinite() && speedMps > MIN_VALID_PACE_SPEED_MPS) {
            formatters.pace.format_with_units(1.0 / speedMps)
        } else {
            "--"
        }
    } else {
        formatters.speed.format_with_units(speedMps)
    }
}

private val PreviewDeleteLapSamples = listOf(
    LapData(
        id = 1L,
        workoutId = 10L,
        lapNr = 1L,
        timeTotalS = 300,
        distanceTotalM = 1000.0,
        speedAverageMps = 3.33,
        name = "Warmup"
    ),
    LapData(
        id = 2L,
        workoutId = 10L,
        lapNr = 2L,
        timeTotalS = 240,
        distanceTotalM = 1000.0,
        speedAverageMps = 4.16,
        name = "Threshold"
    ),
    LapData(
        id = 3L,
        workoutId = 10L,
        lapNr = 3L,
        timeTotalS = 320,
        distanceTotalM = 1000.0,
        speedAverageMps = 3.12,
        name = "Cooldown"
    )
)

@Preview(showBackground = true, name = "Delete Interior Lap - Light")
@Composable
private fun PreviewDeleteLapDialogLight() {
    ATrainingTrackerTheme(setWindowColors = false) {
        DeleteLapConfirmationDialog(
            currentLap = PreviewDeleteLapSamples[1],
            allLaps = PreviewDeleteLapSamples,
            isRunningSport = true,
            onConfirm = {},
            onDismiss = {}
        )
    }
}

@Preview(showBackground = true, name = "Delete Interior Lap - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewDeleteLapDialogDark() {
    ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
        DeleteLapConfirmationDialog(
            currentLap = PreviewDeleteLapSamples[1],
            allLaps = PreviewDeleteLapSamples,
            isRunningSport = false,
            onConfirm = {},
            onDismiss = {}
        )
    }
}

