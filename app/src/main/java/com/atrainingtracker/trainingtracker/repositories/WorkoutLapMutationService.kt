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

package com.atrainingtracker.trainingtracker.repositories

import android.content.Context
import android.util.Log
import com.atrainingtracker.trainingtracker.database.ErtsRunningDynamicsRecomputer
import com.atrainingtracker.trainingtracker.database.LapRunningDynamics
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.domain.laps.LapSplitAndMoveCalculator
import com.atrainingtracker.trainingtracker.exporter.ExportManager
import com.atrainingtracker.trainingtracker.tracker.model.LiveLapSnapshot
import com.atrainingtracker.trainingtracker.tracker.model.LiveWorkoutCardStateStore
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.crop.CropSamplePoint
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * Cohesive domain collaborator owning lap persistence, running-dynamics lap syncing, multisport
 * transition lap windows, and transactional lap split/move/delete mutations (`REQ-DAT-057.2`, `.3`).
 */
internal class WorkoutLapMutationService(
    private val application: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val summariesManagerProvider: () -> WorkoutSummariesDatabaseManager,
    private val samplesManagerProvider: () -> WorkoutSamplesDatabaseManager,
    private val lapsDatabaseManagerProvider: () -> LapsDatabaseManager,
    private val exportManagerProvider: () -> ExportManager,
    private val allWorkoutsFlow: StateFlow<List<WorkoutData>>,
    private val getCropSamplePointsProvider: suspend (Long) -> List<CropSamplePoint>,
    private val updateWorkoutInMemory: (Long, (WorkoutData) -> WorkoutData) -> Unit,
    private val reloadWorkoutProvider: suspend (Long) -> Unit
) {

    private val summariesManager: WorkoutSummariesDatabaseManager get() = summariesManagerProvider()
    private val samplesManager: WorkoutSamplesDatabaseManager get() = samplesManagerProvider()
    private val lapsDatabaseManager: LapsDatabaseManager get() = lapsDatabaseManagerProvider()
    private val exportManager: ExportManager get() = exportManagerProvider()

    fun getLaps(workoutId: Long): List<LapData> {
        val laps: List<LapData>? = lapsDatabaseManager.getLaps(workoutId)
        return laps ?: emptyList()
    }

    fun getLap(workoutId: Long, lapNr: Long): LapData? = getLaps(workoutId).find { it.lapNr == lapNr }

    fun saveLap(workoutId: Long, lapNr: Long, lapTime: Int, lapDistance: Double, averageSpeed: Double) {
        lapsDatabaseManager.saveLap(workoutId, lapNr, lapTime, lapDistance, averageSpeed)
        LiveWorkoutCardStateStore.Default.onLapSaved(
            workoutId,
            LiveLapSnapshot(
                workoutId = workoutId,
                lapNr = lapNr,
                timeTotalS = lapTime,
                distanceTotalM = lapDistance,
                speedAverageMps = averageSpeed
            )
        )
    }

    @Suppress("LongParameterList")
    fun saveLap(
        workoutId: Long,
        lapNr: Long,
        startTime: String?,
        duration: Int,
        distance: Double,
        avgSpeed: Double,
        name: String?,
        description: String?
    ) {
        if (name != null || description != null) {
            lapsDatabaseManager.saveLap(workoutId, lapNr, startTime, duration, distance, avgSpeed, name, description)
        } else {
            lapsDatabaseManager.saveLap(workoutId, lapNr, startTime, duration, distance, avgSpeed)
        }
        LiveWorkoutCardStateStore.Default.onLapSaved(
            workoutId,
            LiveLapSnapshot(
                workoutId = workoutId,
                lapNr = lapNr,
                timeStart = startTime,
                timeTotalS = duration,
                distanceTotalM = distance,
                speedAverageMps = avgSpeed,
                name = name,
                description = description
            )
        )
    }

    fun saveLapWithRunningDynamics(workoutId: Long, lap: LapData) {
        lapsDatabaseManager.saveLap(
            workoutId,
            lap.lapNr,
            lap.timeStart,
            lap.timeTotalS,
            lap.distanceTotalM,
            lap.speedAverageMps,
            lap.name,
            lap.description,
            lap.toRunningDynamicsOrNull()
        )
    }

    @Suppress("LongParameterList")
    fun saveLapWithRunningDynamics(
        workoutId: Long,
        lapNr: Long,
        startTime: String?,
        duration: Int,
        distance: Double,
        avgSpeed: Double,
        name: String?,
        description: String?,
        runningDynamics: LapRunningDynamics?
    ) {
        lapsDatabaseManager.saveLap(
            workoutId,
            lapNr,
            startTime,
            duration,
            distance,
            avgSpeed,
            name,
            description,
            runningDynamics
        )
        LiveWorkoutCardStateStore.Default.onLapSaved(
            workoutId,
            LiveLapSnapshot(
                workoutId = workoutId,
                lapNr = lapNr,
                timeStart = startTime,
                timeTotalS = duration,
                distanceTotalM = distance,
                speedAverageMps = avgSpeed,
                name = name,
                description = description
            )
        )
    }

    fun syncLapRunningDynamicsFromSamples(workoutId: Long, baseFileName: String?) =
        ErtsRunningDynamicsRecomputer.refreshLapRunningDynamicsFromSamples(application, workoutId, baseFileName)

    fun applyMultisportTransitionLapWindows(
        baseFileName: String,
        windows: List<MultisportLapTransitionWindow>
    ) = MultisportLapSamplesRepositoryHelper.applyTransitionWindows(samplesManager, baseFileName, windows)

    suspend fun updateLapDetails(workoutId: Long, lapNr: Long, name: String?, description: String?) {
        withContext(ioDispatcher) {
            LapsDatabaseManager.getInstance(application).updateLapDetails(workoutId, lapNr, name, description)
        }
        updateWorkoutInMemory(workoutId) { current ->
            val updatedLaps = current.laps.map { lap ->
                if (lap.lapNr == lapNr) lap.copy(name = name, description = description) else lap
            }
            current.copy(laps = updatedLaps)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    suspend fun splitLapAtSample(workoutId: Long, splitSampleIndex: Int): Result<List<LapData>> =
        withContext(ioDispatcher) {
            try {
                val baseFileName = resolveExistingSamplesBaseName(workoutId)
                    .getOrElse { return@withContext Result.failure(it) }
                val samples = getCropSamplePointsProvider(workoutId)
                val splitError = validateSplitInputs(workoutId, samples, splitSampleIndex)
                if (splitError != null) return@withContext Result.failure(splitError)

                val existingLaps = lapsDatabaseManager.getLaps(workoutId)
                val validation = LapSplitAndMoveCalculator.validateSplit(
                    samples = samples,
                    splitSampleIndex = splitSampleIndex,
                    existingLaps = existingLaps,
                    workoutId = workoutId
                )
                if (!validation.isValid) {
                    return@withContext Result.failure(
                        IllegalArgumentException(validation.errorMessage ?: "Invalid split point")
                    )
                }

                val splitPoint = samples[splitSampleIndex]
                samplesManager.incrementLapNumbersFromSample(baseFileName, splitPoint.rowId)
                val updatedSamples = samples.map { pt ->
                    if (pt.index >= splitSampleIndex) pt.copy(lapNr = pt.lapNr + 1) else pt
                }
                val newLaps = LapSplitAndMoveCalculator.recalculateLapsAfterSplit(
                    workoutId = workoutId,
                    existingLaps = existingLaps,
                    updatedSamples = updatedSamples,
                    splitLapNr = splitPoint.lapNr
                )
                persistUpdatedLapsAndRefresh(workoutId, newLaps, "split lap")
                Result.success(newLaps)
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.e(TAG, "Failed to split lap at sample index $splitSampleIndex for workout $workoutId", e)
                Result.failure(e)
            }
        }

    @Suppress("TooGenericExceptionCaught")
    suspend fun moveLapBoundary(
        workoutId: Long,
        boundaryLapNr: Long,
        newBoundarySampleIndex: Int
    ): Result<List<LapData>> = withContext(ioDispatcher) {
        try {
            val baseFileName = resolveExistingSamplesBaseName(workoutId)
                .getOrElse { return@withContext Result.failure(it) }
            val samples = getCropSamplePointsProvider(workoutId)
            if (samples.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("No samples for workout $workoutId"))
            }
            val existingLaps = lapsDatabaseManager.getLaps(workoutId)
            val validation = LapSplitAndMoveCalculator.validateBoundaryMove(
                samples = samples,
                boundaryLapNr = boundaryLapNr,
                newBoundaryIndex = newBoundarySampleIndex,
                existingLaps = existingLaps,
                workoutId = workoutId
            )
            if (!validation.isValid) {
                return@withContext Result.failure(
                    IllegalArgumentException(validation.errorMessage ?: "Invalid boundary position")
                )
            }
            val currentBoundaryIndex = samples.indexOfFirst { it.lapNr == boundaryLapNr + 1L }
            if (currentBoundaryIndex == -1) {
                return@withContext Result.failure(
                    IllegalStateException("Lap ${boundaryLapNr + 1} not found in samples")
                )
            }
            val targetBoundaryIndex = validation.clampedSampleIndex
            shiftSampleLapNumbersForMove(
                baseFileName = baseFileName,
                samples = samples,
                boundaryLapNr = boundaryLapNr,
                currentBoundaryIndex = currentBoundaryIndex,
                targetBoundaryIndex = targetBoundaryIndex
            )
            val newLaps = LapSplitAndMoveCalculator.recalculateLapsAfterBoundaryMove(
                workoutId = workoutId,
                existingLaps = existingLaps,
                samples = samples,
                boundaryLapNr = boundaryLapNr,
                newBoundarySampleIndex = targetBoundaryIndex
            )
            persistUpdatedLapsAndRefresh(workoutId, newLaps, "move lap boundary")
            Result.success(newLaps)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.e(
                TAG,
                "Failed to move lap boundary for lap $boundaryLapNr at index $newBoundarySampleIndex for $workoutId",
                e
            )
            Result.failure(e)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    suspend fun deleteLap(workoutId: Long, removedBoundaryLapNr: Long): Result<List<LapData>> =
        withContext(ioDispatcher) {
            try {
                val baseFileName = resolveExistingSamplesBaseName(workoutId)
                    .getOrElse { return@withContext Result.failure(it) }
                val existingLaps = lapsDatabaseManager.getLaps(workoutId)
                val deleteError = validateDeleteLapInputs(existingLaps, removedBoundaryLapNr)
                if (deleteError != null) return@withContext Result.failure(deleteError)

                samplesManager.decrementLapNumbersAbove(baseFileName, removedBoundaryLapNr)
                val newLaps = LapSplitAndMoveCalculator.recalculateLapsAfterMerge(
                    workoutId = workoutId,
                    existingLaps = existingLaps,
                    removedBoundaryLapNr = removedBoundaryLapNr
                )
                persistUpdatedLapsAndRefresh(workoutId, newLaps, "delete lap")
                Result.success(newLaps)
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.e(TAG, "Failed to delete lap boundary at lap $removedBoundaryLapNr for workout $workoutId", e)
                Result.failure(e)
            }
        }

    private fun resolveExistingSamplesBaseName(workoutId: Long): Result<String> {
        val baseFileName = summariesManager.getBaseFileName(workoutId)
            ?: return Result.failure(IllegalStateException("No baseFileName found for workout $workoutId"))
        return if (samplesManager.existsTable(baseFileName)) {
            Result.success(baseFileName)
        } else {
            Result.failure(IllegalStateException("Samples table does not exist for $baseFileName"))
        }
    }

    private fun validateSplitInputs(
        workoutId: Long,
        samples: List<CropSamplePoint>,
        splitSampleIndex: Int
    ): Throwable? = when {
        samples.isEmpty() -> IllegalStateException("No samples found for workout $workoutId")
        splitSampleIndex !in samples.indices ->
            IndexOutOfBoundsException("Split index $splitSampleIndex out of bounds [0, ${samples.size})")
        else -> null
    }

    private fun validateDeleteLapInputs(
        existingLaps: List<LapData>,
        removedBoundaryLapNr: Long
    ): Throwable? {
        if (existingLaps.size < 2) {
            return IllegalStateException("Cannot delete lap: workout must have at least 2 laps")
        }
        val hasAdjacentPair = existingLaps.any { it.lapNr == removedBoundaryLapNr } &&
            existingLaps.any { it.lapNr == removedBoundaryLapNr + 1L }
        return if (removedBoundaryLapNr < 1L || !hasAdjacentPair) {
            IllegalArgumentException(
                "Invalid boundary lap number $removedBoundaryLapNr for ${existingLaps.size} laps"
            )
        } else {
            null
        }
    }

    private fun shiftSampleLapNumbersForMove(
        baseFileName: String,
        samples: List<CropSamplePoint>,
        boundaryLapNr: Long,
        currentBoundaryIndex: Int,
        targetBoundaryIndex: Int
    ) {
        if (targetBoundaryIndex == currentBoundaryIndex) return
        if (targetBoundaryIndex > currentBoundaryIndex) {
            val startRowId = samples[currentBoundaryIndex].rowId
            val endRowId = samples[targetBoundaryIndex - 1].rowId
            samplesManager.updateLapNumberForSampleRange(baseFileName, startRowId, endRowId, boundaryLapNr)
        } else {
            val startRowId = samples[targetBoundaryIndex].rowId
            val endRowId = samples[currentBoundaryIndex - 1].rowId
            samplesManager.updateLapNumberForSampleRange(baseFileName, startRowId, endRowId, boundaryLapNr + 1L)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun persistUpdatedLapsAndRefresh(
        workoutId: Long,
        newLaps: List<LapData>,
        operationLabel: String
    ) {
        lapsDatabaseManager.replaceCroppedLaps(workoutId, newLaps)
        try {
            allWorkoutsFlow.value.find { it.id == workoutId }?.let { exportManager.exportWorkout(it) }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Non-fatal export cache refresh exception after $operationLabel: ${e.message}")
        }
        reloadWorkoutProvider(workoutId)
    }

    companion object {
        private const val TAG = "WorkoutLapMutationSvc"
    }
}
