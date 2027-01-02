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

package com.atrainingtracker.trainingtracker.ui.aftermath

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPause
import com.atrainingtracker.trainingtracker.repositories.AthleteMetricsRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.ui.map.WorkoutMapLayerConfig
import com.atrainingtracker.trainingtracker.ui.map.WorkoutMapSpatialLayer
import com.atrainingtracker.trainingtracker.ui.map.rememberWorkoutDetailPauses
import com.atrainingtracker.trainingtracker.util.runCatchingCancellable
import com.atrainingtracker.trainingtracker.zones.ZoneCalculationMath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val FALLBACK_HR_MAX_BUFFER_BPM = 10

@Composable
internal fun rememberPauseLayerUiState(
    workoutData: WorkoutData,
    overridePauses: List<WorkoutPause>?,
    preferenceManager: MyPreferenceManager,
    initialAutoShareSnapshot: Boolean,
    coroutineScope: CoroutineScope
): PauseLayerUiState {
    val showPausesLayer by preferenceManager.showWorkoutMapPausesFlow.collectAsState(initial = true)
    val pauseCropSignature = "${workoutData.startTimeS}:${workoutData.totalTimeSec}:" +
        "${workoutData.activeTimeSec}:${workoutData.totalDistance}"
    val loadedPauses = rememberWorkoutDetailPauses(
        workoutId = workoutData.id,
        cropSignature = pauseCropSignature,
        overridePauses = overridePauses
    )
    val mappablePauses = remember(loadedPauses) { loadedPauses.filter { it.hasValidLocation } }
    var selectedPause by remember(workoutData.id) { mutableStateOf<WorkoutPause?>(null) }
    LaunchedEffect(showPausesLayer, initialAutoShareSnapshot, mappablePauses) {
        selectedPause = if (!showPausesLayer || initialAutoShareSnapshot) {
            null
        } else {
            selectedPause?.let { active -> mappablePauses.firstOrNull { it.id == active.id } }
        }
    }
    return PauseLayerUiState(
        loadedPauses = loadedPauses,
        mappablePauses = mappablePauses,
        hasMappablePauses = mappablePauses.isNotEmpty(),
        showPausesLayer = showPausesLayer,
        selectedPause = selectedPause,
        onSelectPause = { selectedPause = it },
        onTogglePausesLayer = {
            val nextEnabled = !showPausesLayer
            if (!nextEnabled) selectedPause = null
            coroutineScope.launch { preferenceManager.setShowWorkoutMapPauses(nextEnabled) }
        }
    )
}

@Composable
internal fun rememberPhotoLayerUiState(
    workoutData: WorkoutData,
    overridePhotos: List<WorkoutPhotoEntry>?,
    repository: WorkoutRepository,
    preferenceManager: MyPreferenceManager,
    coroutineScope: CoroutineScope
): PhotoLayerUiState {
    val mapLayerConfig by preferenceManager.workoutMapLayerConfigFlow.collectAsState(
        initial = WorkoutMapLayerConfig()
    )
    val showPhotosLayer = WorkoutMapSpatialLayer.PHOTOS in mapLayerConfig.enabledLayers
    var photosRefreshTick by remember(workoutData.id) { mutableIntStateOf(0) }
    val loadedPhotos by produceState(
        initialValue = overridePhotos ?: emptyList(),
        workoutData.id,
        workoutData.exportStatuses,
        photosRefreshTick,
        overridePhotos
    ) {
        value = overridePhotos ?: withContext(Dispatchers.IO) {
            runCatchingCancellable { repository.getWorkoutPhotos(workoutData.id) }.getOrDefault(emptyList())
        }
    }
    var activeSharePhoto by remember(workoutData.id) { mutableStateOf<WorkoutPhotoEntry?>(null) }
    return PhotoLayerUiState(
        loadedPhotos = loadedPhotos,
        showPhotosLayer = showPhotosLayer,
        onTogglePhotosLayer = {
            coroutineScope.launch {
                preferenceManager.toggleWorkoutMapSpatialLayer(WorkoutMapSpatialLayer.PHOTOS)
            }
        },
        onRefreshPhotos = { photosRefreshTick++ },
        onDeletePhoto = { deleted ->
            coroutineScope.launch {
                withContext(Dispatchers.IO) { repository.deleteWorkoutPhoto(deleted.id) }
                photosRefreshTick++
            }
        },
        activeSharePhoto = activeSharePhoto,
        onSelectSharePhoto = { activeSharePhoto = it }
    )
}

internal suspend fun persistFallbackPowerThresholds(context: Context, newFtp: Int, lt1PowerWatts: Int?) {
    runCatchingCancellable {
        val settingsDataStore = SettingsDataStore.getInstance(context.applicationContext)
        val metricsRepo = AthleteMetricsRepository.getInstance(context.applicationContext)
        val thresholds = ZoneCalculationMath.calculateCogganPowerZones(newFtp)
        val cutoffs = listOf(
            thresholds.z1Max, thresholds.z2Max, thresholds.z3Max,
            thresholds.z4Max, thresholds.z5Max, thresholds.z6Max
        )
        settingsDataStore.saveCalculatedPowerZones(newFtp, cutoffs)
        metricsRepo.addEntry(metricType = AthleteMetricType.FTP_WATTS, value = newFtp.toDouble())
        if (lt1PowerWatts != null &&
            AthleteMetricType.LT1_PWR_BIKE_WATTS.isValidMetricValue(lt1PowerWatts.toDouble())
        ) {
            metricsRepo.addEntry(
                metricType = AthleteMetricType.LT1_PWR_BIKE_WATTS,
                value = lt1PowerWatts.toDouble()
            )
        }
    }.onFailure { e ->
        Log.e("TrackOnMapScreen", "Error updating FTP in fallback", e)
    }
}

internal suspend fun persistFallbackHrZones(
    context: Context,
    bSportType: BSportType,
    newHrvt1: Int,
    newHrvt2: Int
) {
    runCatchingCancellable {
        val settingsDataStore = SettingsDataStore.getInstance(context.applicationContext)
        val metricsRepo = AthleteMetricsRepository.getInstance(context.applicationContext)
        val isRun = bSportType == BSportType.RUN
        val zoneType = if (isRun) SettingsDataStore.ZoneType.HR_RUN else SettingsDataStore.ZoneType.HR_BIKE
        val lt1Type = if (isRun) AthleteMetricType.LT1_HR_RUN_BPM else AthleteMetricType.LT1_HR_BIKE_BPM
        val lthrType = if (isRun) AthleteMetricType.LTHR_RUN_BPM else AthleteMetricType.LTHR_BIKE_BPM
        recordValidHrMetric(metricsRepo, lt1Type, newHrvt1)
        recordValidHrMetric(metricsRepo, lthrType, newHrvt2)
        val hrMax = resolveAndRecordFallbackHrMax(settingsDataStore, metricsRepo, isRun, newHrvt2)
        val hrRest = settingsDataStore.hrRestFlow.firstOrNull()
        val thresholds = ZoneCalculationMath.calculateThresholdAnchoredHeartRateZones(
            hrvt1 = newHrvt1, hrvt2 = newHrvt2, hrMax = hrMax, hrRest = hrRest
        )
        val cutoffs = listOf(thresholds.z1Max, thresholds.z2Max, thresholds.z3Max, thresholds.z4Max)
        settingsDataStore.saveCalculatedHeartRateZones(
            zoneType = zoneType, hrMax = hrMax, hrRest = hrRest, method = "HRVT_ANCHORS", cutoffs = cutoffs
        )
    }.onFailure { e ->
        Log.e("TrackOnMapScreen", "Error updating HR zones in fallback", e)
    }
}

private suspend fun recordValidHrMetric(
    metricsRepo: AthleteMetricsRepository,
    metricType: AthleteMetricType,
    bpm: Int
) {
    if (metricType.isValidMetricValue(bpm.toDouble())) {
        metricsRepo.addEntry(metricType = metricType, value = bpm.toDouble())
    }
}

private suspend fun resolveAndRecordFallbackHrMax(
    settingsDataStore: SettingsDataStore,
    metricsRepo: AthleteMetricsRepository,
    isRun: Boolean,
    newHrvt2: Int
): Int {
    val hrMaxType = if (isRun) AthleteMetricType.HR_MAX_RUN_BPM else AthleteMetricType.HR_MAX_BIKE_BPM
    val sportHrMax = if (isRun) {
        settingsDataStore.hrMaxRunFlow.firstOrNull()
    } else {
        settingsDataStore.hrMaxBikeFlow.firstOrNull()
    }
    val configuredHrMax = sportHrMax ?: settingsDataStore.hrMaxFlow.firstOrNull() ?: SettingsDataStore.DEFAULT_HR_MAX
    val hrMax = if (configuredHrMax > newHrvt2) {
        configuredHrMax
    } else {
        (newHrvt2 + FALLBACK_HR_MAX_BUFFER_BPM).coerceAtMost(ZoneCalculationMath.MAX_HR_MAX)
    }
    if (sportHrMax == null || hrMax > configuredHrMax) {
        recordValidHrMetric(metricsRepo, hrMaxType, hrMax)
    }
    return hrMax
}
