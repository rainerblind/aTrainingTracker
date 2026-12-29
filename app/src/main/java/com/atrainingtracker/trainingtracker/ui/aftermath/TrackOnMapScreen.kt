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

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.aftermath.splits.LapSplitCalculator
import com.atrainingtracker.trainingtracker.ui.aftermath.splits.LapSplitChartData
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvDurabilityResult
import com.google.android.gms.maps.model.LatLng
import com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.map.*
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapDropdownSourceBlock
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapRenderTheme
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberResolvedOfflineRenderTheme
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.firstOrNull
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import android.app.Application
import android.content.Context
import android.util.Log
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.atrainingtracker.trainingtracker.util.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.database.WorkoutMmpBenchmarkQueries
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPause
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.ui.map.rememberWorkoutDetailPauses
import com.atrainingtracker.trainingtracker.ui.clusters.WorkoutClusterSelectionDialog
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteMetricsRepository
import com.atrainingtracker.trainingtracker.zones.HrvSessionThreshold
import com.atrainingtracker.trainingtracker.zones.ZoneCalculationMath
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.CreateLapOnMapSheet
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.LapEditBottomSheet
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.MoveLapBoundaryOnMapSheet
import com.atrainingtracker.trainingtracker.ui.map.MapsReadinessState
import com.atrainingtracker.trainingtracker.ui.map.rememberGoogleMapsReadinessState

private const val FALLBACK_HR_MAX_BUFFER_BPM = 10

@Composable
fun TrackOnMapScreen(
    workoutData: WorkoutData,
    modifier: Modifier = Modifier,
    tracks: List<MapTrack> = emptyList(),
    availableTrackTypes: Set<TrackType> = setOf(TrackType.BEST),
    segments: List<MapSegment> = emptyList(),
    routes: List<MapRoute> = emptyList(),
    markers: List<LocationMarker> = emptyList(),
    climbs: List<Climb> = emptyList(),
    knownLocations: List<KnownLocationItem> = emptyList(),
    enabledTrackTypes: Set<TrackType> = setOf(TrackType.BEST),
    onToggleTrackType: (TrackType) -> Unit = {},
    showTechnicalTracks: Boolean = false,
    useStatusBarsPadding: Boolean = true,
    showMap: Boolean = true,
    onClusterClick: ((Long) -> Unit)? = null,
    onEditWorkout: ((Long) -> Unit)? = null,
    onChangeCluster: (() -> Unit)? = null,
    headerActions: @Composable RowScope.() -> Unit = {},
    hrZoneDistribution: ZoneDistributionData? = null,
    powerZoneDistribution: ZoneDistributionData? = null,
    gradeZoneDistribution: ZoneDistributionData? = null,
    hrZoneThresholds: HeartRateZoneThresholds? = null,
    powerZoneThresholds: PowerZoneThresholds? = null,
    telemetryPath: List<PathPoint> = emptyList(),
    hrvTelemetryPath: List<PathPoint> = emptyList(),
    hrvDurabilityResult: HrvDurabilityResult? = null,
    detailPreferences: WorkoutDetailPreferences? = null,
    tabsConfig: List<WorkoutDetailTabConfig>? = null,
    onSaveTabsConfig: ((List<WorkoutDetailTabConfig>) -> Unit)? = null,
    onUpdateFtp: ((Int) -> Unit)? = null,
    onUpdatePowerThresholds: ((Int, Int?) -> Unit)? = null,
    onUpdateHrZones: ((Int, Int) -> Unit)? = null,
    recentSessions: List<HrvSessionThreshold> = emptyList(),
    isSmoothedStream: Boolean = false,
    initialAutoShareSnapshot: Boolean = false,
    onSnapshotComplete: (() -> Unit)? = null,
    multiSensorOverlays: Map<TelemetryMetricType, List<TelemetrySourceSeries>> = emptyMap(),
    activityCarriageTimeline: ActivityCarriageTimeline? = null,
    workoutMmpSnapshot: WorkoutMmpBenchmarkQueries.Snapshot? = null,
    athleteWeightKg: Double? = null,
    onToggleExcludeFromPrs: ((Long, Boolean) -> Unit)? = null,
    onDismissSoftPowerAnomaly: ((Long) -> Unit)? = null,
    initialSection: WorkoutDetailSectionType? = null, isAftermathLoading: Boolean = false,
    pauses: List<WorkoutPause>? = null, photos: List<WorkoutPhotoEntry>? = null
) {
    val b = rememberTrackOnMapScreenBundle(
        workoutData, tracks, enabledTrackTypes, telemetryPath, hrvTelemetryPath, showMap, detailPreferences, tabsConfig,
        hrZoneDistribution, powerZoneDistribution, gradeZoneDistribution, workoutMmpSnapshot,
        activityCarriageTimeline, pauses, photos, initialAutoShareSnapshot,
        onChangeCluster, onUpdateFtp, onUpdatePowerThresholds, onUpdateHrZones
    )
    val p = b.prefs; val ui = b.uiState; val ps = b.pauseState; val cb = b.callbacks; val ds = ui.dialogStates
    val canInteractWithMap = showMap && ui.hasGpsTrack && !initialAutoShareSnapshot
    WorkoutDetailTabbedContent(
        workoutData = ui.effectiveWorkoutData, tabs = ui.visibleTabs, availability = ui.sectionAvailability,
        detailPreferences = p.activeDetailPrefs, tuningConfig = p.tuningConfig,
        activeScrubPath = ui.activeScrubPath, hrvTelemetryPath = hrvTelemetryPath,
        hrvDurabilityResult = hrvDurabilityResult, hasAltitudeData = ui.hasAltitudeData,
        splitChartData = ui.splitChartData, selectedLapNr = ds.selectedLapNrState.value,
        onSelectLapNr = { ds.selectedLapNrState.value = it }, hrZoneDistribution = hrZoneDistribution,
        powerZoneDistribution = powerZoneDistribution, gradeZoneDistribution = gradeZoneDistribution,
        effectiveHrZoneDisplayMode = ui.zoneModes.activeHrDisplayMode,
        effectivePowerZoneDisplayMode = ui.zoneModes.activePowerDisplayMode,
        effectiveGradeZoneDisplayMode = ui.zoneModes.activeGradeDisplayMode,
        onHrZoneDisplayModeChange = { ui.zoneModes.hrZoneDisplayModeState.value = it },
        onPowerZoneDisplayModeChange = { ui.zoneModes.powerZoneDisplayModeState.value = it },
        onGradeZoneDisplayModeChange = { ui.zoneModes.gradeZoneDisplayModeState.value = it },
        hrZoneThresholds = hrZoneThresholds, powerZoneThresholds = powerZoneThresholds, recentSessions = recentSessions,
        isSmoothedStream = isSmoothedStream, multiSensorOverlays = multiSensorOverlays,
        activityCarriageTimeline = activityCarriageTimeline, workoutMmpSnapshot = workoutMmpSnapshot,
        athleteWeightKg = athleteWeightKg, showMmpDensityHeatmap = p.persistedMmpDensityEnabled,
        renderThemeOverride = b.sessionRenderThemeOverrideState.value,
        onShowMmpDensityHeatmapChange = cb.onToggleMmpDensityHeatmap,
        defaultMmpReferenceMode = p.defaultMmpReferenceMode, pauses = ps.loadedPauses,
        onExcludedFromPrsChange = onToggleExcludeFromPrs?.let { fn -> { ex -> fn(workoutData.id, ex) } },
        onDismissSoftPowerAnomaly = onDismissSoftPowerAnomaly?.let { fn -> { fn(workoutData.id) } },
        photosOverride = b.photoState.loadedPhotos, onPhotosRefreshRequested = b.photoState.onRefreshPhotos,
        initialSection = initialSection, isTabsConfigReady = p.isTabsConfigReady,
        isSectionDataLoading = isAftermathLoading, externalScrubDistance = ds.sharedScrubDistanceState.value,
        onScrubDistanceChange = { ds.sharedScrubDistanceState.value = it },
        hiddenCharts = p.persistedHiddenCharts, onToggleChartVisibility = cb.onToggleChartVisibility,
        chartOrder = p.persistedChartOrder, onChartOrderChange = cb.onChartOrderChange,
        onResetChartOrder = cb.onResetChartOrder, onUpdateFtp = cb.onUpdateFtp,
        onUpdatePowerThresholds = cb.onUpdatePowerThresholds, onUpdateHrZones = cb.onUpdateHrZones,
        useStatusBarsPadding = useStatusBarsPadding, onClusterClick = onClusterClick, onEditWorkout = onEditWorkout,
        onChangeCluster = ui.effectiveOnChangeCluster, headerActions = headerActions,
        onOpenTabsConfig = { ui.openTabsConfig(null) }, onOpenTabsConfigForTab = { ui.openTabsConfig(it) },
        initialAutoShareSnapshot = initialAutoShareSnapshot, onSnapshotComplete = onSnapshotComplete,
        mapContent = { renderWorkoutTrackMapContent(ui.filteredTracks, segments, routes, markers, ui, ps) },
        mapOverlay = { WorkoutMapPauseOverlay(ps, initialAutoShareSnapshot, Alignment.BottomCenter) },
        mapTopEndActions = { WorkoutMapTopEndActions(canInteractWithMap, initialAutoShareSnapshot, showTechnicalTracks,
            availableTrackTypes, enabledTrackTypes, onToggleTrackType, ps, ui.openFullscreenMap,
            b.resolvedDisplayTheme) { b.sessionRenderThemeOverrideState.value = it } },
        onMapClick = buildWorkoutMapClickHandler(canInteractWithMap, ps, ui.openFullscreenMap),
        onSplitLapClick = { ui.openCreateLapSheet(null) }, onMoveBoundaryClick = { ui.openMoveBoundarySheet(it) },
        onCreateLapClick = { d -> ui.openCreateLapSheet(findSplitIndex(ui.activeScrubPath, d)) },
        onLapClick = { ui.selectLapForEditing(it) }, modifier = modifier
    )
    TrackOnMapModalHost(workoutData, b, onSaveTabsConfig, tracks, availableTrackTypes, enabledTrackTypes,
        onToggleTrackType, showTechnicalTracks, segments, routes, markers, hrZoneThresholds,
        powerZoneThresholds, hrZoneDistribution, powerZoneDistribution, showMap)
}

private data class TrackOnMapScreenBundle(
    val coroutineScope: CoroutineScope,
    val prefs: TrackOnMapPreferencesState,
    val pauseState: PauseLayerUiState,
    val photoState: PhotoLayerUiState,
    val uiState: TrackOnMapUiState,
    val callbacks: TrackOnMapCallbacks,
    val sessionRenderThemeOverrideState: MutableState<OfflineMapRenderTheme?>,
    val resolvedDisplayTheme: OfflineMapRenderTheme?
)

@Composable
private fun rememberTrackOnMapScreenBundle(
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
        activeDetailPrefs = prefs.activeDetailPrefs,
        activeTabsConfig = prefs.activeTabsConfig, tuningConfig = prefs.tuningConfig,
        hrZoneDistribution = hrZoneDistribution, powerZoneDistribution = powerZoneDistribution,
        gradeZoneDistribution = gradeZoneDistribution, workoutMmpSnapshot = workoutMmpSnapshot,
        activityCarriageTimeline = activityCarriageTimeline,
        hasPauses = pauseState.loadedPauses.isNotEmpty(), onChangeCluster = onChangeCluster
    )
    val photoState = rememberPhotoLayerUiState(
        workoutData = workoutData,
        overridePhotos = photos,
        repository = uiState.repository,
        preferenceManager = prefs.preferenceManager,
        coroutineScope = coroutineScope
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

private data class TrackOnMapPreferencesState(
    val preferenceManager: MyPreferenceManager,
    val settingsDataStore: SettingsDataStore,
    val tuningConfig: TuningConfig,
    val persistedMmpDensityEnabled: Boolean,
    val defaultMmpReferenceMode: com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.MmpReferenceMode?,
    val activeDetailPrefs: WorkoutDetailPreferences,
    val activeTabsConfig: List<WorkoutDetailTabConfig>,
    val isTabsConfigReady: Boolean,
    val persistedHiddenCharts: Set<TelemetryChartKind>,
    val persistedChartOrder: List<TelemetryChartKind>
)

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
        defaultMmpReferenceMode = persistedMmpPrWindow?.let {
            com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.MmpReferenceMode.fromPrReferenceWindow(it)
        },
        activeDetailPrefs = detailPreferences ?: persistedDetailPrefs,
        activeTabsConfig = tabsConfig ?: persistedTabsConfig ?: WorkoutDetailTabConfig.DEFAULT_TABS,
        isTabsConfigReady = tabsConfig != null || persistedTabsConfig != null,
        persistedHiddenCharts = persistedHiddenCharts,
        persistedChartOrder = persistedChartOrder
    )
}

private data class PauseLayerUiState(
    val loadedPauses: List<WorkoutPause>,
    val mappablePauses: List<WorkoutPause>,
    val hasMappablePauses: Boolean,
    val showPausesLayer: Boolean,
    val selectedPause: WorkoutPause?,
    val onSelectPause: (WorkoutPause?) -> Unit,
    val onTogglePausesLayer: () -> Unit
)

@Composable
private fun rememberPauseLayerUiState(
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

private data class PhotoLayerUiState(
    val loadedPhotos: List<WorkoutPhotoEntry>,
    val showPhotosLayer: Boolean,
    val onTogglePhotosLayer: () -> Unit,
    val onRefreshPhotos: () -> Unit,
    val onDeletePhoto: (WorkoutPhotoEntry) -> Unit,
    val activeSharePhoto: WorkoutPhotoEntry?,
    val onSelectSharePhoto: (WorkoutPhotoEntry?) -> Unit
)

@Composable
private fun rememberPhotoLayerUiState(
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
                withContext(Dispatchers.IO) {
                    repository.deleteWorkoutPhoto(deleted.id)
                }
                photosRefreshTick++
            }
        },
        activeSharePhoto = activeSharePhoto,
        onSelectSharePhoto = { activeSharePhoto = it }
    )
}

private data class TrackOnMapZoneModeStates(
    val hrZoneDisplayModeState: MutableState<ZoneCardDisplayMode?>,
    val powerZoneDisplayModeState: MutableState<ZoneCardDisplayMode?>,
    val gradeZoneDisplayModeState: MutableState<ZoneCardDisplayMode?>,
    val activeHrDisplayMode: ZoneCardDisplayMode,
    val activePowerDisplayMode: ZoneCardDisplayMode,
    val activeGradeDisplayMode: ZoneCardDisplayMode
)

private data class TrackOnMapDialogStates(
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

private data class TrackOnMapUiState(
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
        workoutData = workoutData,
        clusterRepository = clusterRepository,
        effectiveWorkoutData = effectiveWorkoutData,
        clusterOverrideState = clusterOverrideState
    )
    val zoneModes = rememberTrackOnMapZoneModeStates(activeDetailPrefs.zoneCardDisplayMode)
    val mapGeometry = rememberTrackMapGeometryState(
        workoutData, tracks, enabledTrackTypes, telemetryPath, dialogStates.selectedLapNrState.value
    )
    val sectionAvailability = rememberWorkoutSectionAvailability(
        workoutData, showMap, mapGeometry.hasGpsTrack, mapGeometry.activeScrubPath, hrvTelemetryPath, tuningConfig,
        hrZoneDistribution, powerZoneDistribution, gradeZoneDistribution,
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
        effectiveWorkoutData = effectiveWorkoutData,
        filteredTracks = mapGeometry.filteredTracks,
        hasGpsTrack = mapGeometry.hasGpsTrack,
        splitChartData = mapGeometry.splitChartData,
        activeScrubPath = mapGeometry.activeScrubPath,
        lapSegment = mapGeometry.lapSegment,
        hasAltitudeData = workoutData.minAltitude != null ||
            (mapGeometry.activeScrubPath?.any { it.altitude != null } == true),
        sectionAvailability = sectionAvailability,
        visibleTabs = visibleTabs,
        repository = repository,
        clusterRepository = clusterRepository,
        isPlayServiceAvailable = rememberGoogleMapsReadinessState() != MapsReadinessState.UNAVAILABLE,
        lapStartMarkerTitle = stringResource(R.string.marker_lap_start),
        lapEndMarkerTitle = stringResource(R.string.marker_lap_end),
        openFullscreenMap = {
            dialogStates.fullscreenScrubDistanceState.value = dialogStates.sharedScrubDistanceState.value
            dialogStates.showFullscreenMapState.value = true
        },
        effectiveOnChangeCluster = onChangeCluster ?: { dialogStates.showClusterSelectionDialogState.value = true },
        zoneModes = zoneModes,
        dialogStates = dialogStates
    )
}

private data class TrackMapGeometryState(
    val filteredTracks: List<MapTrack>,
    val hasGpsTrack: Boolean,
    val splitChartData: LapSplitChartData?,
    val activeScrubPath: List<PathPoint>?,
    val lapSegment: List<LatLng>
)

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
            workoutData = workoutData,
            showMap = showMap,
            hasGpsTrack = hasGpsTrack,
            hasTracklessAltitude = hasTracklessAltitude,
            hasAltitudeData = hasAltitudeData,
            hasTelemetrySeries = hasTelemetrySeries,
            hasZonesData = hasZonesData,
            hasLapsData = hasLapsData,
            hasGradeDistribution = hasGradeDistribution,
            hasPowerCurve = hasPowerCurve,
            hasHrvData = hasHrvData,
            hasActivityCarriageBar = hasActivityCarriageBar,
            hasPauses = hasPauses,
            tuningConfig = tuningConfig,
            hasRunningDynamics = hasRunningDynamics
        )
    }
}

private class TrackOnMapCallbacks(
    val onToggleChartVisibility: (TelemetryChartKind) -> Unit,
    val onChartOrderChange: (List<TelemetryChartKind>) -> Unit,
    val onResetChartOrder: () -> Unit,
    val onToggleMmpDensityHeatmap: (Boolean) -> Unit,
    val onUpdateFtp: (Int) -> Unit,
    val onUpdatePowerThresholds: (Int, Int?) -> Unit,
    val onUpdateHrZones: (Int, Int) -> Unit
)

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
        coroutineScope.launch(Dispatchers.IO) {
            persistFallbackPowerThresholds(context, newFtp, lt1PowerWatts = null)
        }
    }
    val effectiveOnUpdatePowerThresholds: (Int, Int?) -> Unit = onUpdatePowerThresholds ?: { newFtp, lt1Watts ->
        if (onUpdateFtp != null && lt1Watts == null) {
            onUpdateFtp(newFtp)
        } else {
            coroutineScope.launch(Dispatchers.IO) {
                persistFallbackPowerThresholds(context, newFtp, lt1Watts)
            }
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
        onResetChartOrder = {
            coroutineScope.launch { preferenceManager.resetTelemetryChartOrder() }
        },
        onToggleMmpDensityHeatmap = { enabled ->
            coroutineScope.launch { settingsDataStore.setMmpDensityHeatmapEnabled(enabled) }
        },
        onUpdateFtp = effectiveOnUpdateFtp,
        onUpdatePowerThresholds = effectiveOnUpdatePowerThresholds,
        onUpdateHrZones = effectiveOnUpdateHrZones
    )
}

private suspend fun persistFallbackPowerThresholds(context: Context, newFtp: Int, lt1PowerWatts: Int?) {
    try {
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
    } catch (e: Exception) {
        e.rethrowIfCancellation()
        Log.e("TrackOnMapScreen", "Error updating FTP in fallback", e)
    }
}

private suspend fun persistFallbackHrZones(
    context: Context,
    bSportType: BSportType,
    newHrvt1: Int,
    newHrvt2: Int
) {
    try {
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
    } catch (e: Exception) {
        e.rethrowIfCancellation()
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

private fun findSplitIndex(activeScrubPath: List<PathPoint>?, scrubDist: Double): Int? =
    activeScrubPath?.indexOfFirst { it.distance >= scrubDist }?.takeIf { it >= 0 }

private fun buildWorkoutMapClickHandler(
    canInteractWithMap: Boolean,
    pauseState: PauseLayerUiState,
    openFullscreenMap: () -> Unit
): ((LatLng) -> Unit)? {
    if (!canInteractWithMap) return null
    return { _ ->
        if (pauseState.selectedPause != null) {
            pauseState.onSelectPause(null)
        } else {
            openFullscreenMap()
        }
    }
}

@Composable
private fun BoxScope.WorkoutMapPauseOverlay(
    pauseState: PauseLayerUiState,
    initialAutoShareSnapshot: Boolean,
    alignment: Alignment
) {
    val activePause = pauseState.selectedPause
    if (activePause != null && pauseState.showPausesLayer && !initialAutoShareSnapshot) {
        WorkoutPauseCalloutCard(
            pause = activePause,
            onDismiss = { pauseState.onSelectPause(null) },
            modifier = Modifier.align(alignment).padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

internal fun filterInlineWorkoutMapMarkers(markers: List<LocationMarker>): List<LocationMarker> =
    markers.filterNot { it.isPhotoPin }

private fun MapContentScope.renderWorkoutTrackMapContent(
    tracks: List<MapTrack>,
    segments: List<MapSegment>,
    routes: List<MapRoute>,
    markers: List<LocationMarker>,
    uiState: TrackOnMapUiState,
    pauseState: PauseLayerUiState
) {
    tracks(tracks)
    contextualPaths(segments)
    contextualPaths(routes)
    // Inline Workout Detail map stays clean of photo markers (REQ-MAP-079.1 / ATT-9905).
    val inlineMarkers = filterInlineWorkoutMapMarkers(markers)
    if (uiState.lapSegment.isNotEmpty()) {
        val lapMarkers = buildList {
            uiState.lapSegment.firstOrNull()?.let { startPoint ->
                add(
                    LocationMarker(
                        position = startPoint,
                        iconResId = R.drawable.control_start,
                        title = uiState.lapStartMarkerTitle
                    )
                )
            }
            uiState.lapSegment.lastOrNull()?.let { endPoint ->
                add(
                    LocationMarker(
                        position = endPoint,
                        iconResId = R.drawable.control_stop,
                        title = uiState.lapEndMarkerTitle
                    )
                )
            }
        }
        markers(inlineMarkers + lapMarkers)
        lapHighlight(uiState.lapSegment)
    } else {
        markers(inlineMarkers)
    }
    if (pauseState.showPausesLayer && pauseState.hasMappablePauses) {
        workoutPauses(
            pauses = pauseState.mappablePauses,
            selectedPauseId = pauseState.selectedPause?.id,
            onPauseClick = { clicked ->
                val next = if (pauseState.selectedPause?.id == clicked.id) null else clicked
                pauseState.onSelectPause(next)
            }
        )
    }
}

@Composable
private fun WorkoutMapTopEndActions(
    canInteractWithMap: Boolean,
    initialAutoShareSnapshot: Boolean,
    showTechnicalTracks: Boolean,
    availableTrackTypes: Set<TrackType>,
    enabledTrackTypes: Set<TrackType>,
    onToggleTrackType: (TrackType) -> Unit,
    pauseState: PauseLayerUiState,
    openFullscreenMap: () -> Unit,
    selectedRenderTheme: OfflineMapRenderTheme? = null,
    onSelectRenderTheme: ((OfflineMapRenderTheme) -> Unit)? = null
) {
    if (canInteractWithMap) {
        WorkoutMapExpandButton(onClick = openFullscreenMap)
    }
    if ((showTechnicalTracks || pauseState.hasMappablePauses) && !initialAutoShareSnapshot) {
        TrackLayersMenuButton(
            availableTrackTypes = availableTrackTypes,
            enabledTrackTypes = enabledTrackTypes,
            onToggleTrackType = onToggleTrackType,
            showTechnicalTracks = showTechnicalTracks,
            hasMappablePauses = pauseState.hasMappablePauses,
            showPauses = pauseState.showPausesLayer,
            onTogglePauses = pauseState.onTogglePausesLayer,
            selectedRenderTheme = selectedRenderTheme,
            onSelectRenderTheme = onSelectRenderTheme
        )
    }
}

@Composable
private fun TrackOnMapModalHost(
    workoutData: WorkoutData,
    bundle: TrackOnMapScreenBundle,
    onSaveTabsConfig: ((List<WorkoutDetailTabConfig>) -> Unit)?,
    tracks: List<MapTrack>,
    availableTrackTypes: Set<TrackType>,
    enabledTrackTypes: Set<TrackType>,
    onToggleTrackType: (TrackType) -> Unit,
    showTechnicalTracks: Boolean,
    segments: List<MapSegment>,
    routes: List<MapRoute>,
    markers: List<LocationMarker>,
    hrZoneThresholds: HeartRateZoneThresholds?,
    powerZoneThresholds: PowerZoneThresholds?,
    hrZoneDistribution: ZoneDistributionData?,
    powerZoneDistribution: ZoneDistributionData?,
    showMap: Boolean
) {
    val uiState = bundle.uiState
    val pauseState = bundle.pauseState
    val photoState = bundle.photoState
    val prefs = bundle.prefs
    val coroutineScope = bundle.coroutineScope
    if (uiState.dialogStates.showTabsConfigSheetState.value) {
        WorkoutDetailTabsConfigSheetHost(
            activeTabsConfig = prefs.activeTabsConfig,
            initialSelectedTabId = uiState.dialogStates.tabsConfigInitialTabIdState.value,
            onSaveTabsConfig = onSaveTabsConfig, preferenceManager = prefs.preferenceManager,
            coroutineScope = coroutineScope,
            onDismiss = {
                uiState.dialogStates.showTabsConfigSheetState.value = false
                uiState.dialogStates.tabsConfigInitialTabIdState.value = null
            }
        )
    }
    if (uiState.dialogStates.showFullscreenMapState.value && showMap && uiState.hasGpsTrack) {
        TrackOnMapFullscreenDialogHost(
            workoutData = workoutData, bundle = bundle, tracks = tracks,
            availableTrackTypes = availableTrackTypes, enabledTrackTypes = enabledTrackTypes,
            onToggleTrackType = onToggleTrackType, showTechnicalTracks = showTechnicalTracks,
            segments = segments, routes = routes, markers = markers,
            hrZoneThresholds = hrZoneThresholds, powerZoneThresholds = powerZoneThresholds,
            hrZoneDistribution = hrZoneDistribution, powerZoneDistribution = powerZoneDistribution,
            sessionRenderThemeOverride = bundle.sessionRenderThemeOverrideState.value
        )
    }
    photoState.activeSharePhoto?.let { sharePhoto ->
        WorkoutShareBottomSheet(
            workoutData = workoutData,
            onDismissRequest = { photoState.onSelectSharePhoto(null) },
            onSelectMapSnapshot = { photoState.onSelectSharePhoto(null) },
            initialPhotoUri = sharePhoto.uri,
            attachedPhotos = photoState.loadedPhotos.map { it.uri }
        )
    }
    if (uiState.dialogStates.showClusterSelectionDialogState.value) {
        TrackOnMapClusterSelectionDialogHost(uiState = uiState, coroutineScope = coroutineScope)
    }
    TrackOnMapLapSheetsHost(workoutData = workoutData, uiState = uiState, coroutineScope = coroutineScope)
}

@Composable
private fun TrackOnMapFullscreenDialogHost(
    workoutData: WorkoutData,
    bundle: TrackOnMapScreenBundle,
    tracks: List<MapTrack>,
    availableTrackTypes: Set<TrackType>,
    enabledTrackTypes: Set<TrackType>,
    onToggleTrackType: (TrackType) -> Unit,
    showTechnicalTracks: Boolean,
    segments: List<MapSegment>,
    routes: List<MapRoute>,
    markers: List<LocationMarker>,
    hrZoneThresholds: HeartRateZoneThresholds?,
    powerZoneThresholds: PowerZoneThresholds?,
    hrZoneDistribution: ZoneDistributionData?,
    powerZoneDistribution: ZoneDistributionData?,
    sessionRenderThemeOverride: OfflineMapRenderTheme? = null
) {
    val uiState = bundle.uiState
    val pauseState = bundle.pauseState
    val photoState = bundle.photoState
    val prefs = bundle.prefs
    FullScreenWorkoutMapDialog(
        bSportType = workoutData.bSportType, tracks = tracks, availableTrackTypes = availableTrackTypes,
        enabledTrackTypes = enabledTrackTypes, onToggleTrackType = onToggleTrackType,
        showTechnicalTracks = showTechnicalTracks, segments = segments, routes = routes, markers = markers,
        lapSegment = uiState.lapSegment,
        onClose = {
            uiState.dialogStates.sharedScrubDistanceState.value =
                uiState.dialogStates.fullscreenScrubDistanceState.value
            uiState.dialogStates.showFullscreenMapState.value = false
        },
        sportTypeId = workoutData.sportId,
        renderThemeOverride = sessionRenderThemeOverride,
        activeScrubPath = uiState.activeScrubPath,
        selectedDistance = uiState.dialogStates.fullscreenScrubDistanceState.value,
        onSelectedDistanceChange = { uiState.dialogStates.fullscreenScrubDistanceState.value = it },
        minAltitudeOverride = workoutData.minAltitude, maxAltitudeOverride = workoutData.maxAltitude,
        hrZoneThresholds = hrZoneThresholds, powerZoneThresholds = powerZoneThresholds,
        hrZoneDistribution = hrZoneDistribution, powerZoneDistribution = powerZoneDistribution,
        tuningConfig = prefs.tuningConfig, pauses = pauseState.mappablePauses,
        showPauses = pauseState.showPausesLayer, onTogglePauses = pauseState.onTogglePausesLayer,
        photos = photoState.loadedPhotos, workoutStartTimeS = workoutData.startTimeS,
        workoutDurationSec = workoutData.totalTimeSec, showPhotos = photoState.showPhotosLayer,
        onTogglePhotos = photoState.onTogglePhotosLayer, onDeletePhoto = photoState.onDeletePhoto,
        onSharePhotoOverlay = { shared ->
            uiState.dialogStates.showFullscreenMapState.value = false
            photoState.onSelectSharePhoto(shared)
        }
    )
}

@Composable
private fun WorkoutDetailTabsConfigSheetHost(
    activeTabsConfig: List<WorkoutDetailTabConfig>,
    initialSelectedTabId: String?,
    onSaveTabsConfig: ((List<WorkoutDetailTabConfig>) -> Unit)?,
    preferenceManager: MyPreferenceManager,
    coroutineScope: CoroutineScope,
    onDismiss: () -> Unit
) {
    WorkoutDetailTabsConfigSheet(
        tabs = activeTabsConfig,
        initialSelectedTabId = initialSelectedTabId,
        onTabsChange = { updated ->
            val validated = WorkoutDetailTabConfig.validateConfigs(updated)
            if (onSaveTabsConfig != null) {
                onSaveTabsConfig(validated)
            } else {
                coroutineScope.launch { preferenceManager.setWorkoutDetailTabs(validated) }
            }
        },
        onResetDefaults = {
            if (onSaveTabsConfig != null) {
                onSaveTabsConfig(WorkoutDetailTabConfig.DEFAULT_TABS)
            } else {
                coroutineScope.launch { preferenceManager.resetWorkoutDetailTabs() }
            }
        },
        onDismiss = onDismiss
    )
}

@Composable
private fun TrackOnMapClusterSelectionDialogHost(
    uiState: TrackOnMapUiState,
    coroutineScope: CoroutineScope
) {
    val dialogs = uiState.dialogStates
    val targetWorkout = uiState.effectiveWorkoutData
    val clusterRepository = uiState.clusterRepository
    val canCreateNewCluster = clusterRepository.hasSpatialFingerprint(targetWorkout)
    WorkoutClusterSelectionDialog(
        title = stringResource(R.string.cluster_move_workout_title),
        candidates = dialogs.clusterCandidates,
        onSelect = { target ->
            dialogs.showClusterSelectionDialogState.value = false
            dialogs.clusterOverrideState.value = target.id to target.name
            coroutineScope.launch { clusterRepository.moveOrAssignWorkoutToCluster(targetWorkout, target.id) }
        },
        onDismiss = { dialogs.showClusterSelectionDialogState.value = false },
        sportNameResolver = { clusterRepository.getSportName(it) },
        bSportTypeResolver = { clusterRepository.getBSportType(it) },
        onCreateNew = if (canCreateNewCluster) {
            {
                dialogs.showClusterSelectionDialogState.value = false
                coroutineScope.launch {
                    val (newId, newName) = clusterRepository.createNewClusterFromWorkout(targetWorkout)
                    if (newId > 0L) dialogs.clusterOverrideState.value = newId to newName
                }
            }
        } else null,
        onUnassign = if (targetWorkout.clusterId > 0) {
            {
                dialogs.showClusterSelectionDialogState.value = false
                dialogs.clusterOverrideState.value = -1L to null
                coroutineScope.launch { clusterRepository.unassignWorkoutFromCluster(targetWorkout.id) }
            }
        } else null
    )
}

@Composable
private fun TrackOnMapLapSheetsHost(
    workoutData: WorkoutData,
    uiState: TrackOnMapUiState,
    coroutineScope: CoroutineScope
) {
    val dialogs = uiState.dialogStates
    val repository = uiState.repository
    if (dialogs.showCreateLapSheetState.value) {
        CreateLapOnMapSheet(
            workoutId = workoutData.id, bSportType = workoutData.bSportType, sportTypeId = workoutData.sportId,
            initialSampleIndex = dialogs.candidateSplitIndexState.value, existingLaps = workoutData.laps,
            repository = repository, onDismiss = { dialogs.showCreateLapSheetState.value = false },
            onSplitConfirmed = { splitIndex ->
                coroutineScope.launch {
                    repository.splitLapAtSample(workoutData.id, splitIndex)
                    dialogs.showCreateLapSheetState.value = false
                }
            }
        )
    }
    if (dialogs.showMoveBoundarySheetState.value) {
        MoveLapBoundaryOnMapSheet(
            workoutId = workoutData.id, boundaryLapNr = dialogs.moveBoundaryLapNrState.longValue,
            bSportType = workoutData.bSportType, sportTypeId = workoutData.sportId, existingLaps = workoutData.laps,
            repository = repository, onDismiss = { dialogs.showMoveBoundarySheetState.value = false },
            onBoundaryMoved = { boundaryLapNr, newIndex ->
                coroutineScope.launch {
                    repository.moveLapBoundary(workoutData.id, boundaryLapNr, newIndex)
                    dialogs.showMoveBoundarySheetState.value = false
                }
            }
        )
    }
    dialogs.activeEditingLapState.value?.let { lap ->
        LapEditBottomSheet(
            workoutData = workoutData, initialLapNr = lap.lapNr,
            isPlayServiceAvailable = uiState.isPlayServiceAvailable,
            onDismissRequest = { dialogs.activeEditingLapState.value = null },
            onSaveLap = { lapNr, name, description ->
                coroutineScope.launch { repository.updateLapDetails(workoutData.id, lapNr, name, description) }
            },
            onMoveBoundaryClick = { boundaryLapNr ->
                dialogs.activeEditingLapState.value = null
                dialogs.moveBoundaryLapNrState.longValue = boundaryLapNr
                dialogs.showMoveBoundarySheetState.value = true
            },
            onDeleteLapClick = { boundaryLapNr ->
                coroutineScope.launch {
                    repository.deleteLap(workoutData.id, boundaryLapNr)
                    dialogs.activeEditingLapState.value = null
                }
            }
        )
    }
}

@Composable
private fun getTrackTypeName(type: TrackType): String {
    return when (type) {
        TrackType.BEST -> stringResource(R.string.track_type_best)
        TrackType.GPS -> stringResource(R.string.track_type_gps)
        TrackType.FUSED -> stringResource(R.string.track_type_fused)
        TrackType.ATT_FUSED -> stringResource(R.string.track_type_att_fused)
    }
}

/**
 * Deterministic semantics test tags for [TrackLayersMenuButton] (`REQ-REV-016.2` / `TST-REV-017`).
 */
internal object TrackOnMapTestTags {
    const val EXPAND_FULLSCREEN_BUTTON = "track_expand_fullscreen_button"
    const val LAYERS_BUTTON = "track_layers_button"
    const val LAYERS_MENU = "track_layers_menu"
    fun layerMenuItem(type: TrackType): String = "track_layers_item_${type.name}"
}

/**
 * Subtle floating circular button on the embedded Workout Details map launching full-screen workout map mode
 * (`REQ-MAP-069.1`).
 */
@Composable
internal fun WorkoutMapExpandButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .size(44.dp)
            .testTag(TrackOnMapTestTags.EXPAND_FULLSCREEN_BUTTON),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = TTAlpha.Overlay),
        shadowElevation = 6.dp,
        tonalElevation = 2.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Default.OpenInFull,
                contentDescription = stringResource(R.string.workout_map_open_fullscreen),
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/**
 * Floating circular Layers action button and [DropdownMenu] toggling technical [TrackType]
 * overlays (`REQ-MAP-012`, `REQ-UI-500.5`, `REQ-REV-016.2`).
 */
@Composable
internal fun TrackLayersMenuButton(
    availableTrackTypes: Set<TrackType>,
    enabledTrackTypes: Set<TrackType>,
    onToggleTrackType: (TrackType) -> Unit,
    modifier: Modifier = Modifier,
    showTechnicalTracks: Boolean = true,
    hasMappablePauses: Boolean = false,
    showPauses: Boolean = true,
    onTogglePauses: (() -> Unit)? = null,
    selectedRenderTheme: OfflineMapRenderTheme? = null,
    onSelectRenderTheme: ((OfflineMapRenderTheme) -> Unit)? = null
) {
    var showTrackMenu by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        val hasActiveHighlight = (showTechnicalTracks && enabledTrackTypes.size > 1) ||
            (hasMappablePauses && !showPauses)
        TrackLayersTriggerSurface(
            hasActiveHighlight = hasActiveHighlight,
            onClick = { showTrackMenu = true }
        )

        DropdownMenu(
            expanded = showTrackMenu,
            onDismissRequest = { showTrackMenu = false },
            modifier = Modifier.testTag(TrackOnMapTestTags.LAYERS_MENU)
        ) {
            OfflineMapDropdownSourceBlock(
                onDismissMenu = { showTrackMenu = false },
                showManageShortcut = true,
                selectedRenderTheme = selectedRenderTheme,
                onSelectRenderTheme = onSelectRenderTheme
            )
            if (hasMappablePauses && onTogglePauses != null) {
                HorizontalDivider()
                PauseLayerDropdownItem(
                    showPauses = showPauses,
                    onTogglePauses = onTogglePauses
                )
            }
            if (showTechnicalTracks) {
                HorizontalDivider()
                TechnicalTrackDropdownItems(
                    availableTrackTypes = availableTrackTypes,
                    enabledTrackTypes = enabledTrackTypes,
                    onToggleTrackType = onToggleTrackType
                )
            }
        }
    }
}

@Composable
private fun TrackLayersTriggerSurface(
    hasActiveHighlight: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .size(44.dp)
            .testTag(TrackOnMapTestTags.LAYERS_BUTTON),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = TTAlpha.Overlay),
        shadowElevation = 6.dp,
        tonalElevation = 2.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Default.Layers,
                contentDescription = stringResource(R.string.track_layers),
                modifier = Modifier.size(22.dp),
                tint = if (hasActiveHighlight) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = TTAlpha.Disabled)
                }
            )
        }
    }
}

@Composable
private fun PauseLayerDropdownItem(
    showPauses: Boolean,
    onTogglePauses: () -> Unit
) {
    DropdownMenuItem(
        modifier = Modifier.testTag(WorkoutPauseMapTestTags.INLINE_LAYER_ITEM),
        text = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Checkbox(checked = showPauses, onCheckedChange = null)
                Icon(
                    imageVector = Icons.Default.PauseCircleOutline,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.workout_map_layer_pauses),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        },
        onClick = onTogglePauses
    )
}

@Composable
private fun TechnicalTrackDropdownItems(
    availableTrackTypes: Set<TrackType>,
    enabledTrackTypes: Set<TrackType>,
    onToggleTrackType: (TrackType) -> Unit
) {
    TrackType.entries.forEach { type ->
        val isAvailable = type in availableTrackTypes
        DropdownMenuItem(
            enabled = isAvailable,
            modifier = Modifier.testTag(TrackOnMapTestTags.layerMenuItem(type)),
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.alpha(if (isAvailable) TTAlpha.High else TTAlpha.Disabled)
                ) {
                    Checkbox(
                        checked = enabledTrackTypes.contains(type),
                        onCheckedChange = null,
                        enabled = isAvailable
                    )
                    Surface(
                        modifier = Modifier.size(12.dp),
                        color = type.color,
                        shape = RoundedCornerShape(2.dp)
                    ) {}
                    Text(
                        text = getTrackTypeName(type),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            },
            onClick = { onToggleTrackType(type) }
        )
    }
}
