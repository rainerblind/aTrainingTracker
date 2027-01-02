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

import android.app.Application
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutMmpBenchmarkQueries
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPause
import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.ui.aftermath.splits.LapSplitCalculator
import com.atrainingtracker.trainingtracker.ui.aftermath.splits.LapSplitChartData
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.MmpReferenceMode
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.map.DEFAULT_TELEMETRY_CHART_ORDER
import com.atrainingtracker.trainingtracker.ui.map.LapSegmentUtils
import com.atrainingtracker.trainingtracker.ui.map.MapTrack
import com.atrainingtracker.trainingtracker.ui.map.MapsReadinessState
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.TelemetryChartKind
import com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricUtils
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.map.hasAnyTelemetryChartSeries
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapRenderTheme
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberResolvedOfflineRenderTheme
import com.atrainingtracker.trainingtracker.ui.map.rememberGoogleMapsReadinessState
import com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class TrackOnMapScreenBundle(
    val coroutineScope: CoroutineScope,
    val prefs: TrackOnMapPreferencesState,
    val pauseState: PauseLayerUiState,
    val photoState: PhotoLayerUiState,
    val uiState: TrackOnMapUiState,
    val callbacks: TrackOnMapCallbacks,
    val sessionRenderThemeOverrideState: MutableState<OfflineMapRenderTheme?>,
    val resolvedDisplayTheme: OfflineMapRenderTheme?
)

/**
 * Deterministic semantics test tags for [TrackLayersMenuButton] (`REQ-REV-016.2` / `TST-REV-017`).
 */
internal object TrackOnMapTestTags {
    const val EXPAND_FULLSCREEN_BUTTON = "track_expand_fullscreen_button"
    const val LAYERS_BUTTON = "track_layers_button"
    const val LAYERS_MENU = "track_layers_menu"
    fun layerMenuItem(type: TrackType): String = "track_layers_item_${type.name}"
}

internal data class TrackOnMapPreferencesState(
    val preferenceManager: MyPreferenceManager,
    val settingsDataStore: SettingsDataStore,
    val tuningConfig: TuningConfig,
    val persistedMmpDensityEnabled: Boolean,
    val defaultMmpReferenceMode: MmpReferenceMode?,
    val activeDetailPrefs: WorkoutDetailPreferences,
    val activeTabsConfig: List<WorkoutDetailTabConfig>,
    val isTabsConfigReady: Boolean,
    val persistedHiddenCharts: Set<TelemetryChartKind>,
    val persistedChartOrder: List<TelemetryChartKind>
)

internal data class PauseLayerUiState(
    val loadedPauses: List<WorkoutPause>,
    val mappablePauses: List<WorkoutPause>,
    val hasMappablePauses: Boolean,
    val showPausesLayer: Boolean,
    val selectedPause: WorkoutPause?,
    val onSelectPause: (WorkoutPause?) -> Unit,
    val onTogglePausesLayer: () -> Unit
)

internal data class PhotoLayerUiState(
    val loadedPhotos: List<WorkoutPhotoEntry>,
    val showPhotosLayer: Boolean,
    val onTogglePhotosLayer: () -> Unit,
    val onRefreshPhotos: () -> Unit,
    val onDeletePhoto: (WorkoutPhotoEntry) -> Unit,
    val activeSharePhoto: WorkoutPhotoEntry?,
    val onSelectSharePhoto: (WorkoutPhotoEntry?) -> Unit
)

internal data class TrackOnMapZoneModeStates(
    val hrZoneDisplayModeState: MutableState<ZoneCardDisplayMode?>,
    val powerZoneDisplayModeState: MutableState<ZoneCardDisplayMode?>,
    val gradeZoneDisplayModeState: MutableState<ZoneCardDisplayMode?>,
    val activeHrDisplayMode: ZoneCardDisplayMode,
    val activePowerDisplayMode: ZoneCardDisplayMode,
    val activeGradeDisplayMode: ZoneCardDisplayMode
)

internal data class TrackOnMapDialogStates(
    val showFullscreenMapState: MutableState<Boolean>,
    val sharedScrubDistanceState: MutableState<Double?>,
    val fullscreenScrubDistanceState: MutableState<Double?>,
    val selectedLapNrState: MutableState<Long?>,
    val showTabsConfigSheetState: MutableState<Boolean>,
    val tabsConfigInitialTabIdState: MutableState<String?>,
    val showClusterSelectionDialogState: MutableState<Boolean>,
    val clusterCandidates: List<Pair<WorkoutCluster, Double>>,
    val clusterOverrideState: MutableState<Pair<Long, String?>?>,
    val showCreateLapSheetState: MutableState<Boolean>,
    val showMoveBoundarySheetState: MutableState<Boolean>,
    val moveBoundaryLapNrState: MutableLongState,
    val candidateSplitIndexState: MutableState<Int?>,
    val activeEditingLapState: MutableState<LapData?>
)

internal data class TrackOnMapUiState(
    val effectiveWorkoutData: WorkoutData,
    val filteredTracks: List<MapTrack>,
    val hasGpsTrack: Boolean,
    val splitChartData: LapSplitChartData?,
    val activeScrubPath: List<PathPoint>?,
    val lapSegment: List<LatLng>,
    val hasAltitudeData: Boolean,
    val sectionAvailability: WorkoutDetailSectionAvailability,
    val visibleTabs: List<WorkoutDetailTabConfig>,
    val repository: WorkoutRepository,
    val clusterRepository: WorkoutClusterRepository,
    val isPlayServiceAvailable: Boolean,
    val lapStartMarkerTitle: String,
    val lapEndMarkerTitle: String,
    val openFullscreenMap: () -> Unit,
    val effectiveOnChangeCluster: () -> Unit,
    val zoneModes: TrackOnMapZoneModeStates,
    val dialogStates: TrackOnMapDialogStates
) {
    fun openTabsConfig(tabId: String?) {
        dialogStates.tabsConfigInitialTabIdState.value = tabId
        dialogStates.showTabsConfigSheetState.value = true
    }

    fun openCreateLapSheet(splitIndex: Int?) {
        dialogStates.candidateSplitIndexState.value = splitIndex
        dialogStates.showCreateLapSheetState.value = true
    }

    fun openMoveBoundarySheet(lapNr: Long) {
        dialogStates.moveBoundaryLapNrState.longValue = lapNr
        dialogStates.showMoveBoundarySheetState.value = true
    }

    fun selectLapForEditing(lap: LapData) {
        dialogStates.activeEditingLapState.value = lap
        dialogStates.selectedLapNrState.value = lap.lapNr
    }
}

private data class TrackMapGeometryState(
    val filteredTracks: List<MapTrack>,
    val hasGpsTrack: Boolean,
    val splitChartData: LapSplitChartData?,
    val activeScrubPath: List<PathPoint>?,
    val lapSegment: List<LatLng>
)

internal class TrackOnMapCallbacks(
    val onToggleChartVisibility: (TelemetryChartKind) -> Unit,
    val onChartOrderChange: (List<TelemetryChartKind>) -> Unit,
    val onResetChartOrder: () -> Unit,
    val onToggleMmpDensityHeatmap: (Boolean) -> Unit,
    val onUpdateFtp: (Int) -> Unit,
    val onUpdatePowerThresholds: (Int, Int?) -> Unit,
    val onUpdateHrZones: (Int, Int) -> Unit
)

@Composable
internal fun rememberTrackOnMapScreenBundle(
    workoutData: WorkoutData,
    tracks: List<MapTrack>,
    enabledTrackTypes: Set<TrackType>,
    telemetryPath: List<PathPoint>,
    hrvTelemetryPath: List<PathPoint>,
    showMap: Boolean,
    detailPreferences: WorkoutDetailPreferences?,
    tabsConfig: List<WorkoutDetailTabConfig>?,
    hrZoneDistribution: ZoneDistributionData?,
    powerZoneDistribution: ZoneDistributionData?,
    gradeZoneDistribution: ZoneDistributionData?,
    workoutMmpSnapshot: WorkoutMmpBenchmarkQueries.Snapshot?,
    activityCarriageTimeline: ActivityCarriageTimeline?,
    pauses: List<WorkoutPause>?,
    photos: List<WorkoutPhotoEntry>?,
    initialAutoShareSnapshot: Boolean,
    onChangeCluster: (() -> Unit)?,
    onUpdateFtp: ((Int) -> Unit)?,
    onUpdatePowerThresholds: ((Int, Int?) -> Unit)?,
    onUpdateHrZones: ((Int, Int) -> Unit)?
): TrackOnMapScreenBundle {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val prefs = rememberTrackOnMapPreferencesState(context, detailPreferences, tabsConfig)
    val pauseState = rememberPauseLayerUiState(
        workoutData, pauses, prefs.preferenceManager, initialAutoShareSnapshot, coroutineScope
    )
    val uiState = rememberTrackOnMapUiState(
        workoutData = workoutData, tracks = tracks, enabledTrackTypes = enabledTrackTypes,
        telemetryPath = telemetryPath, hrvTelemetryPath = hrvTelemetryPath, showMap = showMap,
        activeDetailPrefs = prefs.activeDetailPrefs, activeTabsConfig = prefs.activeTabsConfig,
        tuningConfig = prefs.tuningConfig, hrZoneDistribution = hrZoneDistribution,
        powerZoneDistribution = powerZoneDistribution, gradeZoneDistribution = gradeZoneDistribution,
        workoutMmpSnapshot = workoutMmpSnapshot, activityCarriageTimeline = activityCarriageTimeline,
        hasPauses = pauseState.loadedPauses.isNotEmpty(), onChangeCluster = onChangeCluster
    )
    val photoState = rememberPhotoLayerUiState(
        workoutData, photos, uiState.repository, prefs.preferenceManager, coroutineScope
    )
    val callbacks = rememberTrackOnMapCallbacks(
        context, coroutineScope, prefs.preferenceManager, prefs.settingsDataStore,
        workoutData, prefs.persistedHiddenCharts, onUpdateFtp, onUpdatePowerThresholds, onUpdateHrZones
    )
    val sessionThemeState = rememberSaveable(workoutData.id) { mutableStateOf<OfflineMapRenderTheme?>(null) }
    val resolvedDisplayTheme = rememberResolvedOfflineRenderTheme(
        sportTypeId = workoutData.sportId,
        bSportType = workoutData.bSportType,
        sessionOverride = sessionThemeState.value
    )
    return TrackOnMapScreenBundle(
        coroutineScope, prefs, pauseState, photoState, uiState, callbacks, sessionThemeState, resolvedDisplayTheme
    )
}

@Composable
private fun rememberTrackOnMapPreferencesState(
    context: Context,
    detailPreferences: WorkoutDetailPreferences?,
    tabsConfig: List<WorkoutDetailTabConfig>?
): TrackOnMapPreferencesState {
    val preferenceManager = remember { MyPreferenceManager.getInstance(context.applicationContext) }
    val settingsDataStore = remember { SettingsDataStore.getInstance(context) }
    val tuningDataStore = remember { TuningPreferencesDataStore.getInstance(context) }
    val tuningConfig by tuningDataStore.tuningConfigFlow.collectAsState(initial = TuningConfig())
    val persistedMmpDensityEnabled by settingsDataStore.mmpDensityHeatmapEnabledFlow.collectAsState(initial = true)
    // Rule 82: Collect persisted PR window with initial = null so async emission hydrates cleanly
    // without a Frame-0 latch.
    val persistedMmpPrWindow by settingsDataStore.mmpPrReferenceWindowFlow.collectAsState(initial = null)
    val persistedDetailPrefs by preferenceManager.workoutDetailPreferencesFlow.collectAsState(
        initial = WorkoutDetailPreferences()
    )
    val persistedTabsConfig by preferenceManager.workoutDetailTabsOrderFlow.collectAsState(initial = null)
    val persistedHiddenCharts by preferenceManager.hiddenTelemetryChartsFlow.collectAsState(initial = emptySet())
    val persistedChartOrder by preferenceManager.telemetryChartOrderFlow.collectAsState(
        initial = DEFAULT_TELEMETRY_CHART_ORDER
    )
    return TrackOnMapPreferencesState(
        preferenceManager = preferenceManager,
        settingsDataStore = settingsDataStore,
        tuningConfig = tuningConfig,
        persistedMmpDensityEnabled = persistedMmpDensityEnabled,
        defaultMmpReferenceMode = persistedMmpPrWindow?.let(MmpReferenceMode::fromPrReferenceWindow),
        activeDetailPrefs = detailPreferences ?: persistedDetailPrefs,
        activeTabsConfig = tabsConfig ?: persistedTabsConfig ?: WorkoutDetailTabConfig.DEFAULT_TABS,
        isTabsConfigReady = tabsConfig != null || persistedTabsConfig != null,
        persistedHiddenCharts = persistedHiddenCharts,
        persistedChartOrder = persistedChartOrder
    )
}

@Composable
private fun rememberTrackOnMapDialogStates(
    workoutData: WorkoutData,
    clusterRepository: WorkoutClusterRepository,
    effectiveWorkoutData: WorkoutData,
    clusterOverrideState: MutableState<Pair<Long, String?>?>
): TrackOnMapDialogStates {
    val showClusterSelectionDialogState = rememberSaveable { mutableStateOf(false) }
    var clusterCandidates by remember { mutableStateOf<List<Pair<WorkoutCluster, Double>>>(emptyList()) }
    LaunchedEffect(showClusterSelectionDialogState.value, effectiveWorkoutData) {
        if (showClusterSelectionDialogState.value) {
            clusterCandidates = withContext(Dispatchers.IO) {
                clusterRepository.getCandidateClustersForWorkout(effectiveWorkoutData)
            }
        }
    }
    return TrackOnMapDialogStates(
        showFullscreenMapState = rememberSaveable(workoutData.id) { mutableStateOf(false) },
        sharedScrubDistanceState = rememberSaveable(workoutData.id) { mutableStateOf<Double?>(null) },
        fullscreenScrubDistanceState = rememberSaveable(workoutData.id) { mutableStateOf<Double?>(null) },
        selectedLapNrState = rememberSaveable { mutableStateOf<Long?>(null) },
        showTabsConfigSheetState = rememberSaveable { mutableStateOf(false) },
        tabsConfigInitialTabIdState = rememberSaveable { mutableStateOf<String?>(null) },
        showClusterSelectionDialogState = showClusterSelectionDialogState,
        clusterCandidates = clusterCandidates,
        clusterOverrideState = clusterOverrideState,
        showCreateLapSheetState = rememberSaveable { mutableStateOf(false) },
        showMoveBoundarySheetState = rememberSaveable { mutableStateOf(false) },
        moveBoundaryLapNrState = rememberSaveable { mutableLongStateOf(1L) },
        candidateSplitIndexState = rememberSaveable { mutableStateOf<Int?>(null) },
        activeEditingLapState = remember { mutableStateOf<LapData?>(null) }
    )
}

@Composable
private fun rememberTrackOnMapZoneModeStates(
    defaultMode: ZoneCardDisplayMode
): TrackOnMapZoneModeStates {
    val hrState = rememberSaveable(defaultMode) { mutableStateOf<ZoneCardDisplayMode?>(null) }
    val powerState = rememberSaveable(defaultMode) { mutableStateOf<ZoneCardDisplayMode?>(null) }
    val gradeState = rememberSaveable(defaultMode) { mutableStateOf<ZoneCardDisplayMode?>(null) }
    return TrackOnMapZoneModeStates(
        hrZoneDisplayModeState = hrState,
        powerZoneDisplayModeState = powerState,
        gradeZoneDisplayModeState = gradeState,
        activeHrDisplayMode = hrState.value ?: defaultMode,
        activePowerDisplayMode = powerState.value ?: defaultMode,
        activeGradeDisplayMode = gradeState.value ?: defaultMode
    )
}

@Composable
private fun rememberTrackOnMapUiState(
    workoutData: WorkoutData,
    tracks: List<MapTrack>,
    enabledTrackTypes: Set<TrackType>,
    telemetryPath: List<PathPoint>,
    hrvTelemetryPath: List<PathPoint>,
    showMap: Boolean,
    activeDetailPrefs: WorkoutDetailPreferences,
    activeTabsConfig: List<WorkoutDetailTabConfig>,
    tuningConfig: TuningConfig,
    hrZoneDistribution: ZoneDistributionData?,
    powerZoneDistribution: ZoneDistributionData?,
    gradeZoneDistribution: ZoneDistributionData?,
    workoutMmpSnapshot: WorkoutMmpBenchmarkQueries.Snapshot?,
    activityCarriageTimeline: ActivityCarriageTimeline?,
    hasPauses: Boolean,
    onChangeCluster: (() -> Unit)?
): TrackOnMapUiState {
    val context = LocalContext.current
    val repository = remember(context) { WorkoutRepository.getInstance(context.applicationContext as Application) }
    val clusterRepository = remember(context) { WorkoutClusterRepository.getInstance(context.applicationContext) }
    val clusterOverrideState = remember(workoutData.id, workoutData.clusterId, workoutData.clusterName) {
        mutableStateOf<Pair<Long, String?>?>(null)
    }
    val effectiveWorkoutData = remember(workoutData, clusterOverrideState.value) {
        clusterOverrideState.value?.let { (cid, cname) ->
            workoutData.copy(clusterId = cid, clusterName = cname)
        } ?: workoutData
    }
    val dialogStates = rememberTrackOnMapDialogStates(
        workoutData, clusterRepository, effectiveWorkoutData, clusterOverrideState
    )
    val zoneModes = rememberTrackOnMapZoneModeStates(activeDetailPrefs.zoneCardDisplayMode)
    val mapGeometry = rememberTrackMapGeometryState(
        workoutData, tracks, enabledTrackTypes, telemetryPath, dialogStates.selectedLapNrState.value
    )
    val sectionAvailability = rememberWorkoutSectionAvailability(
        workoutData, showMap, mapGeometry.hasGpsTrack, mapGeometry.activeScrubPath, hrvTelemetryPath,
        tuningConfig, hrZoneDistribution, powerZoneDistribution, gradeZoneDistribution,
        workoutMmpSnapshot, activityCarriageTimeline, hasPauses
    )
    val visibleTabs = remember(activeTabsConfig, sectionAvailability, activeDetailPrefs) {
        WorkoutDetailTabConfig.filterVisibleWorkoutDetailTabs(
            tabs = WorkoutDetailTabConfig.validateConfigs(activeTabsConfig),
            availability = sectionAvailability,
            detailPreferences = activeDetailPrefs
        )
    }
    return TrackOnMapUiState(
        effectiveWorkoutData = effectiveWorkoutData, filteredTracks = mapGeometry.filteredTracks,
        hasGpsTrack = mapGeometry.hasGpsTrack, splitChartData = mapGeometry.splitChartData,
        activeScrubPath = mapGeometry.activeScrubPath, lapSegment = mapGeometry.lapSegment,
        hasAltitudeData = workoutData.minAltitude != null ||
            (mapGeometry.activeScrubPath?.any { it.altitude != null } == true),
        sectionAvailability = sectionAvailability, visibleTabs = visibleTabs,
        repository = repository, clusterRepository = clusterRepository,
        isPlayServiceAvailable = rememberGoogleMapsReadinessState() != MapsReadinessState.UNAVAILABLE,
        lapStartMarkerTitle = stringResource(R.string.marker_lap_start),
        lapEndMarkerTitle = stringResource(R.string.marker_lap_end),
        openFullscreenMap = {
            dialogStates.fullscreenScrubDistanceState.value = dialogStates.sharedScrubDistanceState.value
            dialogStates.showFullscreenMapState.value = true
        },
        effectiveOnChangeCluster = onChangeCluster ?: { dialogStates.showClusterSelectionDialogState.value = true },
        zoneModes = zoneModes, dialogStates = dialogStates
    )
}

@Composable
private fun rememberTrackMapGeometryState(
    workoutData: WorkoutData,
    tracks: List<MapTrack>,
    enabledTrackTypes: Set<TrackType>,
    telemetryPath: List<PathPoint>,
    selectedLapNr: Long?
): TrackMapGeometryState {
    val filteredTracks = remember(tracks, enabledTrackTypes) { tracks.filter { it.type in enabledTrackTypes } }
    val hasGpsTrack = remember(tracks) {
        tracks.any { track ->
            track.path.isNotEmpty() && track.latLngs.any { it.latitude != 0.0 || it.longitude != 0.0 }
        }
    }
    val formatters = LocalMetricFormatter.current
    val splitChartData = remember(workoutData.laps, workoutData.bSportType, formatters) {
        LapSplitCalculator.calculateSplitData(
            laps = workoutData.laps,
            bSportType = workoutData.bSportType,
            paceFormatter = { formatters.pace.format_with_units(it) },
            speedFormatter = { formatters.speed.format_with_units(it) }
        )
    }
    val bestTrack = remember(tracks) { tracks.find { it.type == TrackType.BEST } ?: tracks.firstOrNull() }
    val allPoints = remember(bestTrack) { bestTrack?.latLngs ?: emptyList() }
    val allDistances = remember(bestTrack) { bestTrack?.path?.map { it.distance } ?: emptyList() }
    val activeScrubPath = remember(hasGpsTrack, bestTrack, tracks, telemetryPath) {
        if (hasGpsTrack) {
            bestTrack?.path ?: tracks.firstOrNull()?.path
        } else {
            telemetryPath.ifEmpty { tracks.firstOrNull { it.path.isNotEmpty() }?.path }
        }
    }
    val (startDistM, endDistM) = remember(workoutData.laps, selectedLapNr) {
        if (selectedLapNr != null) {
            LapSegmentUtils.calculateLapDistanceRange(workoutData.laps, selectedLapNr)
        } else {
            0.0 to 0.0
        }
    }
    val lapSegment = remember(allPoints, allDistances, startDistM, endDistM, selectedLapNr) {
        if (selectedLapNr != null && allPoints.isNotEmpty() && allDistances.isNotEmpty()) {
            LapSegmentUtils.sliceLapSegment(allPoints, allDistances, startDistM, endDistM)
        } else {
            emptyList()
        }
    }
    return TrackMapGeometryState(filteredTracks, hasGpsTrack, splitChartData, activeScrubPath, lapSegment)
}

@Composable
private fun rememberWorkoutSectionAvailability(
    workoutData: WorkoutData,
    showMap: Boolean,
    hasGpsTrack: Boolean,
    activeScrubPath: List<PathPoint>?,
    hrvTelemetryPath: List<PathPoint>,
    tuningConfig: TuningConfig,
    hrZoneDistribution: ZoneDistributionData?,
    powerZoneDistribution: ZoneDistributionData?,
    gradeZoneDistribution: ZoneDistributionData?,
    workoutMmpSnapshot: WorkoutMmpBenchmarkQueries.Snapshot?,
    activityCarriageTimeline: ActivityCarriageTimeline?,
    hasPauses: Boolean
): WorkoutDetailSectionAvailability {
    val hasTracklessAltitude = !hasGpsTrack && (activeScrubPath?.any { it.altitude != null } == true)
    val hasAltitudeData = workoutData.minAltitude != null || (activeScrubPath?.any { it.altitude != null } == true)
    val hasTelemetrySeries = remember(activeScrubPath, tuningConfig) {
        hasAnyTelemetryChartSeries(activeScrubPath, tuningConfig)
    }
    val hasZonesData = hrZoneDistribution != null || powerZoneDistribution != null
    val hasGradeDistribution = gradeZoneDistribution != null
    val hasPowerCurve = workoutMmpSnapshot?.hasSessionPeaks == true
    val hasHrvData = remember(hrvTelemetryPath, activeScrubPath) {
        TelemetryMetricUtils.hasHrvData(hrvTelemetryPath) || TelemetryMetricUtils.hasHrvData(activeScrubPath)
    }
    val hasLapsData = workoutData.laps.isNotEmpty()
    val hasActivityCarriageBar = activityCarriageTimeline != null && activityCarriageTimeline.segments.isNotEmpty()
    val hasRunningDynamics = remember(workoutData, activeScrubPath, tuningConfig) {
        RunningDynamicsSummary.resolveEffective(workoutData, activeScrubPath)
            ?.filterVisible(tuningConfig) != null
    }
    return remember(
        workoutData, showMap, hasGpsTrack, hasTracklessAltitude, hasAltitudeData,
        hasTelemetrySeries, hasZonesData, hasGradeDistribution, hasPowerCurve,
        hasHrvData, hasLapsData, hasActivityCarriageBar, hasPauses, tuningConfig, hasRunningDynamics
    ) {
        WorkoutDetailSectionAvailability.fromWorkoutState(
            workoutData = workoutData, showMap = showMap, hasGpsTrack = hasGpsTrack,
            hasTracklessAltitude = hasTracklessAltitude, hasAltitudeData = hasAltitudeData,
            hasTelemetrySeries = hasTelemetrySeries, hasZonesData = hasZonesData,
            hasLapsData = hasLapsData, hasGradeDistribution = hasGradeDistribution,
            hasPowerCurve = hasPowerCurve, hasHrvData = hasHrvData,
            hasActivityCarriageBar = hasActivityCarriageBar, hasPauses = hasPauses,
            tuningConfig = tuningConfig, hasRunningDynamics = hasRunningDynamics
        )
    }
}

@Composable
private fun rememberTrackOnMapCallbacks(
    context: Context,
    coroutineScope: CoroutineScope,
    preferenceManager: MyPreferenceManager,
    settingsDataStore: SettingsDataStore,
    workoutData: WorkoutData,
    persistedHiddenCharts: Set<TelemetryChartKind>,
    onUpdateFtp: ((Int) -> Unit)?,
    onUpdatePowerThresholds: ((Int, Int?) -> Unit)?,
    onUpdateHrZones: ((Int, Int) -> Unit)?
): TrackOnMapCallbacks {
    val effectiveOnUpdateFtp: (Int) -> Unit = onUpdateFtp ?: { newFtp ->
        coroutineScope.launch(Dispatchers.IO) { persistFallbackPowerThresholds(context, newFtp, null) }
    }
    val effectiveOnUpdatePowerThresholds: (Int, Int?) -> Unit = onUpdatePowerThresholds ?: { newFtp, lt1Watts ->
        if (onUpdateFtp != null && lt1Watts == null) {
            onUpdateFtp(newFtp)
        } else {
            coroutineScope.launch(Dispatchers.IO) { persistFallbackPowerThresholds(context, newFtp, lt1Watts) }
        }
    }
    val effectiveOnUpdateHrZones: (Int, Int) -> Unit = onUpdateHrZones ?: { newHrvt1, newHrvt2 ->
        coroutineScope.launch(Dispatchers.IO) {
            persistFallbackHrZones(context, workoutData.bSportType, newHrvt1, newHrvt2)
        }
    }
    return TrackOnMapCallbacks(
        onToggleChartVisibility = { chartKind ->
            val nextVisible = chartKind in persistedHiddenCharts
            coroutineScope.launch { preferenceManager.setTelemetryChartVisible(chartKind, nextVisible) }
        },
        onChartOrderChange = { updatedOrder ->
            coroutineScope.launch { preferenceManager.setTelemetryChartOrder(updatedOrder) }
        },
        onResetChartOrder = { coroutineScope.launch { preferenceManager.resetTelemetryChartOrder() } },
        onToggleMmpDensityHeatmap = { enabled ->
            coroutineScope.launch { settingsDataStore.setMmpDensityHeatmapEnabled(enabled) }
        },
        onUpdateFtp = effectiveOnUpdateFtp,
        onUpdatePowerThresholds = effectiveOnUpdatePowerThresholds,
        onUpdateHrZones = effectiveOnUpdateHrZones
    )
}
