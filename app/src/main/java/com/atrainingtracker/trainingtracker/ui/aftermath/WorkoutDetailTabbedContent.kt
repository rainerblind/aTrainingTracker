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
import android.content.res.Configuration
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import com.atrainingtracker.trainingtracker.ui.util.CollapsingAppBarNestedScrollConnection
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.database.WorkoutMmpBenchmarkQueries
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPause
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.photos.WorkoutPhotoPreviewBottomSheet
import com.atrainingtracker.trainingtracker.ui.aftermath.photos.WorkoutPhotoStrip
import com.atrainingtracker.trainingtracker.ui.aftermath.splits.LapSplitChartData
import com.atrainingtracker.trainingtracker.ui.aftermath.splits.LapSplitVisualizerCard
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvAlpha1ScatterCard
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvDurabilityCard
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvDurabilityResult
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvScatterMath
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvThresholdSummaryCard
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.OfficialRaceResultSummaryCard
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.RunningDynamicsSummaryCard
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.SwimWorkoutAdjustCard
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.PowerOutlierBanner
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.WorkoutMmpCurveCard
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.WorkoutPausesSection
import com.atrainingtracker.trainingtracker.zones.HrvSessionThreshold
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.GradeZoneDistributionCard
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneDistributionCard
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneDistributionCard
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.exporter.ExportManager
import com.atrainingtracker.trainingtracker.ui.components.export.ExportStatus
import com.atrainingtracker.trainingtracker.ui.components.strava.StravaActivitySection
import com.atrainingtracker.trainingtracker.ui.components.workoutdescription.WorkoutDescription
import com.atrainingtracker.trainingtracker.ui.components.workoutdetails.WorkoutDetails
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.WorkoutExtrema
import com.atrainingtracker.trainingtracker.ui.components.workoutheader.WorkoutHeader
import com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricUtils
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.LapDisplayMode
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.WorkoutLaps
import com.atrainingtracker.trainingtracker.ui.map.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Multi-tab Workout Details container (`REQ-UI-408` / `ATT-3920`).
 *
 * Hosts:
 * 1. Persistent top [WorkoutHeader] with a compact `"Configure Tabs"` [IconButton] (`REQ-UI-408.5`).
 * 2. Material 3 [PrimaryScrollableTabRow] displaying all non-empty tabs filtered by [WorkoutDetailTabConfig.filterVisibleWorkoutDetailTabs].
 * 3. [HorizontalPager] with region-aware & edge-gutter gesture arbitration ([WorkoutDetailTabConfig.requiresHorizontalGestureIsolation]).
 * 4. Conflict-free per-tab layout modes (`REQ-UI-408.3`):
 *    - [WorkoutDetailTabLayoutMode.MODE_A_CARD_SCROLL]
 *    - [WorkoutDetailTabLayoutMode.MODE_B_SPLIT_MAP]
 *    - [WorkoutDetailTabLayoutMode.MODE_C_FULL_MAP]
 */
@Suppress("LongMethod", "CyclomaticComplexMethod")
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
    splitChartData: LapSplitChartData?,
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
    onMapClick: ((com.google.android.gms.maps.model.LatLng) -> Unit)? = null,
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
    renderThemeOverride: com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapRenderTheme? = null,
    onShowMmpDensityHeatmapChange: ((Boolean) -> Unit)? = null,
    defaultMmpReferenceMode: com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.MmpReferenceMode? = null,
    onExcludedFromPrsChange: ((Boolean) -> Unit)? = null,
    onDismissSoftPowerAnomaly: (() -> Unit)? = null,
    pauses: List<WorkoutPause> = emptyList(),
    photosOverride: List<WorkoutPhotoEntry>? = null,
    onPhotosRefreshRequested: (() -> Unit)? = null
) {
    val visibleTabs = remember(tabs, availability, detailPreferences) {
        WorkoutDetailTabConfig.filterVisibleWorkoutDetailTabs(
            tabs = tabs,
            availability = availability,
            detailPreferences = detailPreferences
        )
    }

    val initialResolvedPage = remember(workoutData.id, initialSection) {
        if (isTabsConfigReady) {
            WorkoutDetailTabConfig.resolveTabIndexForSection(
                visibleTabs = visibleTabs,
                targetSection = initialSection,
                availability = availability,
                detailPreferences = detailPreferences
            ).coerceIn(0, (visibleTabs.size - 1).coerceAtLeast(0))
        } else {
            0
        }
    }

    val pagerState = rememberPagerState(
        initialPage = initialResolvedPage,
        pageCount = { visibleTabs.size }
    )
    var pendingTargetTabSection by remember(workoutData.id, initialSection) {
        mutableStateOf(initialSection)
    }
    var pendingScrollSection by remember(workoutData.id, initialSection) {
        mutableStateOf(initialSection?.takeIf { it != WorkoutDetailSectionType.MAP })
    }
    var lastProgrammaticTargetPage by remember(workoutData.id, initialSection) {
        mutableIntStateOf(initialResolvedPage)
    }

    LaunchedEffect(workoutData.id, initialSection, pagerState) {
        var lastObservedPage = pagerState.currentPage
        snapshotFlow { pagerState.currentPage }
            .collect { currentPage ->
                if (currentPage != lastObservedPage) {
                    lastObservedPage = currentPage
                    if (currentPage != lastProgrammaticTargetPage) {
                        pendingTargetTabSection = null
                        pendingScrollSection = null
                    }
                }
            }
    }

    LaunchedEffect(
        workoutData.id,
        initialSection,
        pendingTargetTabSection,
        visibleTabs,
        availability,
        detailPreferences,
        isTabsConfigReady,
        isSectionDataLoading
    ) {
        val targetSection = pendingTargetTabSection ?: return@LaunchedEffect
        if (!isTabsConfigReady) return@LaunchedEffect

        val resolvedIndex = WorkoutDetailTabConfig.resolveTabIndexForSectionOrNull(
            visibleTabs = visibleTabs,
            targetSection = targetSection,
            availability = availability,
            detailPreferences = detailPreferences
        )
        if (resolvedIndex != null) {
            if (pagerState.currentPage != resolvedIndex) {
                lastProgrammaticTargetPage = resolvedIndex
                pagerState.scrollToPage(resolvedIndex)
            }
            pendingTargetTabSection = null
        } else if (!isSectionDataLoading) {
            if (pagerState.currentPage != 0 && visibleTabs.isNotEmpty()) {
                lastProgrammaticTargetPage = 0
                pagerState.scrollToPage(0)
            }
            pendingTargetTabSection = null
            pendingScrollSection = null
        }
    }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val repository = remember(context) { WorkoutRepository.getInstance(context.applicationContext as Application) }
    var photosRefreshKey by remember { mutableIntStateOf(0) }
    val loadedWorkoutPhotos by produceState<List<WorkoutPhotoEntry>>(
        initialValue = emptyList(),
        key1 = workoutData.id,
        key2 = photosRefreshKey,
        key3 = photosOverride == null
    ) {
        value = if (photosOverride == null) {
            withContext(Dispatchers.IO) {
                repository.getWorkoutPhotos(workoutData.id)
            }
        } else {
            emptyList()
        }
    }
    val workoutPhotos = photosOverride ?: loadedWorkoutPhotos
    val raceResultsVersion by repository.raceResultsVersion.collectAsState()
    val loadedRaceResult by produceState<RaceResult?>(
        initialValue = null,
        key1 = workoutData.id,
        key2 = workoutData.race,
        key3 = raceResultsVersion
    ) {
        value = if (raceResultOverride == null && workoutData.race) {
            withContext(Dispatchers.IO) {
                repository.getRaceResultForWorkout(workoutData.id)
            }
        } else {
            null
        }
    }
    val effectiveRaceResult: RaceResult? = if (workoutData.race) {
        raceResultOverride ?: loadedRaceResult?.takeIf { it.workoutId == workoutData.id }
    } else {
        null
    }
    var activePreviewPhoto by remember { mutableStateOf<WorkoutPhotoEntry?>(null) }
    var activeSharePhoto by remember { mutableStateOf<WorkoutPhotoEntry?>(null) }
    var showShareModeSheet by rememberSaveable { mutableStateOf(false) }

    var triggerMapSnapshot by remember { mutableStateOf(false) }
    var pendingAutoShare by remember(workoutData.id, initialAutoShareSnapshot) {
        mutableStateOf(initialAutoShareSnapshot)
    }
    var originPageIndex by rememberSaveable(workoutData.id) { mutableStateOf<Int?>(null) }

    val mapTabIndex = remember(visibleTabs) {
        val idx = visibleTabs.indexOfFirst { WorkoutDetailSectionType.MAP in it.sections }
        if (idx >= 0) idx else visibleTabs.indexOfFirst {
            WorkoutDetailSectionType.ACTIVITY_CARRIAGE_BAR in it.sections ||
                WorkoutDetailSectionType.ELEVATION in it.sections ||
                WorkoutDetailSectionType.CHARTS in it.sections
        }
    }

    LaunchedEffect(pendingAutoShare, mapTabIndex) {
        if (pendingAutoShare && mapTabIndex >= 0) {
            if (pagerState.currentPage != mapTabIndex) {
                pagerState.scrollToPage(mapTabIndex)
            }
            kotlinx.coroutines.delay(350L)
            pendingAutoShare = false
            triggerMapSnapshot = true
        }
    }

    val handleSnapshotComplete = {
        triggerMapSnapshot = false
        coroutineScope.launch {
            originPageIndex?.let { targetPage ->
                if (targetPage in 0 until visibleTabs.size) {
                    pagerState.scrollToPage(targetPage)
                }
                originPageIndex = null
            }
            onSnapshotComplete?.invoke()
        }
    }

    val snapshotHeader: @Composable () -> Unit = {
        WorkoutHeader(
            modifier = Modifier.fillMaxWidth(),
            data = workoutData.headerData,
            menuEnabled = false,
            canDelete = false,
            onClicked = null,
            onExport = {},
            onSaveAsRoute = {},
            onDeleteRequest = {},
            onClusterClick = null,
            onEditWorkout = null,
            onShareWorkout = null
        )
    }

    // Hit-test & edge-gutter state for gesture arbitration between Map/Chart canvases and lower-pane cards
    var isTouchingInteractiveCanvas by remember { mutableStateOf(false) }
    var lastTouchXDp by remember { mutableStateOf<Float?>(null) }

    val currentPageIndex = pagerState.currentPage.coerceIn(0, (visibleTabs.size - 1).coerceAtLeast(0))
    val activeTab = visibleTabs[currentPageIndex]

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        val density = LocalDensity.current
        val screenWidthDp = maxWidth.value

        val activeTabRequiresGestureIsolation = remember(
            activeTab,
            availability,
            detailPreferences,
            isTouchingInteractiveCanvas,
            lastTouchXDp,
            screenWidthDp
        ) {
            activeTab.requiresHorizontalGestureIsolation(
                availability = availability,
                detailPreferences = detailPreferences,
                isTouchingInteractiveCanvas = isTouchingInteractiveCanvas,
                touchXDp = lastTouchXDp,
                screenWidthDp = screenWidthDp
            )
        }

        val configuration = LocalConfiguration.current
        val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

        val connection = remember { CollapsingAppBarNestedScrollConnection(0) }
        var headerHeightPx by remember { mutableIntStateOf(0) }
        var totalTopChromeHeightPx by remember { mutableIntStateOf(0) }

        LaunchedEffect(isLandscape, totalTopChromeHeightPx, headerHeightPx) {
            val maxCollapse = calculateWorkoutDetailMaxCollapsePx(
                isLandscape = isLandscape,
                headerHeightPx = headerHeightPx,
                totalTopChromeHeightPx = totalTopChromeHeightPx
            )
            if (maxCollapse > 0) {
                connection.appBarMaxHeight = maxCollapse
            }
        }

        val currentTopPaddingPx = (totalTopChromeHeightPx + connection.appBarOffset).coerceAtLeast(0)
        val currentTopPaddingDp = with(density) { currentTopPaddingPx.toDp() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (useStatusBarsPadding) Modifier.statusBarsPadding() else Modifier)
                .clipToBounds()
                .nestedScroll(connection)
                .pointerInput(density) {
                    awaitEachGesture {
                        val down = awaitFirstDown(pass = PointerEventPass.Initial, requireUnconsumed = false)
                        lastTouchXDp = with(density) { down.position.x.toDp().value }
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                        } while (event.changes.any { it.pressed })
                        lastTouchXDp = null
                        isTouchingInteractiveCanvas = false
                    }
                }
        ) {
            // 3. HorizontalPager hosting Mode A / Mode B / Mode C per tab
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !activeTabRequiresGestureIsolation,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = currentTopPaddingDp)
            ) { pageIndex ->
                val tab = visibleTabs[pageIndex]
                val effectiveMode = tab.effectiveLayoutMode(availability, detailPreferences)
                val activeSections = remember(tab, availability, detailPreferences) {
                    tab.normalizedSections.filter { availability.isSectionActive(it, detailPreferences) }
                }
                val hasCarriageTimelineData = activityCarriageTimeline != null && activityCarriageTimeline.segments.isNotEmpty()
                val tabHasActivityCarriageBar = WorkoutDetailSectionType.ACTIVITY_CARRIAGE_BAR in activeSections && hasCarriageTimelineData
                val tabHasElevation = WorkoutDetailSectionType.ELEVATION in activeSections && hasAltitudeData
                val tabHasCharts = WorkoutDetailSectionType.CHARTS in activeSections
                val orderedLowerSections = remember(activeSections, hasAltitudeData, hasCarriageTimelineData) {
                    activeSections.filter { section ->
                        section != WorkoutDetailSectionType.MAP &&
                            (section != WorkoutDetailSectionType.ELEVATION || hasAltitudeData) &&
                            (section != WorkoutDetailSectionType.ACTIVITY_CARRIAGE_BAR || hasCarriageTimelineData)
                    }
                }
                val usesCustomOrderedLowerPane = orderedLowerSections.isNotEmpty() &&
                    !(orderedLowerSections.size == 1 && orderedLowerSections[0] == WorkoutDetailSectionType.ELEVATION)

                val pageScrollState = rememberScrollState()
                val pageCoroutineScope = rememberCoroutineScope()
                var scrollViewportRootY by remember(pageIndex, workoutData.id) { mutableStateOf<Float?>(null) }
                val sectionRootYMap = remember(pageIndex, workoutData.id) {
                    mutableStateMapOf<WorkoutDetailSectionType, Float>()
                }

                LaunchedEffect(pageScrollState, workoutData.id, initialSection) {
                    snapshotFlow { pageScrollState.isScrollInProgress }
                        .collect { isScrolling ->
                            if (isScrolling && pendingScrollSection != null) {
                                pendingScrollSection = null
                            }
                        }
                }

                val targetScroll = pendingScrollSection
                val hasTargetSectionY = targetScroll != null && sectionRootYMap.containsKey(targetScroll)
                val hasViewportY = scrollViewportRootY != null
                LaunchedEffect(
                    pageIndex,
                    workoutData.id,
                    initialSection,
                    pagerState.currentPage,
                    pendingTargetTabSection,
                    targetScroll,
                    hasTargetSectionY,
                    hasViewportY,
                    isTabsConfigReady,
                    isSectionDataLoading
                ) {
                    if (targetScroll == null ||
                        pendingTargetTabSection != null ||
                        pagerState.currentPage != pageIndex ||
                        !isTabsConfigReady
                    ) {
                        return@LaunchedEffect
                    }
                    if (targetScroll !in orderedLowerSections) {
                        if (!isSectionDataLoading) {
                            pendingScrollSection = null
                        }
                        return@LaunchedEffect
                    }
                    if (orderedLowerSections.indexOf(targetScroll) == 0) {
                        pendingScrollSection = null
                        return@LaunchedEffect
                    }
                    if (!hasViewportY || !hasTargetSectionY) {
                        return@LaunchedEffect
                    }
                    withFrameNanos { }
                    if (pendingScrollSection != targetScroll || pageScrollState.isScrollInProgress) {
                        return@LaunchedEffect
                    }
                    val finalViewportY = scrollViewportRootY ?: return@LaunchedEffect
                    val finalSectionY = sectionRootYMap[targetScroll] ?: return@LaunchedEffect
                    val delta = (finalSectionY - finalViewportY).roundToInt()
                    val targetOffset = (pageScrollState.value + delta).coerceIn(0, pageScrollState.maxValue)
                    try {
                        pendingScrollSection = null
                        if (targetOffset != pageScrollState.value) {
                            pageCoroutineScope.launch {
                                pageScrollState.animateScrollTo(targetOffset)
                            }
                        }
                    } finally {
                        if (pendingScrollSection == targetScroll) {
                            pendingScrollSection = null
                        }
                    }
                }

                val renderOrderedSections: @Composable (MapDetailLowerContentScope?) -> Unit = { lowerScope ->
                    RenderWorkoutDetailCardSections(
                        sections = orderedLowerSections,
                        workoutData = workoutData,
                        raceResult = effectiveRaceResult,
                        tuningConfig = tuningConfig,
                        detailPreferences = detailPreferences,
                        splitChartData = splitChartData,
                        selectedLapNr = selectedLapNr,
                        onSelectLapNr = onSelectLapNr,
                        hrZoneDistribution = hrZoneDistribution,
                        powerZoneDistribution = powerZoneDistribution,
                        gradeZoneDistribution = gradeZoneDistribution,
                        effectiveHrZoneDisplayMode = effectiveHrZoneDisplayMode,
                        effectivePowerZoneDisplayMode = effectivePowerZoneDisplayMode,
                        effectiveGradeZoneDisplayMode = effectiveGradeZoneDisplayMode,
                        onHrZoneDisplayModeChange = onHrZoneDisplayModeChange,
                        onPowerZoneDisplayModeChange = onPowerZoneDisplayModeChange,
                        onGradeZoneDisplayModeChange = onGradeZoneDisplayModeChange,
                        activeScrubPath = activeScrubPath,
                        hrvTelemetryPath = hrvTelemetryPath,
                        hrvDurabilityResult = hrvDurabilityResult,
                        photos = workoutPhotos,
                        onPhotoClick = { activePreviewPhoto = it },
                        onSplitLapClick = onSplitLapClick,
                        onMoveBoundaryClick = onMoveBoundaryClick,
                        onLapClick = onLapClick,
                        hrZoneThresholds = hrZoneThresholds,
                        powerZoneThresholds = powerZoneThresholds,
                        configuredFtp = configuredFtp,
                        configuredHrMax = configuredHrMax,
                        recentSessions = recentSessions,
                        isSmoothedStream = isSmoothedStream,
                        activityCarriageTimeline = activityCarriageTimeline,
                        workoutMmpSnapshot = workoutMmpSnapshot,
                        athleteWeightKg = athleteWeightKg,
                        showMmpDensityHeatmap = showMmpDensityHeatmap,
                        onShowMmpDensityHeatmapChange = onShowMmpDensityHeatmapChange,
                        defaultMmpReferenceMode = defaultMmpReferenceMode,
                        onExcludedFromPrsChange = onExcludedFromPrsChange,
                        pauses = pauses,
                        onUpdateFtp = onUpdateFtp,
                        onUpdatePowerThresholds = onUpdatePowerThresholds,
                        onUpdateHrZones = onUpdateHrZones,
                        onCalibrateMader = onCalibrateMader,
                        onAddPhotos = { uris ->
                            coroutineScope.launch {
                                uris.forEach { uri ->
                                    repository.addWorkoutPhoto(workoutData.id, uri, null)
                                }
                                photosRefreshKey++
                                onPhotosRefreshRequested?.invoke()
                            }
                        },
                        lowerContentScope = lowerScope,
                        onSectionPositioned = { section, rootY ->
                            if (pendingScrollSection != null && sectionRootYMap[section] != rootY) {
                                sectionRootYMap[section] = rootY
                            }
                        }
                    )
                }

                when (effectiveMode) {
                    WorkoutDetailTabLayoutMode.MODE_C_FULL_MAP -> {
                        // Mode C: Full-height Map (100% of tab viewport, zero SplitPaneDivider)
                        MapDetailLayout(
                            bSportType = workoutData.bSportType,
                            zoomFocus = MapZoomFocus.FIT_PRIMARY,
                            activeScrubPath = activeScrubPath,
                            header = snapshotHeader,
                            mapContent = mapContent,
                            overlay = mapOverlay,
                            modifier = Modifier.fillMaxSize(),
                            displayOptions = MapDetailDisplayOptions(
                                useStatusBarsPadding = false,
                                isBottomSheet = false,
                                showHeader = false,
                                showMap = true,
                                showElevationProfile = false,
                                showTelemetryCharts = false,
                                showElevationHistogram = true,
                                showFloatingShareButton = false,
                                sportTypeId = workoutData.sportId,
                                renderThemeOverride = renderThemeOverride
                            ),
                            analyticsOptions = MapDetailAnalyticsOptions(
                                minAltitudeOverride = workoutData.minAltitude,
                                maxAltitudeOverride = workoutData.maxAltitude,
                                hrZoneDistribution = hrZoneDistribution,
                                powerZoneDistribution = powerZoneDistribution,
                                hrZoneDisplayMode = effectiveHrZoneDisplayMode,
                                powerZoneDisplayMode = effectivePowerZoneDisplayMode,
                                externalScrubDistance = externalScrubDistance,
                                hrZoneThresholds = hrZoneThresholds,
                                powerZoneThresholds = powerZoneThresholds,
                                workoutData = workoutData
                            ),
                            callbacks = MapDetailInteractionCallbacks(
                                onMapClick = onMapClick,
                                onCreateLapClick = onCreateLapClick,
                                onInteractiveCanvasTouch = { isTouchingInteractiveCanvas = it },
                                onSnapshotComplete = { handleSnapshotComplete() },
                                onScrubDistanceChange = onScrubDistanceChange
                            ),
                            topEndActions = mapTopEndActions,
                            externalSnapshotTrigger = (pageIndex == mapTabIndex) && triggerMapSnapshot
                        )
                    }

                    WorkoutDetailTabLayoutMode.MODE_B_SPLIT_MAP -> {
                        // Mode B: Map pinned at top + SplitPaneDivider + single lower scrollable pane
                        // respecting configured tab section order for ELEVATION & CHARTS (REQ-UI-2795 / ATT-9508)
                        MapDetailLayout(
                            bSportType = workoutData.bSportType,
                            zoomFocus = MapZoomFocus.FIT_PRIMARY,
                            activeScrubPath = activeScrubPath,
                            header = snapshotHeader,
                            mapContent = mapContent,
                            overlay = mapOverlay,
                            modifier = Modifier.fillMaxSize(),
                            displayOptions = MapDetailDisplayOptions(
                                useStatusBarsPadding = false,
                                isBottomSheet = false,
                                showHeader = false,
                                showMap = true,
                                showElevationProfile = tabHasElevation,
                                showTelemetryCharts = tabHasCharts,
                                showElevationHistogram = true,
                                showFloatingShareButton = false,
                                showActivityCarriageBar = tabHasActivityCarriageBar,
                                sportTypeId = workoutData.sportId,
                                renderThemeOverride = renderThemeOverride
                            ),
                            analyticsOptions = MapDetailAnalyticsOptions(
                                minAltitudeOverride = workoutData.minAltitude,
                                maxAltitudeOverride = workoutData.maxAltitude,
                                hrZoneDistribution = hrZoneDistribution,
                                powerZoneDistribution = powerZoneDistribution,
                                hrZoneDisplayMode = effectiveHrZoneDisplayMode,
                                powerZoneDisplayMode = effectivePowerZoneDisplayMode,
                                externalScrubDistance = externalScrubDistance,
                                hrZoneThresholds = hrZoneThresholds,
                                powerZoneThresholds = powerZoneThresholds,
                                workoutData = workoutData,
                                multiSensorOverlays = multiSensorOverlays,
                                hiddenCharts = hiddenCharts,
                                chartOrder = chartOrder,
                                activityCarriageTimeline = activityCarriageTimeline
                            ),
                            callbacks = MapDetailInteractionCallbacks(
                                onMapClick = onMapClick,
                                onCreateLapClick = onCreateLapClick,
                                onInteractiveCanvasTouch = { isTouchingInteractiveCanvas = it },
                                onSnapshotComplete = { handleSnapshotComplete() },
                                onToggleChartVisibility = onToggleChartVisibility,
                                onChartOrderChange = onChartOrderChange,
                                onResetChartOrder = onResetChartOrder,
                                onLowerScrollViewportPositioned = { rootY ->
                                    if (pendingScrollSection != null && scrollViewportRootY != rootY) {
                                        scrollViewportRootY = rootY
                                    }
                                },
                                onScrubDistanceChange = onScrubDistanceChange
                            ),
                            topEndActions = mapTopEndActions,
                            externalSnapshotTrigger = (pageIndex == mapTabIndex) && triggerMapSnapshot,
                            customLowerContent = if (usesCustomOrderedLowerPane) {
                                { renderOrderedSections(this) }
                            } else {
                                null
                            },
                            lowerScrollState = pageScrollState
                        )
                    }

                    WorkoutDetailTabLayoutMode.MODE_A_CARD_SCROLL -> {
                        // Mode A: No Map in tab -> Single unified vertical scroll container
                        // respecting configured tab section order for ACTIVITY_CARRIAGE_BAR, ELEVATION & CHARTS (REQ-UI-2795, REQ-UI-2796)
                        if (tabHasActivityCarriageBar || tabHasElevation || tabHasCharts) {
                            MapDetailLayout(
                                bSportType = workoutData.bSportType,
                                zoomFocus = MapZoomFocus.FIT_PRIMARY,
                                activeScrubPath = activeScrubPath,
                                header = snapshotHeader,
                                modifier = Modifier.fillMaxSize(),
                                displayOptions = MapDetailDisplayOptions(
                                    useStatusBarsPadding = false,
                                    isBottomSheet = false,
                                    showHeader = false,
                                    showMap = false,
                                    showElevationProfile = tabHasElevation,
                                    showTelemetryCharts = tabHasCharts,
                                    showElevationHistogram = true,
                                    showFloatingShareButton = false,
                                    showActivityCarriageBar = tabHasActivityCarriageBar,
                                    sportTypeId = workoutData.sportId
                                ),
                                analyticsOptions = MapDetailAnalyticsOptions(
                                    minAltitudeOverride = workoutData.minAltitude,
                                    maxAltitudeOverride = workoutData.maxAltitude,
                                    hrZoneDistribution = hrZoneDistribution,
                                    powerZoneDistribution = powerZoneDistribution,
                                    hrZoneDisplayMode = effectiveHrZoneDisplayMode,
                                    powerZoneDisplayMode = effectivePowerZoneDisplayMode,
                                    externalScrubDistance = externalScrubDistance,
                                    hrZoneThresholds = hrZoneThresholds,
                                    powerZoneThresholds = powerZoneThresholds,
                                    workoutData = workoutData,
                                    multiSensorOverlays = multiSensorOverlays,
                                    hiddenCharts = hiddenCharts,
                                    chartOrder = chartOrder,
                                    activityCarriageTimeline = activityCarriageTimeline
                                ),
                                callbacks = MapDetailInteractionCallbacks(
                                    onCreateLapClick = onCreateLapClick,
                                    onInteractiveCanvasTouch = { isTouchingInteractiveCanvas = it },
                                    onSnapshotComplete = { handleSnapshotComplete() },
                                    onToggleChartVisibility = onToggleChartVisibility,
                                    onChartOrderChange = onChartOrderChange,
                                    onResetChartOrder = onResetChartOrder,
                                    onLowerScrollViewportPositioned = { rootY ->
                                        if (pendingScrollSection != null && scrollViewportRootY != rootY) {
                                            scrollViewportRootY = rootY
                                        }
                                    },
                                    onScrubDistanceChange = onScrubDistanceChange
                                ),
                                externalSnapshotTrigger = (pageIndex == mapTabIndex) && triggerMapSnapshot,
                                customLowerContent = if (usesCustomOrderedLowerPane) {
                                    { renderOrderedSections(this) }
                                } else {
                                    null
                                },
                                lowerScrollState = pageScrollState
                            )
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .onGloballyPositioned { coords ->
                                        val rootY = coords.positionInRoot().y
                                        if (pendingScrollSection != null && scrollViewportRootY != rootY) {
                                            scrollViewportRootY = rootY
                                        }
                                    }
                                    .pointerInput(Unit) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                awaitPointerEvent(PointerEventPass.Initial)
                                                isTouchingInteractiveCanvas = false
                                            }
                                        }
                                    }
                                    .verticalScroll(pageScrollState)
                                    .navigationBarsPadding()
                                    .padding(vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                renderOrderedSections(null)
                            }
                        }
                    }
                }
            }

            // Top Chrome (WorkoutHeader + Tab Row)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .zIndex(1f)
                    .offset { IntOffset(0, connection.appBarOffset) }
                    .background(MaterialTheme.colorScheme.surface)
                    .onGloballyPositioned { coordinates ->
                        val measured = coordinates.size.height
                        if (measured != totalTopChromeHeightPx) {
                            totalTopChromeHeightPx = measured
                            val maxCollapse = if (isLandscape) measured else headerHeightPx
                            if (maxCollapse > 0) {
                                connection.appBarMaxHeight = maxCollapse
                            }
                        }
                    }
            ) {
                // 1. Persistent Workout Header with "Configure Tabs" Action
                WorkoutHeader(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { coordinates ->
                            val measured = coordinates.size.height
                            if (measured != headerHeightPx) {
                                headerHeightPx = measured
                                val maxCollapse = if (isLandscape) totalTopChromeHeightPx else measured
                                if (maxCollapse > 0) {
                                    connection.appBarMaxHeight = maxCollapse
                                }
                            }
                        },
                    data = workoutData.headerData,
                    menuEnabled = false,
                    canDelete = false,
                    onClicked = null,
                    onExport = {},
                    onSaveAsRoute = {},
                    onDeleteRequest = {},
                    onClusterClick = onClusterClick,
                    onEditWorkout = onEditWorkout?.let { edit -> { edit(workoutData.id) } },
                    onShareWorkout = { showShareModeSheet = true },
                    onOpenTabsConfig = {
                        onOpenTabsConfigForTab?.invoke(activeTab.id) ?: onOpenTabsConfig()
                    },
                    onChangeCluster = onChangeCluster,
                    onSyncHealthConnect = if (HealthConnectManager.isAvailable(context)) {
                        { HealthConnectManager.syncWorkoutAsync(context, workoutData, force = true) }
                    } else null,
                    actions = headerActions
                )

                // 1b. Diagnostic Warning Banner (REQ-TRK-053.4)
                if (!workoutData.recordingErrors.isNullOrBlank()) {
                    var showDetailDiagnosticSheet by remember { mutableStateOf(false) }
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showDetailDiagnosticSheet = true }
                            .testTag(com.atrainingtracker.trainingtracker.ui.dialogs.WorkoutDiagnosticTestTags.BANNER)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = stringResource(R.string.workout_diagnostic_banner_title),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = stringResource(R.string.workout_diagnostic_banner_action),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    if (showDetailDiagnosticSheet) {
                        val coroutineScope = rememberCoroutineScope()
                        val repository = remember(context) { WorkoutRepository.getInstance(context.applicationContext as Application) }
                        com.atrainingtracker.trainingtracker.ui.dialogs.WorkoutDiagnosticBottomSheet(
                            recordingErrorsJson = workoutData.recordingErrors!!,
                            workoutName = workoutData.workoutName,
                            sportName = workoutData.sportName,
                            onClearWarning = {
                                coroutineScope.launch {
                                    repository.clearRecordingErrors(workoutData.id)
                                }
                                showDetailDiagnosticSheet = false
                            },
                            onDismiss = { showDetailDiagnosticSheet = false }
                        )
                    }
                }

                // 1c. Polar H10 Retry Sync Banner (REQ-SET-106.2, ATT-7919, REQ-SET-125, ATT-9509)
                if (workoutData.polarSyncPending) {
                    val repo = remember(context) { WorkoutRepository.getInstance(context.applicationContext as Application) }
                    PolarPendingRetrySyncSection(
                        workoutId = workoutData.id,
                        polarExerciseId = workoutData.polarExerciseId,
                        polarDeviceId = workoutData.polarDeviceId,
                        onDismiss = {
                            repo.dismissPolarSyncPending(workoutData.id)
                        }
                    )
                }

                // 1d. Workout-Level Power Outlier Banner (Tier 1 Hard & Tier 2 Soft, REQ-DAT-053.8)
                PowerOutlierBanner(
                    isExcludedFromPrs = workoutMmpSnapshot?.isExcludedFromPrs ?: workoutData.excludeFromPrs,
                    powerOutlierState = workoutMmpSnapshot?.powerOutlierState ?: workoutData.powerOutlierState,
                    isSoftPowerAnomaly = workoutMmpSnapshot?.isSoftPowerAnomaly == true,
                    onIncludeAnyway = onExcludedFromPrsChange?.let { fn -> { fn(false) } },
                    onExcludeFromPrs = onExcludedFromPrsChange?.let { fn -> { fn(true) } },
                    onDismissSoftAnomaly = onDismissSoftPowerAnomaly
                )

                // 2. Material 3 Tab Bar (shown when > 1 visible tab)
                if (visibleTabs.size > 1) {
                    PrimaryScrollableTabRow(
                        selectedTabIndex = currentPageIndex,
                        edgePadding = 12.dp,
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        visibleTabs.forEachIndexed { index, tab ->
                            val selected = index == currentPageIndex
                            Tab(
                                selected = selected,
                                onClick = {
                                    pendingTargetTabSection = null
                                    pendingScrollSection = null
                                    coroutineScope.launch {
                                        pagerState.animateScrollToPage(index)
                                    }
                                },
                                text = {
                                    Text(
                                        text = resolveWorkoutDetailTabTitle(tab),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }
                } else {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                }
            }
        }
    }

    activePreviewPhoto?.let { photo ->
        WorkoutPhotoPreviewBottomSheet(
            photo = photo,
            onDismissRequest = { activePreviewPhoto = null },
            onDeletePhoto = { photoToDelete ->
                coroutineScope.launch {
                    withContext(Dispatchers.IO) {
                        repository.deleteWorkoutPhoto(photoToDelete.id)
                    }
                    photosRefreshKey++
                    onPhotosRefreshRequested?.invoke()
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
                if (mapTabIndex >= 0) {
                    originPageIndex = pagerState.currentPage
                    pendingAutoShare = true
                }
            },
            attachedPhotos = workoutPhotos.map { it.uri }
        )
    }
}

/**
 * Renders the scrollable Workout Detail sections (including synchronized [WorkoutDetailSectionType.ELEVATION]
 * and [WorkoutDetailSectionType.CHARTS] via [lowerContentScope]) in their exact configured order
 * (`REQ-UI-408.1`, `REQ-UI-408.3`, `REQ-UI-2795` / `ATT-9508`).
 */
@Suppress("LongMethod", "CyclomaticComplexMethod")
@Composable
private fun RenderWorkoutDetailCardSections(
    sections: List<WorkoutDetailSectionType>,
    workoutData: WorkoutData,
    raceResult: RaceResult? = null,
    tuningConfig: TuningConfig,
    detailPreferences: WorkoutDetailPreferences = WorkoutDetailPreferences(),
    splitChartData: LapSplitChartData?,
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
    activeScrubPath: List<com.atrainingtracker.trainingtracker.ui.map.PathPoint>? = null,
    hrvTelemetryPath: List<com.atrainingtracker.trainingtracker.ui.map.PathPoint> = emptyList(),
    hrvDurabilityResult: HrvDurabilityResult? = null,
    photos: List<WorkoutPhotoEntry> = emptyList(),
    onPhotoClick: ((WorkoutPhotoEntry) -> Unit)? = null,
    onAddPhotos: ((List<android.net.Uri>) -> Unit)? = null,
    onSplitLapClick: (() -> Unit)? = null,
    onMoveBoundaryClick: ((boundaryLapNr: Long) -> Unit)? = null,
    onLapClick: ((LapData) -> Unit)? = null,
    activityCarriageTimeline: ActivityCarriageTimeline? = null,
    workoutMmpSnapshot: WorkoutMmpBenchmarkQueries.Snapshot? = null,
    athleteWeightKg: Double? = null,
    showMmpDensityHeatmap: Boolean? = null,
    onShowMmpDensityHeatmapChange: ((Boolean) -> Unit)? = null,
    defaultMmpReferenceMode: com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.MmpReferenceMode? = null,
    onExcludedFromPrsChange: ((Boolean) -> Unit)? = null,
    pauses: List<WorkoutPause> = emptyList(),
    lowerContentScope: MapDetailLowerContentScope? = null,
    onSectionPositioned: ((WorkoutDetailSectionType, Float) -> Unit)? = null
) {
    val sectionWrapperModifier: (WorkoutDetailSectionType) -> Modifier = { sec ->
        Modifier
            .fillMaxWidth()
            .testTag("workout_detail_section_${sec.name}")
            .then(
                if (onSectionPositioned != null) {
                    Modifier.onGloballyPositioned { coords ->
                        onSectionPositioned(sec, coords.positionInRoot().y)
                    }
                } else Modifier
            )
    }
    val lowerScopePositionModifier: (WorkoutDetailSectionType) -> Modifier = { sec ->
        if (onSectionPositioned != null) {
            Modifier.onGloballyPositioned { coords ->
                onSectionPositioned(sec, coords.positionInRoot().y)
            }
        } else Modifier
    }
    sections.forEachIndexed { index, section ->
        when (section) {
            WorkoutDetailSectionType.RPE_AND_FEEL -> {
                if (workoutData.rpe != null || workoutData.feel != null) {
                    Column(modifier = sectionWrapperModifier(section)) {
                        WorkoutRpeFeelSection(
                            rpe = workoutData.rpe,
                            feel = workoutData.feel,
                            activeTimeSec = workoutData.activeTimeSec,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            WorkoutDetailSectionType.DETAILS -> {
                Column(
                    modifier = sectionWrapperModifier(section),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (workoutData.race && raceResult != null) {
                        OfficialRaceResultSummaryCard(
                            raceResult = raceResult,
                            bSportType = workoutData.bSportType,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                    WorkoutDetails(
                        data = remember(workoutData, activeScrubPath) {
                            PedalPowerBalanceSummary.withEffectiveBalance(workoutData, activeScrubPath)
                        },
                        enableCogganPowerMetrics = tuningConfig.enableCogganPowerMetrics,
                        showCogganPowerInWorkoutSummary = true,
                        enableAerobicEfficiencyModel = tuningConfig.enableAerobicEfficiencyModel,
                        showAerobicEfficiencyInWorkoutSummary = true,
                        enableCriticalPowerModel = tuningConfig.enableCriticalPowerModel,
                        showCriticalPowerInWorkoutSummary = true,
                        enableCardioPowerDynamics = tuningConfig.enableCardioPowerDynamics,
                        showCardioPowerInWorkoutSummary = false,
                        modifier = Modifier.fillMaxWidth()
                    )
                    val isSwim = workoutData.sportName.contains("swim", ignoreCase = true) ||
                        workoutData.sportName.contains("schwimm", ignoreCase = true) ||
                        workoutData.sportName.contains("natat", ignoreCase = true) ||
                        workoutData.sportName.contains("nuot", ignoreCase = true) ||
                        workoutData.sportName.contains("zwem", ignoreCase = true) ||
                        workoutData.sportName.contains("pływ", ignoreCase = true) ||
                        workoutData.sportName.contains("nataç", ignoreCase = true) ||
                        workoutData.sportName.contains("水泳", ignoreCase = true) ||
                        workoutData.stravaSportName?.contains("swim", ignoreCase = true) == true
                    if (isSwim) {
                        val currentContext = LocalContext.current
                        val repo = remember(currentContext) { WorkoutRepository.getInstance(currentContext) }
                        val laps = remember(workoutData.id, workoutData.totalDistance) {
                            if (workoutData.laps.isNotEmpty()) workoutData.laps else repo.getLaps(workoutData.id)
                        }
                        val lapCount = if (laps.isNotEmpty()) laps.size else Math.max(1, (workoutData.totalDistance / 25.0).toInt())
                        val currentPoolLengthM = if (lapCount > 0 && workoutData.totalDistance > 0) {
                            workoutData.totalDistance / lapCount
                        } else {
                            tuningConfig.defaultPoolLengthMeters.toDouble()
                        }
                        SwimWorkoutAdjustCard(
                            workoutId = workoutData.id,
                            currentPoolLengthM = currentPoolLengthM,
                            currentLengthCount = lapCount,
                            onAdjust = { newPoolLength, newCount ->
                                repo.recalculateSwimWorkout(workoutData.id, newPoolLength, newCount)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                    if (tuningConfig.enableCardioPowerDynamics && workoutData.cardioPowerDynamics != null) {
                        CardioPowerDynamicsCard(
                            record = workoutData.cardioPowerDynamics,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                    if (workoutData.radarTrafficSummary != null) {
                        RadarTrafficSummaryCard(
                            summary = workoutData.radarTrafficSummary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                    if (activityCarriageTimeline != null && activityCarriageTimeline.segments.isNotEmpty()) {
                        ActivityCarriageTimelineCard(
                            timeline = activityCarriageTimeline,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            WorkoutDetailSectionType.RUNNING_DYNAMICS -> {
                val rdSummary = remember(workoutData, activeScrubPath, tuningConfig) {
                    RunningDynamicsSummary.resolveEffective(workoutData, activeScrubPath)
                        ?.filterVisible(tuningConfig)
                }
                if (rdSummary != null) {
                    Column(modifier = sectionWrapperModifier(section)) {
                        RunningDynamicsSummaryCard(
                            summary = rdSummary,
                            workoutId = workoutData.id,
                            tuningConfig = tuningConfig,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            WorkoutDetailSectionType.DESCRIPTION -> {
                val desc = workoutData.descriptionData
                if (!desc.description.isNullOrBlank() || !desc.goal.isNullOrBlank() || !desc.method.isNullOrBlank()) {
                    Column(modifier = sectionWrapperModifier(section)) {
                        WorkoutDescription(
                            data = desc,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            WorkoutDetailSectionType.EXTREMA -> {
                val visibleExtrema = remember(workoutData.extremaData, tuningConfig) {
                    workoutData.extremaData.filterVisibleRunningDynamics(tuningConfig)
                }
                if (visibleExtrema.dataRows.isNotEmpty()) {
                    Column(modifier = sectionWrapperModifier(section)) {
                        WorkoutExtrema(
                            data = visibleExtrema,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            WorkoutDetailSectionType.ZONES -> {
                if (hrZoneDistribution != null || powerZoneDistribution != null) {
                    Column(
                        modifier = sectionWrapperModifier(section),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        hrZoneDistribution?.let { distribution ->
                            HeartRateZoneDistributionCard(
                                distribution = distribution,
                                displayMode = effectiveHrZoneDisplayMode,
                                onDisplayModeChange = onHrZoneDisplayModeChange,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                        }
                        powerZoneDistribution?.let { distribution ->
                            PowerZoneDistributionCard(
                                distribution = distribution,
                                displayMode = effectivePowerZoneDisplayMode,
                                onDisplayModeChange = onPowerZoneDisplayModeChange,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
            WorkoutDetailSectionType.GRADE_DISTRIBUTION -> {
                gradeZoneDistribution?.let { distribution ->
                    Column(modifier = sectionWrapperModifier(section)) {
                        GradeZoneDistributionCard(
                            distribution = distribution,
                            displayMode = effectiveGradeZoneDisplayMode,
                            onDisplayModeChange = onGradeZoneDisplayModeChange,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            WorkoutDetailSectionType.POWER_CURVE -> {
                if (workoutMmpSnapshot != null && workoutMmpSnapshot.hasSessionPeaks) {
                    Column(modifier = sectionWrapperModifier(section)) {
                        WorkoutMmpCurveCard(
                            snapshot = workoutMmpSnapshot,
                            athleteWeightKg = athleteWeightKg,
                            showDensityHeatmap = showMmpDensityHeatmap,
                            onShowDensityHeatmapChange = onShowMmpDensityHeatmapChange,
                            defaultReferenceMode = defaultMmpReferenceMode,
                            onExcludedFromPrsChange = onExcludedFromPrsChange,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            WorkoutDetailSectionType.HRV -> {
                val hrvPoints = hrvTelemetryPath.ifEmpty { activeScrubPath.orEmpty() }
                if (TelemetryMetricUtils.hasHrvData(hrvPoints)) {
                    val hrvHasHr = remember(hrvPoints) { hrvPoints.any { it.hr != null && it.hr > 0 } }
                    val hrvHasPower = remember(hrvPoints) { hrvPoints.any { it.power != null && it.power > 0 } }
                    val hrvHasPace = remember(hrvPoints) {
                        hrvPoints.any {
                            val speed = it.speedMps
                            speed != null && speed.isFinite() && speed >= HrvScatterMath.MIN_PACE_SPEED_MPS
                        }
                    }
                    var selectedHrvIntensityMode by rememberSaveable(
                        workoutData.id,
                        hrvHasHr,
                        hrvHasPower,
                        hrvHasPace
                    ) {
                        mutableStateOf(
                            HrvScatterMath.defaultIntensityMode(
                                hasHr = hrvHasHr,
                                hasPower = hrvHasPower,
                                hasPace = hrvHasPace
                            )
                        )
                    }
                    Column(
                        modifier = sectionWrapperModifier(section),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HrvAlpha1ScatterCard(
                            points = hrvPoints,
                            isSmoothedStream = isSmoothedStream,
                            dfaA1ThresholdT1 = tuningConfig.dfaA1ThresholdT1,
                            dfaA1ThresholdT2 = tuningConfig.dfaA1ThresholdT2,
                            selectedMode = selectedHrvIntensityMode,
                            onSelectMode = { selectedHrvIntensityMode = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                        val resolvedFtp = configuredFtp ?: powerZoneThresholds?.let { kotlin.math.round(it.z2Max / 0.75).toInt() }
                        val resolvedHrMax = configuredHrMax ?: hrZoneThresholds?.let { kotlin.math.round(it.z2Max / 0.69).toInt() }
                        HrvThresholdSummaryCard(
                            points = hrvPoints,
                            protocolType = workoutData.protocolType,
                            dfaA1ThresholdT1 = tuningConfig.dfaA1ThresholdT1,
                            dfaA1ThresholdT2 = tuningConfig.dfaA1ThresholdT2,
                            configuredFtp = resolvedFtp,
                            configuredHrMax = resolvedHrMax,
                            hrZoneThresholds = hrZoneThresholds,
                            recentSessions = recentSessions,
                            onUpdateFtp = onUpdateFtp,
                            onUpdatePowerThresholds = onUpdatePowerThresholds,
                            onUpdateHrZones = onUpdateHrZones,
                            onCalibrateMader = onCalibrateMader,
                            selectedMode = selectedHrvIntensityMode,
                            onSelectMode = { selectedHrvIntensityMode = it },
                            currentWorkoutId = workoutData.id,
                            currentTimestampMs = workoutData.startTimeS.takeIf { it > 0L }?.let { it * 1000L },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                        HrvDurabilityCard(
                            points = hrvPoints,
                            freshBaseline = workoutData.dfaA1FreshBaseline,
                            lateMean = workoutData.dfaA1LateMean,
                            durabilityDriftPct = workoutData.dfaA1DurabilityDriftPct,
                            precomputedResult = hrvDurabilityResult,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            WorkoutDetailSectionType.LAPS -> {
                if (workoutData.laps.isNotEmpty()) {
                    Column(modifier = sectionWrapperModifier(section)) {
                        WorkoutLaps(
                            laps = workoutData.laps,
                            bSportType = workoutData.bSportType,
                            lapDisplayMode = if (workoutData.laps.size > 1) LapDisplayMode.VISUALIZER_ONLY else LapDisplayMode.TABLE_ONLY,
                            onLapClick = { lap ->
                                onSelectLapNr(if (selectedLapNr == lap.lapNr) null else lap.lapNr)
                                onLapClick?.invoke(lap)
                            },
                            onSplitLapClick = onSplitLapClick,
                            onMoveBoundaryClick = onMoveBoundaryClick,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            WorkoutDetailSectionType.STRAVA -> {
                if (!workoutData.stravaActivityData.isNullOrBlank()) {
                    Column(modifier = sectionWrapperModifier(section)) {
                        StravaActivitySection(
                            rawActivityJson = workoutData.stravaActivityData,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            WorkoutDetailSectionType.PAUSES -> {
                if (pauses.isNotEmpty()) {
                    Column(modifier = sectionWrapperModifier(section)) {
                        WorkoutPausesSection(
                            pauses = pauses,
                            totalElapsedTimeSec = workoutData.totalTimeSec,
                            activeTimeSec = workoutData.activeTimeSec,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
            WorkoutDetailSectionType.EXPORT_STATUS -> {
                if (workoutData.exportStatuses.any { it.hasContent }) {
                    val appContext = LocalContext.current.let { it.applicationContext ?: it }
                    Column(modifier = sectionWrapperModifier(section)) {
                        ExportStatus(
                            exportStatuses = workoutData.exportStatuses,
                            onRetryFailedExports = { group, failedDetails ->
                                val formats = failedDetails.mapNotNull { it.fileFormat }.distinct()
                                if (formats.isNotEmpty()) {
                                    ExportManager.retryFailedExportsAsync(
                                        appContext, workoutData, group.exportType, formats
                                    )
                                }
                            }
                        )
                    }
                }
            }
            WorkoutDetailSectionType.PHOTOS -> {
                if (onPhotoClick != null && onAddPhotos != null && (photos.isNotEmpty() || detailPreferences.showPhotoAddButton)) {
                    Column(modifier = sectionWrapperModifier(section)) {
                        WorkoutPhotoStrip(
                            photos = photos,
                            onPhotoClick = onPhotoClick,
                            onAddPhotos = onAddPhotos,
                            showAddButton = detailPreferences.showPhotoAddButton,
                            thumbnailSize = detailPreferences.photoThumbnailSize
                        )
                    }
                }
            }
            WorkoutDetailSectionType.MAP -> {
                // Pinned in MapDetailLayout top split pane in MODE_B_SPLIT_MAP / MODE_C_FULL_MAP (REQ-UI-408.3)
            }
            WorkoutDetailSectionType.ACTIVITY_CARRIAGE_BAR -> {
                lowerContentScope?.ActivityCarriageBarSection(
                    modifier = lowerScopePositionModifier(section)
                )
            }
            WorkoutDetailSectionType.ELEVATION -> {
                lowerContentScope?.ElevationProfileSection(
                    modifier = lowerScopePositionModifier(section),
                    applyLandscapeToolbarTopPadding = (index == 0)
                )
            }
            WorkoutDetailSectionType.CHARTS -> {
                lowerContentScope?.TelemetryChartsSection(
                    modifier = lowerScopePositionModifier(section),
                    applyLandscapeToolbarTopPadding = (index == 0)
                )
            }
        }
    }
}

internal fun calculateWorkoutDetailMaxCollapsePx(
    isLandscape: Boolean,
    headerHeightPx: Int,
    totalTopChromeHeightPx: Int
): Int = if (isLandscape) totalTopChromeHeightPx else headerHeightPx
