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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.aftermath.splits.LapSplitCalculator
import com.atrainingtracker.trainingtracker.ui.aftermath.splits.LapSplitChartData
import com.atrainingtracker.trainingtracker.ui.aftermath.splits.LapSplitVisualizer
import com.atrainingtracker.trainingtracker.ui.components.core.AppTableHeader
import com.atrainingtracker.trainingtracker.ui.components.core.AppTableHeaderCell
import com.atrainingtracker.trainingtracker.ui.components.core.BadgeBox
import com.atrainingtracker.trainingtracker.ui.components.core.BadgeSpacer
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource
import com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter

private const val COLLAPSED_LAPS_THRESHOLD = 3
private const val PREVIEW_LAP_THREE_NR = 3L

/**
 * Pure UI state-driven composable rendering the workout laps section (REQ-UI-506.1).
 *
 * Decouples rendering from metric calculations and formatting during composition.
 */
@Suppress("LongParameterList")
@Composable
fun WorkoutLaps(
    lapRows: List<LapRowUiState>,
    isRunningSport: Boolean,
    lapDisplayMode: LapDisplayMode = LapDisplayMode.VISUALIZER_ONLY,
    modifier: Modifier = Modifier,
    splitChartData: LapSplitChartData? = null,
    onVisualizerLapClick: ((Long) -> Unit)? = null,
    onSplitLapClick: (() -> Unit)? = null,
    onMoveBoundaryClick: ((boundaryLapNr: Long) -> Unit)? = null,
    onHeaderClick: (() -> Unit)? = null,
    headerModifier: Modifier = Modifier
) {
    if (lapRows.isEmpty()) return

    var isExpanded by rememberSaveable { mutableStateOf(false) }
    val displayedRows = WorkoutLapsHelper.getDisplayedRows(lapRows, isExpanded)

    val visualizerLapClick: ((Long) -> Unit)? = onVisualizerLapClick ?: run {
        if (lapRows.any { it.onClick != null }) {
            { lapNr: Long ->
                val onClick = lapRows.find { it.lapNr == lapNr }?.onClick
                if (onClick != null) onClick()
            }
        } else {
            null
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        WorkoutLapsHeaderRow(
            lapCount = lapRows.size,
            onMoveBoundaryClick = onMoveBoundaryClick,
            onSplitLapClick = onSplitLapClick,
            onHeaderClick = onHeaderClick,
            headerModifier = headerModifier
        )

        if (splitChartData != null && WorkoutLapsHelper.shouldShowVisualizer(lapDisplayMode)) {
            LapSplitVisualizer(
                splitData = splitChartData,
                onLapClick = visualizerLapClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
        }

        if (WorkoutLapsHelper.shouldShowTable(lapDisplayMode)) {
            WorkoutLapsTableSection(
                isRunningSport = isRunningSport,
                displayedRows = displayedRows,
                totalLapCount = lapRows.size,
                isExpanded = isExpanded,
                onToggleExpanded = { isExpanded = !isExpanded }
            )
        }
    }
}

@Composable
private fun WorkoutLapsHeaderRow(
    lapCount: Int,
    onMoveBoundaryClick: ((boundaryLapNr: Long) -> Unit)?,
    onSplitLapClick: (() -> Unit)?,
    onHeaderClick: (() -> Unit)?,
    headerModifier: Modifier
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(headerModifier)
            .then(if (onHeaderClick != null) Modifier.clickable(onClick = onHeaderClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = stringResource(R.string.laps_header, lapCount),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onMoveBoundaryClick != null && lapCount >= 2) {
                IconButton(
                    onClick = { onMoveBoundaryClick(1L) },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        painter = safePainterResource(R.drawable.ic_lap_move_boundary),
                        contentDescription = stringResource(R.string.move_lap_boundary_action),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            if (onSplitLapClick != null) {
                IconButton(
                    onClick = onSplitLapClick,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        painter = safePainterResource(R.drawable.ic_lap_split_scissors),
                        contentDescription = stringResource(R.string.split_lap_action),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkoutLapsTableSection(
    isRunningSport: Boolean,
    displayedRows: List<LapRowUiState>,
    totalLapCount: Int,
    isExpanded: Boolean,
    onToggleExpanded: () -> Unit
) {
    Spacer(modifier = Modifier.height(4.dp))

    LapTableHeader(
        isRunningSport = isRunningSport,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
    ) {
        displayedRows.forEachIndexed { index, row ->
            LapRow(
                uiState = row,
                modifier = Modifier.padding(vertical = 4.dp)
            )
            if (index < displayedRows.size - 1) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(vertical = 2.dp)
                )
            }
        }
    }

    if (totalLapCount > COLLAPSED_LAPS_THRESHOLD) {
        Spacer(modifier = Modifier.height(4.dp))
        TextButton(
            onClick = onToggleExpanded,
            modifier = Modifier.padding(horizontal = 12.dp)
        ) {
            Text(
                text = if (!isExpanded) {
                    stringResource(R.string.show_all_laps, totalLapCount)
                } else {
                    stringResource(R.string.show_fewer_laps)
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

/**
 * Backward-compatible domain model overload of [WorkoutLaps] (REQ-UI-506.4).
 */
@Suppress("LongParameterList")
@Composable
fun WorkoutLaps(
    laps: List<LapData>,
    bSportType: BSportType = BSportType.UNKNOWN,
    lapDisplayMode: LapDisplayMode = LapDisplayMode.VISUALIZER_ONLY,
    modifier: Modifier = Modifier,
    onLapClick: ((LapData) -> Unit)? = null,
    onSplitLapClick: (() -> Unit)? = null,
    onMoveBoundaryClick: ((boundaryLapNr: Long) -> Unit)? = null,
    onHeaderClick: (() -> Unit)? = null,
    headerModifier: Modifier = Modifier
) {
    if (laps.isEmpty()) return

    val formatters = LocalMetricFormatter.current
    val fastestDesc = stringResource(R.string.fastest_lap)
    val slowestDesc = stringResource(R.string.slowest_lap)

    val lapRows = remember(laps, bSportType, formatters, fastestDesc, slowestDesc, onLapClick) {
        WorkoutLapsHelper.buildLapRowUiStates(
            laps = laps,
            bSportType = bSportType,
            formatters = formatters,
            fastestBadgeDescription = fastestDesc,
            slowestBadgeDescription = slowestDesc,
            onLapClick = onLapClick
        )
    }

    val splitChartData = remember(laps, bSportType, formatters, lapDisplayMode) {
        if (WorkoutLapsHelper.shouldShowVisualizer(lapDisplayMode)) {
            LapSplitCalculator.calculateSplitData(
                laps = laps,
                bSportType = bSportType,
                paceFormatter = { formatters.pace.format_with_units(it) },
                speedFormatter = { formatters.speed.format_with_units(it) }
            )
        } else {
            null
        }
    }

    WorkoutLaps(
        lapRows = lapRows,
        isRunningSport = (bSportType == BSportType.RUN),
        lapDisplayMode = lapDisplayMode,
        modifier = modifier,
        splitChartData = splitChartData,
        onVisualizerLapClick = onLapClick?.let { callback ->
            { lapNr -> laps.find { it.lapNr == lapNr }?.let { callback(it) } }
        },
        onSplitLapClick = onSplitLapClick,
        onMoveBoundaryClick = onMoveBoundaryClick,
        onHeaderClick = onHeaderClick,
        headerModifier = headerModifier
    )
}

@Composable
private fun LapTableHeader(
    isRunningSport: Boolean,
    modifier: Modifier = Modifier
) {
    val speedPaceUnit = stringResource(
        MyHelper.getUnitsId(if (isRunningSport) SensorType.PACE_spm else SensorType.SPEED_mps)
    )

    AppTableHeader(modifier = modifier) {
        AppTableHeaderCell(
            text = stringResource(R.string.lap_table_header_lap),
            modifier = Modifier.weight(WorkoutLapsHelper.WEIGHT_LAP_NAME)
        )
        AppTableHeaderCell(
            text = stringResource(R.string.lap_table_header_time),
            textAlign = TextAlign.End,
            modifier = Modifier.weight(WorkoutLapsHelper.WEIGHT_TIME)
        )
        AppTableHeaderCell(
            text = stringResource(R.string.lap_table_header_distance),
            textAlign = TextAlign.End,
            modifier = Modifier.weight(WorkoutLapsHelper.WEIGHT_DISTANCE)
        )
        AppTableHeaderCell(
            text = speedPaceUnit,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(WorkoutLapsHelper.WEIGHT_PACE_SPEED)
        )
        BadgeSpacer()
    }
}

@Composable
fun LapRow(
    uiState: LapRowUiState,
    modifier: Modifier = Modifier
) {
    LapRow(
        displayName = uiState.displayName,
        description = uiState.description,
        timeFormatted = uiState.timeFormatted,
        distanceFormatted = uiState.distanceFormatted,
        speedPaceFormatted = uiState.speedPaceFormatted,
        badgeEmoji = uiState.badgeEmoji,
        badgeDescription = uiState.badgeDescription,
        onClick = uiState.onClick,
        modifier = modifier
    )
}

@Suppress("LongParameterList")
@Composable
fun LapRow(
    displayName: String,
    description: String?,
    timeFormatted: String,
    distanceFormatted: String,
    speedPaceFormatted: String,
    badgeEmoji: String?,
    badgeDescription: String?,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(WorkoutLapsHelper.WEIGHT_LAP_NAME)) {
            Text(
                text = displayName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!description.isNullOrBlank()) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        LapNumericColumnText(
            text = timeFormatted,
            modifier = Modifier.weight(WorkoutLapsHelper.WEIGHT_TIME)
        )
        LapNumericColumnText(
            text = distanceFormatted,
            modifier = Modifier.weight(WorkoutLapsHelper.WEIGHT_DISTANCE)
        )
        LapNumericColumnText(
            text = speedPaceFormatted,
            modifier = Modifier.weight(WorkoutLapsHelper.WEIGHT_PACE_SPEED)
        )

        BadgeBox(
            modifier = Modifier.padding(start = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            if (badgeEmoji != null) {
                Text(
                    text = badgeEmoji,
                    fontSize = 14.sp,
                    modifier = Modifier.semantics {
                        if (badgeDescription != null) {
                            this.contentDescription = badgeDescription
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun LapNumericColumnText(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.End,
        maxLines = 1,
        softWrap = false,
        modifier = modifier
    )
}

@Preview(showBackground = true, name = "Workout Laps - Light")
@Preview(
    showBackground = true,
    name = "Workout Laps - Dark",
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun WorkoutLapsPreview() {
    val sampleRows = listOf(
        LapRowUiState(
            lapNr = 1L,
            displayName = "Lap 1",
            timeFormatted = "04:45",
            distanceFormatted = "1.00 km",
            speedPaceFormatted = "4:45",
            badgeEmoji = "\uD83D\uDC07",
            badgeDescription = "Fastest lap"
        ),
        LapRowUiState(
            lapNr = 2L,
            displayName = "Lap 2",
            timeFormatted = "05:12",
            distanceFormatted = "1.00 km",
            speedPaceFormatted = "5:12"
        ),
        LapRowUiState(
            lapNr = PREVIEW_LAP_THREE_NR,
            displayName = "Lap 3",
            timeFormatted = "05:30",
            distanceFormatted = "1.00 km",
            speedPaceFormatted = "5:30",
            badgeEmoji = "\uD83E\uDD94",
            badgeDescription = "Slowest lap"
        )
    )
    ATrainingTrackerTheme(setWindowColors = false) {
        WorkoutLaps(
            lapRows = sampleRows,
            isRunningSport = true,
            lapDisplayMode = LapDisplayMode.TABLE_ONLY
        )
    }
}
