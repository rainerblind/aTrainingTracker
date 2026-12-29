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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.domain.laps.LapBoundaryMoveValidationResult
import com.atrainingtracker.trainingtracker.domain.laps.LapSplitAndMoveCalculator
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.crop.CropSamplePoint
import com.atrainingtracker.trainingtracker.ui.aftermath.crop.CropWorkoutPreviewMath
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.map.MapTrack
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.PathPreviewMap
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource
import com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter
import com.atrainingtracker.trainingtracker.util.runCatchingCancellable
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private const val MOVE_SUBMIT_LOCK_TIMEOUT_MS = 3_000L
private const val MOVE_LAP_MAP_HEIGHT_DP = 200
private const val PREVIEW_WORKOUT_ID = 1L

/**
 * Interactive bottom sheet allowing athletes to move an existing lap boundary between adjacent
 * laps on the GPS track (REQ-UI-450 / ATT-908).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoveLapBoundaryOnMapSheet(
    workoutId: Long,
    boundaryLapNr: Long = 1L,
    bSportType: BSportType = BSportType.UNKNOWN,
    sportTypeId: Long? = null,
    onDismiss: () -> Unit,
    onBoundaryMoved: (boundaryLapNr: Long, newBoundarySampleIndex: Int) -> Unit,
    repository: WorkoutRepository? = null,
    providedSamples: List<CropSamplePoint>? = null,
    existingLaps: List<LapData> = emptyList(),
    modifier: Modifier = Modifier
) {
    val (samples, isLoading) = rememberLapSheetSamples(workoutId, repository, providedSamples)
    var isMoving by remember { mutableStateOf(false) }
    LaunchedEffect(isMoving) {
        if (isMoving) {
            delay(MOVE_SUBMIT_LOCK_TIMEOUT_MS)
            isMoving = false
        }
    }
    val selection = rememberMoveBoundarySelectionState(
        boundaryLapNr = boundaryLapNr,
        samples = samples,
        existingLaps = existingLaps
    )

    AppModalBottomSheet(
        title = stringResource(R.string.move_lap_boundary_title),
        iconPainter = safePainterResource(R.drawable.ic_lap_move_boundary),
        scrollable = true,
        onDismissRequest = { if (!isMoving) onDismiss() },
        actions = {
            MoveLapBoundaryActions(
                isMoving = isMoving,
                confirmEnabled = selection.validationResult.isValid && !isMoving && !isLoading,
                onDismiss = onDismiss,
                onConfirm = {
                    if (selection.validationResult.isValid && !isMoving) {
                        isMoving = true
                        runCatchingCancellable {
                            onBoundaryMoved(
                                selection.currentBoundaryLapNr,
                                selection.validationResult.clampedSampleIndex
                            )
                        }.onFailure { isMoving = false }
                    }
                }
            )
        }
    ) {
        MoveLapBoundarySheetGate(
            isLoading = isLoading,
            workoutId = workoutId,
            bSportType = bSportType,
            sportTypeId = sportTypeId,
            samples = samples,
            existingLaps = existingLaps,
            currentBoundaryLapNr = selection.currentBoundaryLapNr,
            onBoundaryLapNrChange = selection.onBoundaryLapNrChange,
            bounds = selection.bounds,
            selectedIndex = selection.selectedIndex,
            onSelectedIndexChange = selection.onSelectedIndexChange,
            validationResult = selection.validationResult,
            modifier = modifier
        )
    }
}

private data class MoveBoundarySelectionState(
    val currentBoundaryLapNr: Long,
    val onBoundaryLapNrChange: (Long) -> Unit,
    val bounds: BoundaryIndexBounds,
    val selectedIndex: Int,
    val onSelectedIndexChange: (Int) -> Unit,
    val validationResult: LapBoundaryMoveValidationResult
)

@Composable
private fun rememberMoveBoundarySelectionState(
    boundaryLapNr: Long,
    samples: List<CropSamplePoint>,
    existingLaps: List<LapData>
): MoveBoundarySelectionState {
    val maxBoundaryLap = if (existingLaps.isNotEmpty()) {
        (existingLaps.size - 1).coerceAtLeast(1).toLong()
    } else {
        1L
    }
    var currentBoundaryLapNr by rememberSaveable(boundaryLapNr, existingLaps.size) {
        mutableLongStateOf(boundaryLapNr.coerceIn(1L, maxBoundaryLap))
    }
    val bounds = remember(samples, currentBoundaryLapNr) {
        computeBoundaryIndexBounds(samples, currentBoundaryLapNr)
    }
    var selectedIndex by rememberSaveable(currentBoundaryLapNr, samples.size) {
        mutableIntStateOf(bounds.defaultJunctionIndex)
    }
    LaunchedEffect(currentBoundaryLapNr, bounds.minIndex, bounds.maxIndex) {
        if (selectedIndex !in bounds.minIndex..bounds.maxIndex) {
            selectedIndex = bounds.defaultJunctionIndex
        }
    }
    val validationResult = remember(samples, currentBoundaryLapNr, selectedIndex, existingLaps) {
        LapSplitAndMoveCalculator.validateBoundaryMove(
            samples = samples,
            boundaryLapNr = currentBoundaryLapNr,
            newBoundaryIndex = selectedIndex,
            existingLaps = existingLaps
        )
    }
    return MoveBoundarySelectionState(
        currentBoundaryLapNr = currentBoundaryLapNr,
        onBoundaryLapNrChange = { currentBoundaryLapNr = it },
        bounds = bounds,
        selectedIndex = selectedIndex,
        onSelectedIndexChange = { selectedIndex = it },
        validationResult = validationResult
    )
}

@Composable
internal fun rememberLapSheetSamples(
    workoutId: Long,
    repository: WorkoutRepository?,
    providedSamples: List<CropSamplePoint>?
): Pair<List<CropSamplePoint>, Boolean> {
    var samples by remember { mutableStateOf<List<CropSamplePoint>>(providedSamples ?: emptyList()) }
    var isLoading by remember { mutableStateOf(providedSamples == null && repository != null) }
    LaunchedEffect(workoutId, repository, providedSamples) {
        if (providedSamples != null) {
            samples = providedSamples
            isLoading = false
        } else if (repository != null) {
            isLoading = true
            try {
                samples = runCatchingCancellable { repository.getCropSamplePoints(workoutId) }
                    .getOrDefault(emptyList())
            } finally {
                isLoading = false
            }
        } else {
            isLoading = false
        }
    }
    return samples to isLoading
}

@Suppress("LongParameterList")
@Composable
private fun MoveLapBoundarySheetGate(
    isLoading: Boolean,
    workoutId: Long,
    bSportType: BSportType,
    sportTypeId: Long?,
    samples: List<CropSamplePoint>,
    existingLaps: List<LapData>,
    currentBoundaryLapNr: Long,
    onBoundaryLapNrChange: (Long) -> Unit,
    bounds: BoundaryIndexBounds,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
    validationResult: LapBoundaryMoveValidationResult,
    modifier: Modifier = Modifier
) {
    when {
        isLoading -> Box(
            modifier = modifier
                .fillMaxWidth()
                .height(MOVE_LAP_MAP_HEIGHT_DP.dp),
            contentAlignment = Alignment.Center
        ) { CircularProgressIndicator() }
        samples.size < 2 || existingLaps.size < 2 -> Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.period_no_gps_data),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        else -> MoveLapBoundaryBody(
            workoutId = workoutId,
            bSportType = bSportType,
            sportTypeId = sportTypeId,
            samples = samples,
            existingLaps = existingLaps,
            currentBoundaryLapNr = currentBoundaryLapNr,
            onBoundaryLapNrChange = onBoundaryLapNrChange,
            bounds = bounds,
            selectedIndex = selectedIndex,
            onSelectedIndexChange = onSelectedIndexChange,
            validationResult = validationResult,
            modifier = modifier
        )
    }
}

internal data class BoundaryIndexBounds(
    val minIndex: Int,
    val maxIndex: Int,
    val defaultJunctionIndex: Int
)

internal fun computeBoundaryIndexBounds(
    samples: List<CropSamplePoint>,
    boundaryLapNr: Long
): BoundaryIndexBounds {
    if (samples.isEmpty()) return BoundaryIndexBounds(0, 0, 0)
    val lastIdx = samples.lastIndex
    val lapKIndices = samples.indices.filter { samples[it].lapNr == boundaryLapNr }
    val lapKPlus1Indices = samples.indices.filter { samples[it].lapNr == boundaryLapNr + 1L }
    val hasAdjacentLaps = lapKIndices.isNotEmpty() && lapKPlus1Indices.isNotEmpty()
    val startK = if (hasAdjacentLaps) lapKIndices.first() else 0
    val endKPlus1 = if (hasAdjacentLaps) lapKPlus1Indices.last() else lastIdx
    val rawMin = startK + 1
    val rawMax = endKPlus1 - 1
    return if (rawMin > rawMax) {
        val anchor = (if (hasAdjacentLaps) lapKPlus1Indices.first() else startK).coerceIn(0, lastIdx)
        BoundaryIndexBounds(anchor, anchor, anchor)
    } else {
        val minBoundaryIndex = rawMin.coerceIn(0, lastIdx)
        val maxBoundaryIndex = rawMax.coerceIn(minBoundaryIndex, lastIdx)
        val defaultJunctionIndex = if (hasAdjacentLaps) {
            lapKPlus1Indices.first().coerceIn(minBoundaryIndex, maxBoundaryIndex)
        } else {
            minBoundaryIndex
        }
        BoundaryIndexBounds(minBoundaryIndex, maxBoundaryIndex, defaultJunctionIndex)
    }
}

@Composable
private fun MoveLapBoundaryActions(
    isMoving: Boolean,
    confirmEnabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(onClick = onDismiss, enabled = !isMoving) {
            Text(stringResource(R.string.cancel))
        }
        Spacer(modifier = Modifier.width(8.dp))
        Button(onClick = onConfirm, enabled = confirmEnabled) {
            Icon(
                painter = safePainterResource(R.drawable.ic_lap_move_boundary),
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(stringResource(R.string.move_lap_boundary_confirm))
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun MoveLapBoundaryBody(
    workoutId: Long,
    bSportType: BSportType,
    sportTypeId: Long?,
    samples: List<CropSamplePoint>,
    existingLaps: List<LapData>,
    currentBoundaryLapNr: Long,
    onBoundaryLapNrChange: (Long) -> Unit,
    bounds: BoundaryIndexBounds,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
    validationResult: LapBoundaryMoveValidationResult,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (existingLaps.size > 2) {
            MoveLapBoundarySelectorRow(
                lapCount = existingLaps.size,
                currentBoundaryLapNr = currentBoundaryLapNr,
                onBoundaryLapNrChange = onBoundaryLapNrChange
            )
        }
        MoveLapBoundaryMapPreview(
            workoutId = workoutId,
            bSportType = bSportType,
            sportTypeId = sportTypeId,
            samples = samples,
            selectedIndex = selectedIndex
        )
        MoveLapBoundarySliderSection(
            samples = samples,
            bounds = bounds,
            selectedIndex = selectedIndex,
            onSelectedIndexChange = onSelectedIndexChange
        )
        MoveLapBoundaryValidationAndPreviews(
            validationResult = validationResult,
            currentBoundaryLapNr = currentBoundaryLapNr,
            bSportType = bSportType
        )
    }
}

@Composable
private fun MoveLapBoundaryValidationAndPreviews(
    validationResult: LapBoundaryMoveValidationResult,
    currentBoundaryLapNr: Long,
    bSportType: BSportType
) {
    val errorMessage = validationResult.errorMessage
    if (!validationResult.isValid && errorMessage != null) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.errorContainer
        ) {
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(12.dp)
            )
        }
    }
    val lapK = validationResult.previewLapK
    val lapKPlus1 = validationResult.previewLapKPlus1
    if (lapK != null && lapKPlus1 != null) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            LapPreviewCard(
                title = stringResource(R.string.move_lap_boundary_lap_k_preview, currentBoundaryLapNr),
                lap = lapK,
                bSportType = bSportType,
                modifier = Modifier.weight(1f)
            )
            LapPreviewCard(
                title = stringResource(
                    R.string.move_lap_boundary_lap_k_plus_1_preview,
                    currentBoundaryLapNr + 1L
                ),
                lap = lapKPlus1,
                bSportType = bSportType,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun MoveLapBoundarySelectorRow(
    lapCount: Int,
    currentBoundaryLapNr: Long,
    onBoundaryLapNrChange: (Long) -> Unit
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        items((1 until lapCount).toList()) { bLapNr ->
            FilterChip(
                selected = bLapNr.toLong() == currentBoundaryLapNr,
                onClick = { onBoundaryLapNrChange(bLapNr.toLong()) },
                label = {
                    Text(stringResource(R.string.move_lap_boundary_select_boundary, bLapNr, bLapNr + 1))
                }
            )
        }
    }
}

@Composable
private fun MoveLapBoundaryMapPreview(
    workoutId: Long,
    bSportType: BSportType,
    sportTypeId: Long?,
    samples: List<CropSamplePoint>,
    selectedIndex: Int
) {
    val preExtractedPathPoints: List<PathPoint> = remember(samples) {
        samples.mapNotNull { pt ->
            pt.latLng?.let { ll ->
                PathPoint(
                    distance = pt.distanceTotalM,
                    latLng = ll,
                    altitude = pt.altitude ?: 0.0,
                    timeSec = pt.timeTotalS
                )
            }
        }
    }
    if (preExtractedPathPoints.isNotEmpty()) {
        val downsampledPath = remember(preExtractedPathPoints) {
            CropWorkoutPreviewMath.downsamplePathPoints(preExtractedPathPoints)
        }
        val mapTrack = remember(downsampledPath) {
            MapTrack(
                id = workoutId,
                type = TrackType.BEST,
                bSportType = bSportType,
                path = downsampledPath
            )
        }
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(MOVE_LAP_MAP_HEIGHT_DP.dp),
            shape = RoundedCornerShape(12.dp),
            tonalElevation = 2.dp
        ) {
            PathPreviewMap(
                path = mapTrack,
                modifier = Modifier.fillMaxSize(),
                start = downsampledPath.firstOrNull()?.latLng,
                end = downsampledPath.lastOrNull()?.latLng,
                apex = samples.getOrNull(selectedIndex)?.latLng,
                apexIconRes = R.drawable.ic_lap_move_boundary,
                sportTypeId = sportTypeId,
                bSportType = bSportType
            )
        }
    }
}

@Composable
private fun MoveLapBoundarySliderSection(
    samples: List<CropSamplePoint>,
    bounds: BoundaryIndexBounds,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit
) {
    val distanceFormatter = LocalMetricFormatter.current.distance
    Column(modifier = Modifier.fillMaxWidth()) {
        val currentDist = samples.getOrNull(selectedIndex)?.distanceTotalM ?: 0.0
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.move_lap_boundary_slider_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = distanceFormatter.format_with_units(currentDist),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        if (bounds.minIndex < bounds.maxIndex) {
            Slider(
                value = selectedIndex.toFloat(),
                onValueChange = {
                    onSelectedIndexChange(it.roundToInt().coerceIn(bounds.minIndex, bounds.maxIndex))
                },
                valueRange = bounds.minIndex.toFloat()..bounds.maxIndex.toFloat(),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Preview(name = "Move Lap Boundary Empty - Light", showBackground = true)
@Preview(
    name = "Move Lap Boundary Empty - Dark",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun MoveLapBoundaryOnMapSheetEmptyPreview() {
    ATrainingTrackerTheme(setWindowColors = false) {
        MoveLapBoundaryOnMapSheet(
            workoutId = PREVIEW_WORKOUT_ID,
            bSportType = BSportType.BIKE,
            providedSamples = emptyList(),
            onDismiss = {},
            onBoundaryMoved = { _, _ -> }
        )
    }
}
