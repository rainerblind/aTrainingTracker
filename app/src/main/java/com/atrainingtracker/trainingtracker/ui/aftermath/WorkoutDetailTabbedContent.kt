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
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.database.WorkoutMmpBenchmarkQueries
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPause
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.splits.LapSplitChartData
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvDurabilityResult
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.MmpReferenceMode
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.map.DEFAULT_TELEMETRY_CHART_ORDER
import com.atrainingtracker.trainingtracker.ui.map.MapContentScope
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.TelemetryChartKind
import com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricType
import com.atrainingtracker.trainingtracker.ui.map.TelemetrySourceSeries
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapRenderTheme
import com.atrainingtracker.trainingtracker.zones.HrvSessionThreshold
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val AUTO_SHARE_SNAPSHOT_DELAY_MS = 350L

/**
 * Multi-tab Workout Details container (`REQ-UI-408` / `ATT-3920`).
 *
 * Hosts:
 * 1. Persistent top [WorkoutHeader] with a compact `"Configure Tabs"` [IconButton] (`REQ-UI-408.5`).
 * 2. Material 3 [PrimaryScrollableTabRow] displaying all non-empty tabs filtered by
 *    [WorkoutDetailTabConfig.filterVisibleWorkoutDetailTabs].
 * 3. [HorizontalPager] with region-aware & edge-gutter gesture arbitration
 *    ([WorkoutDetailTabConfig.requiresHorizontalGestureIsolation]).
 * 4. Conflict-free per-tab layout modes (`REQ-UI-408.3`):
 *    - [WorkoutDetailTabLayoutMode.MODE_A_CARD_SCROLL]
 *    - [WorkoutDetailTabLayoutMode.MODE_B_SPLIT_MAP]
 *    - [WorkoutDetailTabLayoutMode.MODE_C_FULL_MAP]
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutDetailTabbedContent(
    workoutData: WorkoutData,
    tabs: List<WorkoutDetailTabConfig>,
    availability: WorkoutDetailSectionAvailability,
    detailPreferences: WorkoutDetailPreferences,
    tuningConfig: TuningConfig,
    activeScrubPath: List<PathPoint>?,
    hasAltitudeData: Boolean,
    hrvTelemetryPath: List<PathPoint> = emptyList(),
    hrvDurabilityResult: HrvDurabilityResult? = null,
    @Suppress("UnusedParameter") splitChartData: LapSplitChartData?,
    selectedLapNr: Long?,
    onSelectLapNr: (Long?) -> Unit,
    hrZoneDistribution: ZoneDistributionData?,
    powerZoneDistribution: ZoneDistributionData?,
    gradeZoneDistribution: ZoneDistributionData? = null,
    effectiveHrZoneDisplayMode: ZoneCardDisplayMode,
    effectivePowerZoneDisplayMode: ZoneCardDisplayMode,
    effectiveGradeZoneDisplayMode: ZoneCardDisplayMode = ZoneCardDisplayMode.COLUMNS,
    onHrZoneDisplayModeChange: (ZoneCardDisplayMode) -> Unit,
    onPowerZoneDisplayModeChange: (ZoneCardDisplayMode) -> Unit,
    onGradeZoneDisplayModeChange: (ZoneCardDisplayMode) -> Unit = {},
    hrZoneThresholds: HeartRateZoneThresholds? = null,
    powerZoneThresholds: PowerZoneThresholds? = null,
    configuredFtp: Int? = null,
    configuredHrMax: Int? = null,
    recentSessions: List<HrvSessionThreshold> = emptyList(),
    isSmoothedStream: Boolean = false,
    onUpdateFtp: ((Int) -> Unit)? = null,
    onUpdatePowerThresholds: ((Int, Int?) -> Unit)? = null,
    onUpdateHrZones: ((Int, Int) -> Unit)? = null,
    onCalibrateMader: ((Int?, Int?) -> Unit)? = null,
    useStatusBarsPadding: Boolean,
    onClusterClick: ((Long) -> Unit)?,
    onEditWorkout: ((Long) -> Unit)?,
    onChangeCluster: (() -> Unit)? = null,
    headerActions: @Composable RowScope.() -> Unit,
    onOpenTabsConfig: () -> Unit,
    onOpenTabsConfigForTab: ((activeTabId: String) -> Unit)? = null,
    mapContent: MapContentScope.() -> Unit,
    mapOverlay: @Composable BoxScope.() -> Unit,
    mapTopEndActions: (@Composable ColumnScope.() -> Unit)? = null,
    onMapClick: ((LatLng) -> Unit)? = null,
    onSplitLapClick: (() -> Unit)? = null,
    onCreateLapClick: ((Double) -> Unit)? = null,
    onMoveBoundaryClick: ((boundaryLapNr: Long) -> Unit)? = null,
    onLapClick: ((LapData) -> Unit)? = null,
    initialAutoShareSnapshot: Boolean = false,
    onSnapshotComplete: (() -> Unit)? = null,
    multiSensorOverlays: Map<TelemetryMetricType, List<TelemetrySourceSeries>> = emptyMap(),
    hiddenCharts: Set<TelemetryChartKind> = emptySet(),
    onToggleChartVisibility: ((TelemetryChartKind) -> Unit)? = null,
    chartOrder: List<TelemetryChartKind> = DEFAULT_TELEMETRY_CHART_ORDER,
    onChartOrderChange: ((List<TelemetryChartKind>) -> Unit)? = null,
    onResetChartOrder: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    activityCarriageTimeline: ActivityCarriageTimeline? = null,
    initialSection: WorkoutDetailSectionType? = null,
    isTabsConfigReady: Boolean = true,
    isSectionDataLoading: Boolean = false,
    externalScrubDistance: Double? = null,
    onScrubDistanceChange: ((Double?) -> Unit)? = null,
    raceResultOverride: RaceResult? = null,
    workoutMmpSnapshot: WorkoutMmpBenchmarkQueries.Snapshot? = null,
    athleteWeightKg: Double? = null,
    showMmpDensityHeatmap: Boolean? = null,
    renderThemeOverride: OfflineMapRenderTheme? = null,
    onShowMmpDensityHeatmapChange: ((Boolean) -> Unit)? = null,
    defaultMmpReferenceMode: MmpReferenceMode? = null,
    onExcludedFromPrsChange: ((Boolean) -> Unit)? = null,
    onDismissSoftPowerAnomaly: (() -> Unit)? = null,
    pauses: List<WorkoutPause> = emptyList(),
    photosOverride: List<WorkoutPhotoEntry>? = null,
    onPhotosRefreshRequested: (() -> Unit)? = null
) {
    val state = rememberWorkoutDetailContainerState(
        workoutData = workoutData, tabs = tabs, availability = availability,
        detailPreferences = detailPreferences, initialSection = initialSection,
        isTabsConfigReady = isTabsConfigReady, isSectionDataLoading = isSectionDataLoading,
        initialAutoShareSnapshot = initialAutoShareSnapshot, photosOverride = photosOverride,
        raceResultOverride = raceResultOverride
    )
    WorkoutDetailScaffoldContainer(
        state = state,
        props = WorkoutDetailRenderProps(
            workoutData = workoutData, availability = availability,
            detailPreferences = detailPreferences, tuningConfig = tuningConfig,
            activeScrubPath = activeScrubPath, hasAltitudeData = hasAltitudeData,
            hrvTelemetryPath = hrvTelemetryPath, hrvDurabilityResult = hrvDurabilityResult,
            selectedLapNr = selectedLapNr, onSelectLapNr = onSelectLapNr,
            hrZoneDistribution = hrZoneDistribution, powerZoneDistribution = powerZoneDistribution,
            gradeZoneDistribution = gradeZoneDistribution,
            effectiveHrZoneDisplayMode = effectiveHrZoneDisplayMode,
            effectivePowerZoneDisplayMode = effectivePowerZoneDisplayMode,
            effectiveGradeZoneDisplayMode = effectiveGradeZoneDisplayMode,
            onHrZoneDisplayModeChange = onHrZoneDisplayModeChange,
            onPowerZoneDisplayModeChange = onPowerZoneDisplayModeChange,
            onGradeZoneDisplayModeChange = onGradeZoneDisplayModeChange,
            hrZoneThresholds = hrZoneThresholds, powerZoneThresholds = powerZoneThresholds,
            configuredFtp = configuredFtp, configuredHrMax = configuredHrMax,
            recentSessions = recentSessions, isSmoothedStream = isSmoothedStream,
            onUpdateFtp = onUpdateFtp, onUpdatePowerThresholds = onUpdatePowerThresholds,
            onUpdateHrZones = onUpdateHrZones, onCalibrateMader = onCalibrateMader,
            useStatusBarsPadding = useStatusBarsPadding, onClusterClick = onClusterClick,
            onEditWorkout = onEditWorkout, onChangeCluster = onChangeCluster,
            headerActions = headerActions, onOpenTabsConfig = onOpenTabsConfig,
            onOpenTabsConfigForTab = onOpenTabsConfigForTab, mapContent = mapContent,
            mapOverlay = mapOverlay, mapTopEndActions = mapTopEndActions, onMapClick = onMapClick,
            onSplitLapClick = onSplitLapClick, onCreateLapClick = onCreateLapClick,
            onMoveBoundaryClick = onMoveBoundaryClick, onLapClick = onLapClick,
            onSnapshotComplete = onSnapshotComplete, multiSensorOverlays = multiSensorOverlays,
            hiddenCharts = hiddenCharts, onToggleChartVisibility = onToggleChartVisibility,
            chartOrder = chartOrder, onChartOrderChange = onChartOrderChange,
            onResetChartOrder = onResetChartOrder, activityCarriageTimeline = activityCarriageTimeline,
            initialSection = initialSection, isTabsConfigReady = isTabsConfigReady,
            isSectionDataLoading = isSectionDataLoading, externalScrubDistance = externalScrubDistance,
            onScrubDistanceChange = onScrubDistanceChange, workoutMmpSnapshot = workoutMmpSnapshot,
            athleteWeightKg = athleteWeightKg, showMmpDensityHeatmap = showMmpDensityHeatmap,
            renderThemeOverride = renderThemeOverride,
            onShowMmpDensityHeatmapChange = onShowMmpDensityHeatmapChange,
            defaultMmpReferenceMode = defaultMmpReferenceMode,
            onExcludedFromPrsChange = onExcludedFromPrsChange,
            onDismissSoftPowerAnomaly = onDismissSoftPowerAnomaly, pauses = pauses,
            onPhotosRefreshRequested = onPhotosRefreshRequested
        ),
        modifier = modifier
    )
}

@Composable
private fun WorkoutDetailScaffoldContainer(
    state: WorkoutDetailContainerState,
    props: WorkoutDetailRenderProps,
    modifier: Modifier = Modifier
) {
    val coroutineScope = rememberCoroutineScope()
    var isTouchingInteractiveCanvas by remember { mutableStateOf(false) }
    var lastTouchXDp by remember { mutableStateOf<Float?>(null) }
    WorkoutDetailMainPagerAndChromeBox(
        state = state, props = props,
        isTouchingInteractiveCanvas = isTouchingInteractiveCanvas,
        onInteractiveCanvasTouch = { isTouchingInteractiveCanvas = it },
        lastTouchXDp = lastTouchXDp, onLastTouchXDpChange = { lastTouchXDp = it },
        modifier = modifier
    )
    WorkoutDetailPhotoAndShareSheets(
        workoutData = props.workoutData, workoutPhotos = state.workoutPhotos, repository = state.repository,
        coroutineScope = coroutineScope, activePreviewPhoto = state.activePreviewPhotoState.value,
        onDismissPreviewPhoto = { state.activePreviewPhotoState.value = null },
        activeSharePhoto = state.activeSharePhotoState.value,
        onSelectSharePhoto = { state.activeSharePhotoState.value = it },
        showShareModeSheet = state.showShareModeSheetState.value,
        onDismissShareModeSheet = { state.showShareModeSheetState.value = false },
        onStartMapSnapshot = {
            if (state.mapTabIndex >= 0) {
                state.originPageIndexState.value = state.pagerState.currentPage
                state.pendingAutoShareState.value = true
            }
        },
        onPhotoDeleted = {
            state.photosRefreshKeyState.intValue++
            props.onPhotosRefreshRequested?.invoke()
        }
    )
}

internal data class WorkoutDetailRenderProps(
    val workoutData: WorkoutData,
    val availability: WorkoutDetailSectionAvailability,
    val detailPreferences: WorkoutDetailPreferences,
    val tuningConfig: TuningConfig,
    val activeScrubPath: List<PathPoint>?,
    val hasAltitudeData: Boolean,
    val hrvTelemetryPath: List<PathPoint>,
    val hrvDurabilityResult: HrvDurabilityResult?,
    val selectedLapNr: Long?,
    val onSelectLapNr: (Long?) -> Unit,
    val hrZoneDistribution: ZoneDistributionData?,
    val powerZoneDistribution: ZoneDistributionData?,
    val gradeZoneDistribution: ZoneDistributionData?,
    val effectiveHrZoneDisplayMode: ZoneCardDisplayMode,
    val effectivePowerZoneDisplayMode: ZoneCardDisplayMode,
    val effectiveGradeZoneDisplayMode: ZoneCardDisplayMode,
    val onHrZoneDisplayModeChange: (ZoneCardDisplayMode) -> Unit,
    val onPowerZoneDisplayModeChange: (ZoneCardDisplayMode) -> Unit,
    val onGradeZoneDisplayModeChange: (ZoneCardDisplayMode) -> Unit,
    val hrZoneThresholds: HeartRateZoneThresholds?,
    val powerZoneThresholds: PowerZoneThresholds?,
    val configuredFtp: Int?,
    val configuredHrMax: Int?,
    val recentSessions: List<HrvSessionThreshold>,
    val isSmoothedStream: Boolean,
    val onUpdateFtp: ((Int) -> Unit)?,
    val onUpdatePowerThresholds: ((Int, Int?) -> Unit)?,
    val onUpdateHrZones: ((Int, Int) -> Unit)?,
    val onCalibrateMader: ((Int?, Int?) -> Unit)?,
    val useStatusBarsPadding: Boolean,
    val onClusterClick: ((Long) -> Unit)?,
    val onEditWorkout: ((Long) -> Unit)?,
    val onChangeCluster: (() -> Unit)?,
    val headerActions: @Composable RowScope.() -> Unit,
    val onOpenTabsConfig: () -> Unit,
    val onOpenTabsConfigForTab: ((activeTabId: String) -> Unit)?,
    val mapContent: MapContentScope.() -> Unit,
    val mapOverlay: @Composable BoxScope.() -> Unit,
    val mapTopEndActions: (@Composable ColumnScope.() -> Unit)?,
    val onMapClick: ((LatLng) -> Unit)?,
    val onSplitLapClick: (() -> Unit)?,
    val onCreateLapClick: ((Double) -> Unit)?,
    val onMoveBoundaryClick: ((boundaryLapNr: Long) -> Unit)?,
    val onLapClick: ((LapData) -> Unit)?,
    val onSnapshotComplete: (() -> Unit)?,
    val multiSensorOverlays: Map<TelemetryMetricType, List<TelemetrySourceSeries>>,
    val hiddenCharts: Set<TelemetryChartKind>,
    val onToggleChartVisibility: ((TelemetryChartKind) -> Unit)?,
    val chartOrder: List<TelemetryChartKind>,
    val onChartOrderChange: ((List<TelemetryChartKind>) -> Unit)?,
    val onResetChartOrder: (() -> Unit)?,
    val activityCarriageTimeline: ActivityCarriageTimeline?,
    val initialSection: WorkoutDetailSectionType?,
    val isTabsConfigReady: Boolean,
    val isSectionDataLoading: Boolean,
    val externalScrubDistance: Double?,
    val onScrubDistanceChange: ((Double?) -> Unit)?,
    val workoutMmpSnapshot: WorkoutMmpBenchmarkQueries.Snapshot?,
    val athleteWeightKg: Double?,
    val showMmpDensityHeatmap: Boolean?,
    val renderThemeOverride: OfflineMapRenderTheme?,
    val onShowMmpDensityHeatmapChange: ((Boolean) -> Unit)?,
    val defaultMmpReferenceMode: MmpReferenceMode?,
    val onExcludedFromPrsChange: ((Boolean) -> Unit)?,
    val onDismissSoftPowerAnomaly: (() -> Unit)?,
    val pauses: List<WorkoutPause>,
    val onPhotosRefreshRequested: (() -> Unit)?
)

internal data class WorkoutDetailContainerState(
    val repository: WorkoutRepository,
    val visibleTabs: List<WorkoutDetailTabConfig>,
    val pagerState: PagerState,
    val mapTabIndex: Int,
    val workoutPhotos: List<WorkoutPhotoEntry>,
    val effectiveRaceResult: RaceResult?,
    val photosRefreshKeyState: MutableIntState,
    val activePreviewPhotoState: MutableState<WorkoutPhotoEntry?>,
    val activeSharePhotoState: MutableState<WorkoutPhotoEntry?>,
    val showShareModeSheetState: MutableState<Boolean>,
    val triggerMapSnapshotState: MutableState<Boolean>,
    val pendingAutoShareState: MutableState<Boolean>,
    val originPageIndexState: MutableState<Int?>,
    val pendingTargetTabSectionState: MutableState<WorkoutDetailSectionType?>,
    val pendingScrollSectionState: MutableState<WorkoutDetailSectionType?>
)

@Composable
private fun rememberWorkoutDetailContainerState(
    workoutData: WorkoutData,
    tabs: List<WorkoutDetailTabConfig>,
    availability: WorkoutDetailSectionAvailability,
    detailPreferences: WorkoutDetailPreferences,
    initialSection: WorkoutDetailSectionType?,
    isTabsConfigReady: Boolean,
    isSectionDataLoading: Boolean,
    initialAutoShareSnapshot: Boolean,
    photosOverride: List<WorkoutPhotoEntry>?,
    raceResultOverride: RaceResult?
): WorkoutDetailContainerState {
    val context = LocalContext.current
    val repository = remember(context) { WorkoutRepository.getInstance(context.applicationContext as Application) }
    val visibleTabs = remember(tabs, availability, detailPreferences) {
        WorkoutDetailTabConfig.filterVisibleWorkoutDetailTabs(tabs, availability, detailPreferences)
    }
    val initialResolvedPage = remember(workoutData.id, initialSection) {
        if (isTabsConfigReady) {
            WorkoutDetailTabConfig.resolveTabIndexForSection(
                visibleTabs, initialSection, availability, detailPreferences
            ).coerceIn(0, (visibleTabs.size - 1).coerceAtLeast(0))
        } else {
            0
        }
    }
    val pagerState = rememberPagerState(initialPage = initialResolvedPage, pageCount = { visibleTabs.size })
    val pendingTargetTabSectionState = remember(workoutData.id, initialSection) { mutableStateOf(initialSection) }
    val pendingScrollSectionState = remember(workoutData.id, initialSection) {
        mutableStateOf(initialSection?.takeIf { it != WorkoutDetailSectionType.MAP })
    }
    WorkoutDetailTabSelectionEffects(
        workoutData.id, initialSection, initialResolvedPage, pagerState, visibleTabs, availability,
        detailPreferences, isTabsConfigReady, isSectionDataLoading, pendingTargetTabSectionState,
        pendingScrollSectionState
    )
    val photosRefreshKeyState = remember { mutableIntStateOf(0) }
    val workoutPhotos = rememberLoadedWorkoutPhotos(
        workoutData.id, photosRefreshKeyState.intValue, photosOverride, repository
    )
    val effectiveRaceResult = rememberLoadedRaceResult(workoutData, raceResultOverride, repository)
    val mapTabIndex = remember(visibleTabs) { resolveMapTabIndex(visibleTabs) }
    val triggerMapSnapshotState = remember { mutableStateOf(false) }
    val pendingAutoShareState = remember(workoutData.id, initialAutoShareSnapshot) {
        mutableStateOf(initialAutoShareSnapshot)
    }
    LaunchedEffect(pendingAutoShareState.value, mapTabIndex) {
        if (pendingAutoShareState.value && mapTabIndex >= 0) {
            if (pagerState.currentPage != mapTabIndex) pagerState.scrollToPage(mapTabIndex)
            delay(AUTO_SHARE_SNAPSHOT_DELAY_MS)
            pendingAutoShareState.value = false
            triggerMapSnapshotState.value = true
        }
    }
    return WorkoutDetailContainerState(
        repository = repository, visibleTabs = visibleTabs, pagerState = pagerState, mapTabIndex = mapTabIndex,
        workoutPhotos = workoutPhotos, effectiveRaceResult = effectiveRaceResult,
        photosRefreshKeyState = photosRefreshKeyState,
        activePreviewPhotoState = remember { mutableStateOf<WorkoutPhotoEntry?>(null) },
        activeSharePhotoState = remember { mutableStateOf<WorkoutPhotoEntry?>(null) },
        showShareModeSheetState = rememberSaveable { mutableStateOf(false) },
        triggerMapSnapshotState = triggerMapSnapshotState,
        pendingAutoShareState = pendingAutoShareState,
        originPageIndexState = rememberSaveable(workoutData.id) { mutableStateOf<Int?>(null) },
        pendingTargetTabSectionState = pendingTargetTabSectionState,
        pendingScrollSectionState = pendingScrollSectionState
    )
}

@Composable
private fun WorkoutDetailTabSelectionEffects(
    workoutId: Long,
    initialSection: WorkoutDetailSectionType?,
    initialResolvedPage: Int,
    pagerState: PagerState,
    visibleTabs: List<WorkoutDetailTabConfig>,
    availability: WorkoutDetailSectionAvailability,
    detailPreferences: WorkoutDetailPreferences,
    isTabsConfigReady: Boolean,
    isSectionDataLoading: Boolean,
    pendingTargetTabSectionState: MutableState<WorkoutDetailSectionType?>,
    pendingScrollSectionState: MutableState<WorkoutDetailSectionType?>
) {
    var lastProgrammaticTargetPage by remember(workoutId, initialSection) { mutableIntStateOf(initialResolvedPage) }
    LaunchedEffect(workoutId, initialSection, pagerState) {
        var lastObservedPage = pagerState.currentPage
        snapshotFlow { pagerState.currentPage }.collect { currentPage ->
            if (currentPage != lastObservedPage) {
                lastObservedPage = currentPage
                if (currentPage != lastProgrammaticTargetPage) {
                    pendingTargetTabSectionState.value = null
                    pendingScrollSectionState.value = null
                }
            }
        }
    }
    LaunchedEffect(
        workoutId, initialSection, pendingTargetTabSectionState.value, visibleTabs,
        availability, detailPreferences, isTabsConfigReady, isSectionDataLoading
    ) {
        val targetSection = pendingTargetTabSectionState.value ?: return@LaunchedEffect
        if (!isTabsConfigReady) return@LaunchedEffect
        val resolvedIndex = WorkoutDetailTabConfig.resolveTabIndexForSectionOrNull(
            visibleTabs, targetSection, availability, detailPreferences
        )
        if (resolvedIndex != null) {
            if (pagerState.currentPage != resolvedIndex) {
                lastProgrammaticTargetPage = resolvedIndex
                pagerState.scrollToPage(resolvedIndex)
            }
            pendingTargetTabSectionState.value = null
        } else if (!isSectionDataLoading) {
            if (pagerState.currentPage != 0 && visibleTabs.isNotEmpty()) {
                lastProgrammaticTargetPage = 0
                pagerState.scrollToPage(0)
            }
            pendingTargetTabSectionState.value = null
            pendingScrollSectionState.value = null
        }
    }
}

@Composable
private fun rememberLoadedWorkoutPhotos(
    workoutId: Long,
    photosRefreshKey: Int,
    photosOverride: List<WorkoutPhotoEntry>?,
    repository: WorkoutRepository
): List<WorkoutPhotoEntry> {
    val loadedWorkoutPhotos by produceState<List<WorkoutPhotoEntry>>(
        initialValue = emptyList(),
        key1 = workoutId,
        key2 = photosRefreshKey,
        key3 = photosOverride == null
    ) {
        value = if (photosOverride == null) {
            withContext(Dispatchers.IO) { repository.getWorkoutPhotos(workoutId) }
        } else {
            emptyList()
        }
    }
    return photosOverride ?: loadedWorkoutPhotos
}

@Composable
private fun rememberLoadedRaceResult(
    workoutData: WorkoutData,
    raceResultOverride: RaceResult?,
    repository: WorkoutRepository
): RaceResult? {
    val raceResultsVersion by repository.raceResultsVersion.collectAsState()
    val loadedRaceResult by produceState<RaceResult?>(
        initialValue = null,
        key1 = workoutData.id,
        key2 = workoutData.race,
        key3 = raceResultsVersion
    ) {
        value = if (raceResultOverride == null && workoutData.race) {
            withContext(Dispatchers.IO) { repository.getRaceResultForWorkout(workoutData.id) }
        } else {
            null
        }
    }
    return if (workoutData.race) {
        raceResultOverride ?: loadedRaceResult?.takeIf { it.workoutId == workoutData.id }
    } else {
        null
    }
}

private fun resolveMapTabIndex(visibleTabs: List<WorkoutDetailTabConfig>): Int {
    val idx = visibleTabs.indexOfFirst { WorkoutDetailSectionType.MAP in it.sections }
    if (idx >= 0) return idx
    return visibleTabs.indexOfFirst {
        WorkoutDetailSectionType.ACTIVITY_CARRIAGE_BAR in it.sections ||
            WorkoutDetailSectionType.ELEVATION in it.sections ||
            WorkoutDetailSectionType.CHARTS in it.sections
    }
}

internal fun calculateWorkoutDetailMaxCollapsePx(
    isLandscape: Boolean,
    headerHeightPx: Int,
    totalTopChromeHeightPx: Int
): Int = if (isLandscape) totalTopChromeHeightPx else headerHeightPx
