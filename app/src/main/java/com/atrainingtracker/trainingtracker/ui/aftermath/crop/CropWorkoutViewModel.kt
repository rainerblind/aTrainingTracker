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

package com.atrainingtracker.trainingtracker.ui.aftermath.crop

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.domain.crop.CropWorkoutMath
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ViewModel managing the state and business logic for cropping workout start and end points.
 */
class CropWorkoutViewModel @JvmOverloads constructor(
    application: Application,
    val workoutId: Long,
    private val repository: WorkoutRepository = WorkoutRepository.getInstance(application),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(CropWorkoutUiState())
    val uiState: StateFlow<CropWorkoutUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var needsReload: Boolean = false

    init {
        loadData()
    }

    /** Marks cached crop state stale on sheet dismiss so reopening reloads fresh samples (REQ-STB-039.1). */
    fun markStale() {
        needsReload = true
        if (!_uiState.value.isCropping) {
            loadJob?.cancel()
            loadJob = null
        }
    }

    /** Triggers a fresh reload when reopening the sheet after a prior dismiss or crop (REQ-STB-039.1). */
    fun reloadIfStale() {
        if (needsReload) {
            loadData()
        }
    }

    fun loadData() {
        if (_uiState.value.isCropping) return
        loadJob?.cancel()
        needsReload = false
        _uiState.update {
            it.copy(
                isLoading = true,
                errorMessageResId = null,
                points = emptyList(),
                totalPoints = 0,
                startIndex = 0,
                endIndex = 0,
                isValid = false
            )
        }
        loadJob = viewModelScope.launch {
            val workout = repository.allWorkouts.value.find { it.id == workoutId }
                ?: withContext(ioDispatcher) { repository.getWorkoutDataDirect(workoutId) }
            val resolvedSportTypeId = workout?.sportId?.takeIf { it > 0L }
            val resolvedSportType = workout?.bSportType ?: BSportType.UNKNOWN
            val points = repository.getCropSamplePoints(workoutId)
            _uiState.update { current ->
                buildLoadedUiState(
                    current = current,
                    workoutName = workout?.workoutName ?: "",
                    sportTypeId = resolvedSportTypeId,
                    resolvedSportType = resolvedSportType,
                    points = points
                )
            }
        }
    }

    private fun buildLoadedUiState(
        current: CropWorkoutUiState,
        workoutName: String,
        sportTypeId: Long?,
        resolvedSportType: BSportType,
        points: List<CropSamplePoint>
    ): CropWorkoutUiState {
        if (points.isEmpty()) {
            return current.copy(
                isLoading = false,
                workoutName = workoutName,
                sportTypeId = sportTypeId,
                bSportType = resolvedSportType,
                errorMessageResId = R.string.crop_export_failed_retry,
                points = emptyList(),
                totalPoints = 0,
                startIndex = 0,
                endIndex = 0,
                isValid = false
            )
        }
        val total = points.size
        val origDist = (points.last().distanceTotalM - points.first().distanceTotalM).coerceAtLeast(0.0)
        val origDur = (points.last().timeTotalS - points.first().timeTotalS).coerceAtLeast(0L)
        val activeSec = (points.last().timeActiveS - points.first().timeActiveS).coerceAtLeast(0L).toInt()
        return current.copy(
            isLoading = false,
            workoutName = workoutName,
            sportTypeId = sportTypeId,
            bSportType = resolvedSportType,
            totalPoints = total,
            startIndex = 0,
            endIndex = total - 1,
            originalDistanceM = origDist,
            originalDurationS = origDur,
            croppedDistanceM = origDist,
            croppedDurationS = origDur,
            croppedAvgSpeedMps = CropWorkoutMath.calculateAverageSpeed(origDist, activeSec),
            points = points,
            isValid = CropWorkoutMath.isCropValid(0, total - 1, total, origDur.toDouble())
        )
    }

    fun updateRange(start: Int, end: Int) {
        val current = _uiState.value
        val points = current.points
        if (points.isEmpty()) return

        val clampedStart = start.coerceIn(0, points.size - 1)
        val clampedEnd = end.coerceIn(clampedStart, points.size - 1)
        val startPt = points[clampedStart]
        val endPt = points[clampedEnd]

        val croppedDist = (endPt.distanceTotalM - startPt.distanceTotalM).coerceAtLeast(0.0)
        val croppedDur = (endPt.timeTotalS - startPt.timeTotalS).coerceAtLeast(0L)
        val croppedActiveTime = (endPt.timeActiveS - startPt.timeActiveS).coerceAtLeast(0L).toInt()
        val valid = CropWorkoutMath.isCropValid(clampedStart, clampedEnd, current.totalPoints, croppedDur.toDouble())
        val avgSpeed = CropWorkoutMath.calculateAverageSpeed(croppedDist, croppedActiveTime)

        _uiState.update {
            it.copy(
                startIndex = clampedStart,
                endIndex = clampedEnd,
                croppedDistanceM = croppedDist,
                croppedDurationS = croppedDur,
                croppedAvgSpeedMps = avgSpeed,
                isValid = valid
            )
        }
    }

    fun executeCrop(onSuccess: () -> Unit, onError: (Int) -> Unit) {
        val current = _uiState.value
        if (!current.isValid || current.isCropping) return

        // Synchronous double-tap guard (REQ-UI-427.4)
        _uiState.update { it.copy(isCropping = true) }

        viewModelScope.launch {
            val result = repository.cropWorkout(workoutId, current.startIndex, current.endIndex)
            _uiState.update { it.copy(isCropping = false) }

            result.fold(
                onSuccess = {
                    needsReload = true
                    onSuccess()
                },
                onFailure = { error ->
                    val errorRes = when (error) {
                        is CropStorageException -> error.stringResId
                        else -> R.string.crop_export_failed_retry
                    }
                    _uiState.update { it.copy(errorMessageResId = errorRes) }
                    onError(errorRes)
                }
            )
        }
    }

    class Factory @JvmOverloads constructor(
        private val application: Application,
        private val workoutId: Long,
        private val repository: WorkoutRepository = WorkoutRepository.getInstance(application),
        private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CropWorkoutViewModel(application, workoutId, repository, ioDispatcher) as T
        }
    }
}
