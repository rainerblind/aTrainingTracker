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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist

import android.app.Application
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

import com.atrainingtracker.trainingtracker.exporter.ExportManager
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.WorkoutCardSectionPreferences
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRpeFeelSection
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSectionType
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.LapEditBottomSheet
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.ui.aftermath.photos.WorkoutPhotoPreviewBottomSheet
import com.atrainingtracker.trainingtracker.ui.aftermath.photos.WorkoutPhotoStrip
import com.atrainingtracker.trainingtracker.ui.map.WorkoutShareBottomSheet
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import com.atrainingtracker.trainingtracker.ui.components.export.ExportStatus
import com.atrainingtracker.trainingtracker.ui.components.MappableListItem
import com.atrainingtracker.trainingtracker.ui.components.workoutdescription.WorkoutDescription
import com.atrainingtracker.trainingtracker.ui.components.workoutdetails.WorkoutDetails
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.WorkoutExtrema
import com.atrainingtracker.trainingtracker.ui.components.workoutheader.WorkoutHeader
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.CreateLapOnMapSheet
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.MoveLapBoundaryOnMapSheet
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.WorkoutLaps
import com.atrainingtracker.trainingtracker.ui.components.strava.StravaActivitySection
import com.atrainingtracker.trainingtracker.ui.map.ElevationProfile
import com.atrainingtracker.trainingtracker.ui.map.MapTrack
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.PathPreviewMap
import com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricGraph
import com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricType
import com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricUtils
import com.atrainingtracker.trainingtracker.ui.map.buildValidatedBounds
import com.atrainingtracker.trainingtracker.ui.map.toMapTrack
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.GradeZoneDistributionCard
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneDistributionCard
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneDistributionCard
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.saveable.rememberSaveable
import com.atrainingtracker.trainingtracker.tracker.model.LiveWorkoutCardSnapshot
import com.atrainingtracker.trainingtracker.tracker.model.LiveWorkoutCardStateStore
import com.atrainingtracker.trainingtracker.ui.aftermath.LiveExtremaLabels
import com.atrainingtracker.trainingtracker.ui.aftermath.applyLiveSnapshot
import com.atrainingtracker.trainingtracker.ui.aftermath.filterVisibleRunningDynamics
import com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter
import kotlinx.coroutines.flow.StateFlow

/**
 * A comprehensive summary of a workout.
 * Note: This does NOT include a scroll modifier so it can be used
 * inside a LazyColumn/LazyVerticalChain in the future.
 */
@Composable
fun WorkoutSummary(
    workoutData: WorkoutData,
    isPlayServiceAvailable: Boolean,
    onExport: (FileFormat) -> Unit,
    onSaveAsRoute: () -> Unit,
    onDeleteRequest: () -> Unit,
    onEditWorkout: () -> Unit,
    onMapClick: () -> Unit,
    onSectionClick: ((WorkoutSectionType) -> Unit)? = null,
    onShareMapSnapshot: ((WorkoutData) -> Unit)? = null,
    modifier: Modifier = Modifier,
    onClusterClick: ((Long) -> Unit)? = null,
    onMarkFinished: (() -> Unit)? = null,
    preferences: WorkoutCardSectionPreferences = WorkoutCardSectionPreferences(),
    workoutSectionsOrder: List<WorkoutSectionType> = WorkoutSectionType.DEFAULT_ORDER,
    tuningConfig: TuningConfig? = null,
    liveSnapshotFlow: StateFlow<LiveWorkoutCardSnapshot?> = LiveWorkoutCardStateStore.snapshot
) {
    val context = LocalContext.current
    val formatters = LocalMetricFormatter.current
    val liveExtremaLabels = remember(context, TrainingApplication.getUnit()) { LiveExtremaLabels.from(context) }

    // Card-scoped live telemetry overlay (REQ-PER-047.2):
    // Finished cards NEVER subscribe to liveSnapshotFlow; unfinished non-matching cards suppress
    // non-matching emissions via distinctUntilChanged().
    val activeSnapshot = rememberMatchingLiveSnapshot(
        workoutId = workoutData.id,
        finished = workoutData.finished,
        liveSnapshotFlow = liveSnapshotFlow
    )
    val displayWorkoutData = remember(workoutData, activeSnapshot, liveExtremaLabels, formatters) {
        applyLiveSnapshot(
            workoutData = workoutData,
            snapshot = activeSnapshot,
            extremaLabels = liveExtremaLabels,
            formatters = formatters
        )
    }

    // When the workout is not yet finished (properly), we show it with an alpha of 0.5
    val contentAlpha = if (displayWorkoutData.headerData.finished) TTAlpha.High else 0.5f

    var activeEditingLap by remember { mutableStateOf<LapData?>(null) }
    var hrZoneDisplayMode by rememberSaveable { mutableStateOf<ZoneCardDisplayMode?>(null) }
    var powerZoneDisplayMode by rememberSaveable { mutableStateOf<ZoneCardDisplayMode?>(null) }
    var gradeZoneDisplayMode by rememberSaveable { mutableStateOf<ZoneCardDisplayMode?>(null) }
    val effectiveHrZoneDisplayMode = hrZoneDisplayMode ?: preferences.zoneCardDisplayMode
    val effectivePowerZoneDisplayMode = powerZoneDisplayMode ?: preferences.zoneCardDisplayMode
    val effectiveGradeZoneDisplayMode = gradeZoneDisplayMode ?: preferences.zoneCardDisplayMode
    val repository = remember(context) { WorkoutRepository.getInstance(context.applicationContext as Application) }
    val tuningDataStore = remember(context) { TuningPreferencesDataStore.getInstance(context) }
    val observedTuningConfig by tuningDataStore.tuningConfigFlow.collectAsState(initial = TuningConfig())
    val effectiveTuningConfig = tuningConfig ?: observedTuningConfig
    val coroutineScope = rememberCoroutineScope()

    var photosRefreshKey by remember { mutableIntStateOf(0) }
    val workoutPhotos by produceState<List<WorkoutPhotoEntry>>(
        initialValue = emptyList(),
        key1 = workoutData.id,
        key2 = photosRefreshKey,
        key3 = workoutData.exportStatuses
    ) {
        value = withContext(Dispatchers.IO) {
            repository.getWorkoutPhotos(workoutData.id)
        }
    }
    var activePreviewPhoto by remember { mutableStateOf<WorkoutPhotoEntry?>(null) }
    var activeSharePhoto by remember { mutableStateOf<WorkoutPhotoEntry?>(null) }
    var showShareModeSheet by rememberSaveable { mutableStateOf(false) }
    var showCreateLapSheet by rememberSaveable { mutableStateOf(false) }
    var showMoveBoundarySheet by rememberSaveable { mutableStateOf(false) }
    var moveBoundaryLapNr by rememberSaveable { mutableLongStateOf(1L) }

    // Lazy telemetry points loading (ATT-1714 / REQ-UI-210)
    val telemetryPoints by produceState<List<PathPoint>>(
        initialValue = emptyList(),
        key1 = workoutData.id,
        key2 = preferences.showTelemetryCharts
    ) {
        if (preferences.showTelemetryCharts) {
            value = withContext(Dispatchers.IO) {
                repository.getWorkoutTrackPoints(workoutData.id, TrackType.BEST)
            }
        } else {
            value = emptyList()
        }
    }

    // Lazy zone distribution loading (ATT-1714 / REQ-UI-210)
    val hrZoneDistribution by produceState<ZoneDistributionData?>(
        initialValue = null,
        key1 = workoutData.id,
        key2 = preferences.showZoneAnalysis
    ) {
        if (preferences.showZoneAnalysis) {
            value = withContext(Dispatchers.IO) {
                repository.getHeartRateZoneDistribution(workoutData.id, workoutData.bSportType)
            }
        } else {
            value = null
        }
    }

    val powerZoneDistribution by produceState<ZoneDistributionData?>(
        initialValue = null,
        key1 = workoutData.id,
        key2 = preferences.showZoneAnalysis
    ) {
        if (preferences.showZoneAnalysis) {
            value = withContext(Dispatchers.IO) {
                repository.getPowerZoneDistribution(workoutData.id)
            }
        } else {
            value = null
        }
    }

    val gradeZoneDistribution by produceState<ZoneDistributionData?>(
        initialValue = null,
        key1 = workoutData.id,
        key2 = preferences.showZoneAnalysis,
        key3 = preferences.showGradeDistribution
    ) {
        if (preferences.showZoneAnalysis && preferences.showGradeDistribution) {
            value = withContext(Dispatchers.IO) {
                repository.getGradeZoneDistribution(workoutData.id)
            }
        } else {
            value = null
        }
    }

    // Shared helpers for clickable body sections (opens matching Workout Details tab, REQ-UI-2805)
    val triggerSectionClick: (WorkoutSectionType) -> Unit = { sectionType ->
        if (onSectionClick != null) {
            onSectionClick(sectionType)
        } else {
            onMapClick()
        }
    }
    val sectionClickModifier: (WorkoutSectionType) -> Modifier = { sectionType ->
        Modifier
            .testTag("workout_summary_section_${sectionType.name}")
            .clickable {
                if (workoutData.headerData.finished) {
                    triggerSectionClick(sectionType)
                }
            }
    }

    MappableListItem(
        alpha = contentAlpha,
        modifier = modifier
    ) {
        // 1. Header & Primary Metrics (PERMANENT TOP IDENTITY ANCHOR - REQ-UI-255)
        val isActivelyTracked = TrainingApplication.isActivelyTracked(workoutData.id) || activeSnapshot != null
        val canDelete = !isActivelyTracked
        val canMarkFinished = !displayWorkoutData.headerData.finished && !isActivelyTracked
        WorkoutHeader(
            data = displayWorkoutData.headerData,
            onClicked = onMapClick,
            onExport = onExport,
            onSaveAsRoute = onSaveAsRoute,
            onDeleteRequest = onDeleteRequest,
            menuEnabled = displayWorkoutData.headerData.finished,
            canDelete = canDelete,
            onMarkFinished = if (canMarkFinished && onMarkFinished != null) onMarkFinished else null,
            onClusterClick = onClusterClick,
            onEditWorkout = onEditWorkout,
            onShareWorkout = if (displayWorkoutData.headerData.finished) { { showShareModeSheet = true } } else null,
            onClearRecordingErrors = { coroutineScope.launch { repository.clearRecordingErrors(workoutData.id) } },
            onSyncHealthConnect = if (displayWorkoutData.headerData.finished && HealthConnectManager.isAvailable(context)) {
                { HealthConnectManager.syncWorkoutAsync(context, workoutData, force = true) }
            } else null
        )

        HorizontalDivider(
            modifier = Modifier.fillMaxWidth(),
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )

        // 2. Dynamic Section Rendering Loop (REQ-UI-255 / REQ-UI-499)
        val hasMap = isPlayServiceAvailable && displayWorkoutData.mapPolyline != ""
        val hasElevation = displayWorkoutData.encodedAltitudes.isNotEmpty() || hasMap
        var renderedAnySection = false

        workoutSectionsOrder.forEach { sectionType ->
            when (sectionType) {
                WorkoutSectionType.RPE_AND_FEEL -> {
                    if (preferences.showRpeAndFeel && (displayWorkoutData.rpe != null || displayWorkoutData.feel != null)) {
                        if (renderedAnySection) {
                            HorizontalDivider(
                                modifier = Modifier.fillMaxWidth(),
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                        }
                        WorkoutRpeFeelSection(
                            rpe = displayWorkoutData.rpe,
                            feel = displayWorkoutData.feel,
                            activeTimeSec = displayWorkoutData.activeTimeSec,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(sectionClickModifier(WorkoutSectionType.RPE_AND_FEEL))
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                        renderedAnySection = true
                    }
                }
                WorkoutSectionType.DETAILS -> {
                    if (preferences.showDetails) {
                        if (renderedAnySection) {
                            HorizontalDivider(
                                modifier = Modifier.fillMaxWidth(),
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                        }
                        WorkoutDetails(
                            data = displayWorkoutData.detailsData,
                            modifier = sectionClickModifier(WorkoutSectionType.DETAILS),
                            enableCogganPowerMetrics = effectiveTuningConfig.enableCogganPowerMetrics,
                            showCogganPowerInWorkoutSummary = effectiveTuningConfig.showCogganPowerInWorkoutSummary,
                            enableAerobicEfficiencyModel = effectiveTuningConfig.enableAerobicEfficiencyModel,
                            showAerobicEfficiencyInWorkoutSummary = effectiveTuningConfig.showAerobicEfficiencyInWorkoutSummary,
                            enableCriticalPowerModel = effectiveTuningConfig.enableCriticalPowerModel,
                            showCriticalPowerInWorkoutSummary = effectiveTuningConfig.showCriticalPowerInWorkoutSummary,
                            enableCardioPowerDynamics = effectiveTuningConfig.enableCardioPowerDynamics,
                            showCardioPowerInWorkoutSummary = effectiveTuningConfig.showCardioPowerInWorkoutSummary
                        )
                        renderedAnySection = true
                    }
                }
                WorkoutSectionType.DESCRIPTION -> {
                    if (preferences.showDescription) {
                        WorkoutDescription(
                            data = displayWorkoutData.descriptionData,
                            modifier = sectionClickModifier(WorkoutSectionType.DESCRIPTION)
                        )
                        renderedAnySection = true
                    }
                }
                WorkoutSectionType.EXTREMA -> {
                    val visibleExtrema = remember(displayWorkoutData.extremaData, effectiveTuningConfig) {
                        displayWorkoutData.extremaData.filterVisibleRunningDynamics(effectiveTuningConfig)
                    }
                    if (preferences.showExtrema && visibleExtrema.dataRows.isNotEmpty()) {
                        WorkoutExtrema(
                            data = visibleExtrema,
                            modifier = sectionClickModifier(WorkoutSectionType.EXTREMA)
                        )
                        renderedAnySection = true
                    }
                }
                WorkoutSectionType.LAPS -> {
                    if (preferences.showLaps && displayWorkoutData.laps.isNotEmpty()) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                        WorkoutLaps(
                            laps = displayWorkoutData.laps,
                            bSportType = displayWorkoutData.bSportType,
                            lapDisplayMode = preferences.lapDisplayMode,
                            onLapClick = { lap -> activeEditingLap = lap },
                            onSplitLapClick = { showCreateLapSheet = true },
                            onMoveBoundaryClick = { boundaryLapNr ->
                                moveBoundaryLapNr = boundaryLapNr
                                showMoveBoundarySheet = true
                            },
                            onHeaderClick = {
                                if (workoutData.headerData.finished) {
                                    triggerSectionClick(WorkoutSectionType.LAPS)
                                }
                            },
                            headerModifier = Modifier.testTag("workout_summary_section_${WorkoutSectionType.LAPS.name}")
                        )
                        renderedAnySection = true
                    }
                }
                WorkoutSectionType.STRAVA -> {
                    if (preferences.showStrava && !workoutData.stravaActivityData.isNullOrBlank()) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                        StravaActivitySection(
                            rawActivityJson = workoutData.stravaActivityData
                        )
                        renderedAnySection = true
                    }
                }
                WorkoutSectionType.MAP -> {
                    if (preferences.showMapPreview && hasMap) {
                        val startTitle = if (!workoutData.startLocationName.isNullOrBlank()) {
                            "${stringResource(R.string.Start)}: ${workoutData.startLocationName}"
                        } else null
                        val endTitle = if (!workoutData.endLocationName.isNullOrBlank()) {
                            "${stringResource(R.string.Stop)}: ${workoutData.endLocationName}"
                        } else null

                        WorkoutPathPreviewMap(
                            workoutData = workoutData,
                            startTitle = startTitle,
                            endTitle = endTitle,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp),
                            onMapClick = { triggerSectionClick(WorkoutSectionType.MAP) }
                        )
                        renderedAnySection = true
                    }
                }
                WorkoutSectionType.ELEVATION -> {
                    if (preferences.showElevationProfile && hasElevation) {
                        ElevationProfile(
                            encodedAltitudes = workoutData.encodedAltitudes,
                            encodedDistances = workoutData.encodedDistances,
                            currentDistance = null,
                            minAltitudeOverride = workoutData.minAltitude,
                            maxAltitudeOverride = workoutData.maxAltitude,
                            alignWithTelemetryCharts = false,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(100.dp)
                                .testTag("workout_summary_section_${WorkoutSectionType.ELEVATION.name}")
                                .clickable { triggerSectionClick(WorkoutSectionType.ELEVATION) }
                        )
                        renderedAnySection = true
                    }
                }
                WorkoutSectionType.CHARTS -> {
                    // 8. Telemetry Metric Graphs
                    if (preferences.showTelemetryCharts && telemetryPoints.isNotEmpty()) {
                        val chartsClickModifier = sectionClickModifier(WorkoutSectionType.CHARTS)
                        if (TelemetryMetricUtils.hasSpeedData(telemetryPoints)) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                            val isRunning = workoutData.bSportType == BSportType.RUN
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(chartsClickModifier)
                            ) {
                                Text(
                                    text = stringResource(if (isRunning) R.string.graph_heading_pace else R.string.graph_heading_speed),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp)
                                )
                                TelemetryMetricGraph(
                                    pathPoints = telemetryPoints,
                                    metricType = if (isRunning) TelemetryMetricType.PACE else TelemetryMetricType.SPEED,
                                    currentDistance = null,
                                    onDistanceSelected = {},
                                    bSportType = workoutData.bSportType,
                                    enableGestures = false,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                        if (TelemetryMetricUtils.hasHeartRateData(telemetryPoints)) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(chartsClickModifier)
                            ) {
                                Text(
                                    text = stringResource(R.string.graph_heading_heart_rate),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp)
                                )
                                TelemetryMetricGraph(
                                    pathPoints = telemetryPoints,
                                    metricType = TelemetryMetricType.HEART_RATE,
                                    currentDistance = null,
                                    onDistanceSelected = {},
                                    bSportType = workoutData.bSportType,
                                    enableGestures = false,
                                    zoneDistribution = hrZoneDistribution,
                                    zoneDisplayMode = effectiveHrZoneDisplayMode,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                        if (TelemetryMetricUtils.hasPowerData(telemetryPoints)) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(chartsClickModifier)
                            ) {
                                Text(
                                    text = stringResource(R.string.graph_heading_power),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp)
                                )
                                TelemetryMetricGraph(
                                    pathPoints = telemetryPoints,
                                    metricType = TelemetryMetricType.POWER,
                                    currentDistance = null,
                                    onDistanceSelected = {},
                                    bSportType = workoutData.bSportType,
                                    enableGestures = false,
                                    zoneDistribution = powerZoneDistribution,
                                    zoneDisplayMode = effectivePowerZoneDisplayMode,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                        if (effectiveTuningConfig.enableCriticalPowerModel && TelemetryMetricUtils.hasWPrimeBalData(telemetryPoints)) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(chartsClickModifier)
                            ) {
                                Text(
                                    text = stringResource(R.string.w_prime_bal),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp)
                                )
                                TelemetryMetricGraph(
                                    pathPoints = telemetryPoints,
                                    metricType = TelemetryMetricType.W_PRIME_BAL,
                                    currentDistance = null,
                                    onDistanceSelected = {},
                                    bSportType = workoutData.bSportType,
                                    enableGestures = false,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
                WorkoutSectionType.ZONES -> {
                    // 9. Zone Distribution Cards
                    if (preferences.showZoneAnalysis && (hrZoneDistribution != null || powerZoneDistribution != null)) {
                        val zonesClickModifier = sectionClickModifier(WorkoutSectionType.ZONES)
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                        hrZoneDistribution?.let { distribution ->
                            HeartRateZoneDistributionCard(
                                distribution = distribution,
                                displayMode = effectiveHrZoneDisplayMode,
                                onDisplayModeChange = { hrZoneDisplayMode = it },
                                showModeSelector = false,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                                    .then(zonesClickModifier)
                            )
                        }
                        powerZoneDistribution?.let { distribution ->
                            PowerZoneDistributionCard(
                                distribution = distribution,
                                displayMode = effectivePowerZoneDisplayMode,
                                onDisplayModeChange = { powerZoneDisplayMode = it },
                                showModeSelector = false,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                                    .then(zonesClickModifier)
                            )
                        }
                    }
                }
                WorkoutSectionType.GRADE_DISTRIBUTION -> {
                    if (preferences.showGradeDistribution && gradeZoneDistribution != null) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                        gradeZoneDistribution?.let { distribution ->
                            GradeZoneDistributionCard(
                                distribution = distribution,
                                displayMode = effectiveGradeZoneDisplayMode,
                                onDisplayModeChange = { gradeZoneDisplayMode = it },
                                showModeSelector = false,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                                    .then(sectionClickModifier(WorkoutSectionType.GRADE_DISTRIBUTION))
                            )
                        }
                    }
                }
                WorkoutSectionType.EXPORT_STATUS -> {
                    // 10. Export Status Section
                    if (preferences.showExportStatus) {
                        val appContext = context.applicationContext ?: context
                        ExportStatus(
                            exportStatuses = workoutData.exportStatuses,
                            onRetryFailedExports = { group, failedDetails ->
                                val failedFormats = failedDetails.mapNotNull { it.fileFormat }.distinct()
                                if (failedFormats.isNotEmpty()) {
                                    ExportManager.retryFailedExportsAsync(
                                        appContext,
                                        workoutData,
                                        group.exportType,
                                        failedFormats
                                    )
                                }
                            }
                        )
                    }
                }
                WorkoutSectionType.PHOTOS -> {
                    if (preferences.showPhotos && (workoutPhotos.isNotEmpty() || preferences.showPhotoAddButton)) {
                        if (renderedAnySection) {
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 12.dp), thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        WorkoutPhotoStrip(
                            photos = workoutPhotos,
                            onPhotoClick = { photo -> activePreviewPhoto = photo },
                            onAddPhotos = { uris ->
                                coroutineScope.launch {
                                    uris.forEach { uri ->
                                        repository.addWorkoutPhoto(workoutData.id, uri, null)
                                    }
                                    photosRefreshKey++
                                }
                            },
                            showAddButton = preferences.showPhotoAddButton,
                            thumbnailSize = preferences.photoThumbnailSize
                        )
                        renderedAnySection = true
                    }
                }
                WorkoutSectionType.HRV -> {
                    // HRV analytics are rendered exclusively in Workout Details multi-tab view (REQ-UI-527)
                }
            }
        }

        // Final spacing at the bottom of the summary
        Spacer(modifier = Modifier.height(12.dp))
    }

    activeEditingLap?.let { lap ->
        val context = LocalContext.current
        val coroutineScope = rememberCoroutineScope()
        LapEditBottomSheet(
            workoutData = workoutData,
            initialLapNr = lap.lapNr,
            isPlayServiceAvailable = isPlayServiceAvailable,
            onDismissRequest = { activeEditingLap = null },
            onSaveLap = { lapNr, name, description ->
                coroutineScope.launch {
                    WorkoutRepository.getInstance(context.applicationContext as Application)
                        .updateLapDetails(workoutData.id, lapNr, name, description)
                }
            },
            onMoveBoundaryClick = { boundaryLapNr ->
                activeEditingLap = null
                moveBoundaryLapNr = boundaryLapNr
                showMoveBoundarySheet = true
            },
            onDeleteLapClick = { boundaryLapNr ->
                coroutineScope.launch {
                    WorkoutRepository.getInstance(context.applicationContext as Application)
                        .deleteLap(workoutData.id, boundaryLapNr)
                    activeEditingLap = null
                }
            }
        )
    }

    activePreviewPhoto?.let { photo ->
        WorkoutPhotoPreviewBottomSheet(
            photo = photo,
            onDismissRequest = { activePreviewPhoto = null },
            onDeletePhoto = { photoToDelete ->
                coroutineScope.launch {
                    repository.deleteWorkoutPhoto(photoToDelete.id)
                    photosRefreshKey++
                    activePreviewPhoto = null
                }
            },
            onShareOverlay = { photoToShare ->
                activeSharePhoto = photoToShare
                activePreviewPhoto = null
            }
        )
    }

    activeSharePhoto?.let { photo ->
        WorkoutShareBottomSheet(
            workoutData = workoutData,
            onDismissRequest = { activeSharePhoto = null },
            onSelectMapSnapshot = { activeSharePhoto = null },
            initialPhotoUri = photo.uri,
            attachedPhotos = workoutPhotos.map { it.uri }
        )
    }

    if (showShareModeSheet) {
        WorkoutShareBottomSheet(
            workoutData = workoutData,
            onDismissRequest = { showShareModeSheet = false },
            onSelectMapSnapshot = {
                showShareModeSheet = false
                if (workoutData.headerData.finished) {
                    if (onShareMapSnapshot != null) {
                        onShareMapSnapshot(workoutData)
                    } else {
                        onMapClick()
                    }
                }
            },
            attachedPhotos = workoutPhotos.map { it.uri }
        )
    }

    if (showCreateLapSheet) {
        CreateLapOnMapSheet(
            workoutId = workoutData.id,
            bSportType = workoutData.bSportType,
            sportTypeId = workoutData.sportId,
            existingLaps = workoutData.laps,
            repository = repository,
            onDismiss = { showCreateLapSheet = false },
            onSplitConfirmed = { splitIndex ->
                coroutineScope.launch {
                    repository.splitLapAtSample(workoutData.id, splitIndex)
                    showCreateLapSheet = false
                }
            }
        )
    }

    if (showMoveBoundarySheet) {
        MoveLapBoundaryOnMapSheet(
            workoutId = workoutData.id,
            boundaryLapNr = moveBoundaryLapNr,
            bSportType = workoutData.bSportType,
            sportTypeId = workoutData.sportId,
            existingLaps = workoutData.laps,
            repository = repository,
            onDismiss = { showMoveBoundarySheet = false },
            onBoundaryMoved = { boundaryLapNr, newIndex ->
                coroutineScope.launch {
                    repository.moveLapBoundary(workoutData.id, boundaryLapNr, newIndex)
                    showMoveBoundarySheet = false
                }
            }
        )
    }
}

/**
 * Shared map preview wrapper that memoizes [WorkoutData.toMapTrack] across all 9 fields read
 * during track decoding and forwards validated persisted [LatLngBounds] as `targetBounds`.
 */
@Composable
internal fun WorkoutPathPreviewMap(
    workoutData: WorkoutData,
    startTitle: String?,
    endTitle: String?,
    modifier: Modifier = Modifier,
    onMapClick: () -> Unit,
    trackDecoder: (WorkoutData) -> MapTrack = { it.toMapTrack() }
) {
    val mapTrack = remember(
        workoutData.id,
        workoutData.bSportType,
        workoutData.mapPolyline,
        workoutData.encodedAltitudes,
        workoutData.encodedDistances,
        workoutData.minLat,
        workoutData.minLng,
        workoutData.maxLat,
        workoutData.maxLng
    ) {
        trackDecoder(workoutData)
    }
    val targetBounds = remember(
        workoutData.minLat,
        workoutData.minLng,
        workoutData.maxLat,
        workoutData.maxLng
    ) {
        buildValidatedBounds(
            minLat = workoutData.minLat,
            minLng = workoutData.minLng,
            maxLat = workoutData.maxLat,
            maxLng = workoutData.maxLng
        )
    }

    PathPreviewMap(
        path = mapTrack,
        modifier = modifier,
        start = workoutData.startLatLng,
        end = workoutData.endLatLng,
        apex = workoutData.maxDisplacementLatLng,
        startTitle = startTitle,
        endTitle = endTitle,
        targetBounds = targetBounds,
        onMapClick = onMapClick,
        sportTypeId = workoutData.sportId,
        bSportType = workoutData.bSportType
    )
}

/**
 * Replicates the logic from SummaryViewHolder.kt init block:
 * A Map with an Elevation Profile overlaid at the bottom.
 */
@Composable
private fun WorkoutMediaSection(
    workoutData: WorkoutData,
    onMapClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(300.dp) // Total height for map + profile area
    ) {
        val startTitle = if (!workoutData.startLocationName.isNullOrBlank()) {
            "${stringResource(R.string.Start)}: ${workoutData.startLocationName}"
        } else null
        val endTitle = if (!workoutData.endLocationName.isNullOrBlank()) {
            "${stringResource(R.string.Stop)}: ${workoutData.endLocationName}"
        } else null

        // 1. The Map (Weight 1 lets it take remaining space above profile)
        WorkoutPathPreviewMap(
            workoutData = workoutData,
            startTitle = startTitle,
            endTitle = endTitle,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            onMapClick = { onMapClick() }
        )


        // 2. The Elevation Profile
        ElevationProfile(
            // pathPoints = points,
            encodedAltitudes = workoutData.encodedAltitudes,
            encodedDistances = workoutData.encodedDistances,
            currentDistance = null,
            minAltitudeOverride = workoutData.minAltitude,
            maxAltitudeOverride = workoutData.maxAltitude,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onMapClick() }
        )
    }
}