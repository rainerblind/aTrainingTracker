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

import android.net.Uri
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.ui.components.workoutheader.WorkoutHeader
import com.atrainingtracker.trainingtracker.ui.map.MapDetailAnalyticsOptions
import com.atrainingtracker.trainingtracker.ui.map.MapDetailDisplayOptions
import com.atrainingtracker.trainingtracker.ui.map.MapDetailInteractionCallbacks
import com.atrainingtracker.trainingtracker.ui.map.MapDetailLayout
import com.atrainingtracker.trainingtracker.ui.map.MapDetailLowerContentScope
import com.atrainingtracker.trainingtracker.ui.map.MapZoomFocus
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun WorkoutDetailTabPage(
    pageIndex: Int,
    tab: WorkoutDetailTabConfig,
    state: WorkoutDetailContainerState,
    props: WorkoutDetailRenderProps,
    onSnapshotComplete: () -> Unit,
    onAddPhotos: (List<Uri>) -> Unit,
    onInteractiveCanvasTouch: (Boolean) -> Unit
) {
    val tabState = rememberWorkoutDetailTabDerivedState(
        tab = tab,
        availability = props.availability,
        detailPreferences = props.detailPreferences,
        hasAltitudeData = props.hasAltitudeData,
        activityCarriageTimeline = props.activityCarriageTimeline
    )
    val pageScrollState = rememberScrollState()
    var scrollViewportRootY by remember(pageIndex, props.workoutData.id) { mutableStateOf<Float?>(null) }
    val sectionRootYMap = remember(pageIndex, props.workoutData.id) {
        mutableStateMapOf<WorkoutDetailSectionType, Float>()
    }
    val pendingScrollSection = state.pendingScrollSectionState.value
    WorkoutDetailPageScrollEffects(
        pageIndex = pageIndex,
        workoutDataId = props.workoutData.id,
        initialSection = props.initialSection,
        pagerState = state.pagerState,
        pageScrollState = pageScrollState,
        orderedLowerSections = tabState.orderedLowerSections,
        pendingTargetTabSection = state.pendingTargetTabSectionState.value,
        pendingScrollSection = pendingScrollSection,
        onClearPendingScrollSection = { state.pendingScrollSectionState.value = null },
        scrollViewportRootY = scrollViewportRootY,
        sectionRootYMap = sectionRootYMap,
        isTabsConfigReady = props.isTabsConfigReady,
        isSectionDataLoading = props.isSectionDataLoading
    )
    val renderOrderedSections: @Composable (MapDetailLowerContentScope?) -> Unit = { lowerScope ->
        RenderWorkoutDetailOrderedSections(
            orderedLowerSections = tabState.orderedLowerSections,
            state = state,
            props = props,
            lowerScope = lowerScope,
            onAddPhotos = onAddPhotos,
            onSectionPositioned = { sec, y ->
                if (pendingScrollSection != null && sectionRootYMap[sec] != y) {
                    sectionRootYMap[sec] = y
                }
            }
        )
    }
    DispatchWorkoutDetailTabMode(
        tabState = tabState,
        props = props,
        onInteractiveCanvasTouch = onInteractiveCanvasTouch,
        onSnapshotComplete = onSnapshotComplete,
        onViewportPositioned = { y ->
            if (pendingScrollSection != null && scrollViewportRootY != y) {
                scrollViewportRootY = y
            }
        },
        externalSnapshotTrigger = (pageIndex == state.mapTabIndex) && state.triggerMapSnapshotState.value,
        renderOrderedSections = renderOrderedSections,
        pageScrollState = pageScrollState
    )
}

@Composable
private fun RenderWorkoutDetailOrderedSections(
    orderedLowerSections: List<WorkoutDetailSectionType>,
    state: WorkoutDetailContainerState,
    props: WorkoutDetailRenderProps,
    lowerScope: MapDetailLowerContentScope?,
    onAddPhotos: (List<Uri>) -> Unit,
    onSectionPositioned: (WorkoutDetailSectionType, Float) -> Unit
) {
    RenderWorkoutDetailCardSections(
        sections = orderedLowerSections, workoutData = props.workoutData,
        raceResult = state.effectiveRaceResult, tuningConfig = props.tuningConfig,
        detailPreferences = props.detailPreferences, selectedLapNr = props.selectedLapNr,
        onSelectLapNr = props.onSelectLapNr, hrZoneDistribution = props.hrZoneDistribution,
        powerZoneDistribution = props.powerZoneDistribution,
        gradeZoneDistribution = props.gradeZoneDistribution,
        effectiveHrZoneDisplayMode = props.effectiveHrZoneDisplayMode,
        effectivePowerZoneDisplayMode = props.effectivePowerZoneDisplayMode,
        effectiveGradeZoneDisplayMode = props.effectiveGradeZoneDisplayMode,
        onHrZoneDisplayModeChange = props.onHrZoneDisplayModeChange,
        onPowerZoneDisplayModeChange = props.onPowerZoneDisplayModeChange,
        onGradeZoneDisplayModeChange = props.onGradeZoneDisplayModeChange,
        activeScrubPath = props.activeScrubPath, hrvTelemetryPath = props.hrvTelemetryPath,
        hrvDurabilityResult = props.hrvDurabilityResult, photos = state.workoutPhotos,
        onPhotoClick = { state.activePreviewPhotoState.value = it },
        onSplitLapClick = props.onSplitLapClick, onMoveBoundaryClick = props.onMoveBoundaryClick,
        onLapClick = props.onLapClick, hrZoneThresholds = props.hrZoneThresholds,
        powerZoneThresholds = props.powerZoneThresholds, configuredFtp = props.configuredFtp,
        configuredHrMax = props.configuredHrMax, recentSessions = props.recentSessions,
        isSmoothedStream = props.isSmoothedStream,
        activityCarriageTimeline = props.activityCarriageTimeline,
        workoutMmpSnapshot = props.workoutMmpSnapshot, athleteWeightKg = props.athleteWeightKg,
        showMmpDensityHeatmap = props.showMmpDensityHeatmap,
        onShowMmpDensityHeatmapChange = props.onShowMmpDensityHeatmapChange,
        defaultMmpReferenceMode = props.defaultMmpReferenceMode,
        onExcludedFromPrsChange = props.onExcludedFromPrsChange, pauses = props.pauses,
        onUpdateFtp = props.onUpdateFtp, onUpdatePowerThresholds = props.onUpdatePowerThresholds,
        onUpdateHrZones = props.onUpdateHrZones, onCalibrateMader = props.onCalibrateMader,
        onAddPhotos = onAddPhotos, lowerContentScope = lowerScope,
        onSectionPositioned = onSectionPositioned
    )
}

private data class WorkoutDetailTabDerivedState(
    val effectiveMode: WorkoutDetailTabLayoutMode,
    val tabHasActivityCarriageBar: Boolean,
    val tabHasElevation: Boolean,
    val tabHasCharts: Boolean,
    val orderedLowerSections: List<WorkoutDetailSectionType>,
    val usesCustomOrderedLowerPane: Boolean
)

@Composable
private fun rememberWorkoutDetailTabDerivedState(
    tab: WorkoutDetailTabConfig,
    availability: WorkoutDetailSectionAvailability,
    detailPreferences: WorkoutDetailPreferences,
    hasAltitudeData: Boolean,
    activityCarriageTimeline: ActivityCarriageTimeline?
): WorkoutDetailTabDerivedState {
    val effectiveMode = tab.effectiveLayoutMode(availability, detailPreferences)
    val activeSections = remember(tab, availability, detailPreferences) {
        tab.normalizedSections.filter { availability.isSectionActive(it, detailPreferences) }
    }
    val hasCarriageTimelineData = activityCarriageTimeline != null && activityCarriageTimeline.segments.isNotEmpty()
    val tabHasActivityCarriageBar = WorkoutDetailSectionType.ACTIVITY_CARRIAGE_BAR in activeSections &&
        hasCarriageTimelineData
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
    return WorkoutDetailTabDerivedState(
        effectiveMode = effectiveMode,
        tabHasActivityCarriageBar = tabHasActivityCarriageBar,
        tabHasElevation = tabHasElevation,
        tabHasCharts = tabHasCharts,
        orderedLowerSections = orderedLowerSections,
        usesCustomOrderedLowerPane = usesCustomOrderedLowerPane
    )
}

@Composable
private fun DispatchWorkoutDetailTabMode(
    tabState: WorkoutDetailTabDerivedState,
    props: WorkoutDetailRenderProps,
    onInteractiveCanvasTouch: (Boolean) -> Unit,
    onSnapshotComplete: () -> Unit,
    onViewportPositioned: (Float) -> Unit,
    externalSnapshotTrigger: Boolean,
    renderOrderedSections: @Composable (MapDetailLowerContentScope?) -> Unit,
    pageScrollState: ScrollState
) {
    val snapshotHeader: @Composable () -> Unit = { WorkoutDetailSnapshotHeader(props.workoutData) }
    when (tabState.effectiveMode) {
        WorkoutDetailTabLayoutMode.MODE_C_FULL_MAP -> WorkoutDetailModeCFullMapLayout(
            props = props,
            snapshotHeader = snapshotHeader,
            onInteractiveCanvasTouch = onInteractiveCanvasTouch,
            onSnapshotComplete = onSnapshotComplete,
            externalSnapshotTrigger = externalSnapshotTrigger
        )
        WorkoutDetailTabLayoutMode.MODE_B_SPLIT_MAP -> WorkoutDetailAnalyticsMapLayout(
            showMap = true,
            tabState = tabState,
            props = props,
            snapshotHeader = snapshotHeader,
            onInteractiveCanvasTouch = onInteractiveCanvasTouch,
            onSnapshotComplete = onSnapshotComplete,
            onViewportPositioned = onViewportPositioned,
            externalSnapshotTrigger = externalSnapshotTrigger,
            renderOrderedSections = renderOrderedSections,
            pageScrollState = pageScrollState
        )
        WorkoutDetailTabLayoutMode.MODE_A_CARD_SCROLL -> if (
            tabState.tabHasActivityCarriageBar || tabState.tabHasElevation || tabState.tabHasCharts
        ) {
            WorkoutDetailAnalyticsMapLayout(
                showMap = false,
                tabState = tabState,
                props = props,
                snapshotHeader = snapshotHeader,
                onInteractiveCanvasTouch = onInteractiveCanvasTouch,
                onSnapshotComplete = onSnapshotComplete,
                onViewportPositioned = onViewportPositioned,
                externalSnapshotTrigger = externalSnapshotTrigger,
                renderOrderedSections = renderOrderedSections,
                pageScrollState = pageScrollState
            )
        } else {
            WorkoutDetailModeACardColumn(
                pageScrollState = pageScrollState,
                onViewportPositioned = onViewportPositioned,
                onInteractiveCanvasTouch = onInteractiveCanvasTouch,
                renderOrderedSections = renderOrderedSections
            )
        }
    }
}

@Composable
private fun WorkoutDetailModeCFullMapLayout(
    props: WorkoutDetailRenderProps,
    snapshotHeader: @Composable () -> Unit,
    onInteractiveCanvasTouch: (Boolean) -> Unit,
    onSnapshotComplete: () -> Unit,
    externalSnapshotTrigger: Boolean
) {
    val workoutData = props.workoutData
    MapDetailLayout(
        bSportType = workoutData.bSportType, zoomFocus = MapZoomFocus.FIT_PRIMARY,
        activeScrubPath = props.activeScrubPath, header = snapshotHeader,
        mapContent = props.mapContent, overlay = props.mapOverlay, modifier = Modifier.fillMaxSize(),
        displayOptions = MapDetailDisplayOptions(
            useStatusBarsPadding = false, isBottomSheet = false, showHeader = false,
            showMap = true, showElevationProfile = false, showTelemetryCharts = false,
            showElevationHistogram = true, showFloatingShareButton = false,
            sportTypeId = workoutData.sportId, renderThemeOverride = props.renderThemeOverride
        ),
        analyticsOptions = MapDetailAnalyticsOptions(
            minAltitudeOverride = workoutData.minAltitude, maxAltitudeOverride = workoutData.maxAltitude,
            hrZoneDistribution = props.hrZoneDistribution, powerZoneDistribution = props.powerZoneDistribution,
            hrZoneDisplayMode = props.effectiveHrZoneDisplayMode,
            powerZoneDisplayMode = props.effectivePowerZoneDisplayMode,
            externalScrubDistance = props.externalScrubDistance, hrZoneThresholds = props.hrZoneThresholds,
            powerZoneThresholds = props.powerZoneThresholds, workoutData = workoutData
        ),
        callbacks = MapDetailInteractionCallbacks(
            onMapClick = props.onMapClick, onCreateLapClick = props.onCreateLapClick,
            onInteractiveCanvasTouch = onInteractiveCanvasTouch, onSnapshotComplete = onSnapshotComplete,
            onScrubDistanceChange = props.onScrubDistanceChange
        ),
        topEndActions = props.mapTopEndActions, externalSnapshotTrigger = externalSnapshotTrigger
    )
}

@Composable
private fun WorkoutDetailAnalyticsMapLayout(
    showMap: Boolean,
    tabState: WorkoutDetailTabDerivedState,
    props: WorkoutDetailRenderProps,
    snapshotHeader: @Composable () -> Unit,
    onInteractiveCanvasTouch: (Boolean) -> Unit,
    onSnapshotComplete: () -> Unit,
    onViewportPositioned: (Float) -> Unit,
    externalSnapshotTrigger: Boolean,
    renderOrderedSections: @Composable (MapDetailLowerContentScope?) -> Unit,
    pageScrollState: ScrollState
) {
    val workoutData = props.workoutData
    MapDetailLayout(
        bSportType = workoutData.bSportType, zoomFocus = MapZoomFocus.FIT_PRIMARY,
        activeScrubPath = props.activeScrubPath, header = snapshotHeader,
        mapContent = if (showMap) props.mapContent else ({}),
        overlay = if (showMap) props.mapOverlay else ({}),
        modifier = Modifier.fillMaxSize(),
        displayOptions = MapDetailDisplayOptions(
            useStatusBarsPadding = false, isBottomSheet = false, showHeader = false, showMap = showMap,
            showElevationProfile = tabState.tabHasElevation, showTelemetryCharts = tabState.tabHasCharts,
            showElevationHistogram = true, showFloatingShareButton = false,
            showActivityCarriageBar = tabState.tabHasActivityCarriageBar,
            sportTypeId = workoutData.sportId,
            renderThemeOverride = if (showMap) props.renderThemeOverride else null
        ),
        analyticsOptions = MapDetailAnalyticsOptions(
            minAltitudeOverride = workoutData.minAltitude, maxAltitudeOverride = workoutData.maxAltitude,
            hrZoneDistribution = props.hrZoneDistribution, powerZoneDistribution = props.powerZoneDistribution,
            hrZoneDisplayMode = props.effectiveHrZoneDisplayMode,
            powerZoneDisplayMode = props.effectivePowerZoneDisplayMode,
            externalScrubDistance = props.externalScrubDistance, hrZoneThresholds = props.hrZoneThresholds,
            powerZoneThresholds = props.powerZoneThresholds, workoutData = workoutData,
            multiSensorOverlays = props.multiSensorOverlays, hiddenCharts = props.hiddenCharts,
            chartOrder = props.chartOrder, activityCarriageTimeline = props.activityCarriageTimeline
        ),
        callbacks = MapDetailInteractionCallbacks(
            onMapClick = if (showMap) props.onMapClick else null,
            onCreateLapClick = props.onCreateLapClick,
            onInteractiveCanvasTouch = onInteractiveCanvasTouch, onSnapshotComplete = onSnapshotComplete,
            onToggleChartVisibility = props.onToggleChartVisibility, onChartOrderChange = props.onChartOrderChange,
            onResetChartOrder = props.onResetChartOrder,
            onLowerScrollViewportPositioned = onViewportPositioned,
            onScrubDistanceChange = props.onScrubDistanceChange
        ),
        topEndActions = if (showMap) props.mapTopEndActions else null,
        externalSnapshotTrigger = externalSnapshotTrigger,
        customLowerContent = if (tabState.usesCustomOrderedLowerPane) {
            { renderOrderedSections(this) }
        } else {
            null
        },
        lowerScrollState = pageScrollState
    )
}

@Composable
private fun WorkoutDetailModeACardColumn(
    pageScrollState: ScrollState,
    onViewportPositioned: (Float) -> Unit,
    onInteractiveCanvasTouch: (Boolean) -> Unit,
    renderOrderedSections: @Composable (MapDetailLowerContentScope?) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords -> onViewportPositioned(coords.positionInRoot().y) }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        onInteractiveCanvasTouch(false)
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

@Composable
private fun WorkoutDetailSnapshotHeader(workoutData: WorkoutData) {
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

@Composable
private fun WorkoutDetailPageScrollEffects(
    pageIndex: Int,
    workoutDataId: Long,
    initialSection: WorkoutDetailSectionType?,
    pagerState: PagerState,
    pageScrollState: ScrollState,
    orderedLowerSections: List<WorkoutDetailSectionType>,
    pendingTargetTabSection: WorkoutDetailSectionType?,
    pendingScrollSection: WorkoutDetailSectionType?,
    onClearPendingScrollSection: () -> Unit,
    scrollViewportRootY: Float?,
    sectionRootYMap: Map<WorkoutDetailSectionType, Float>,
    isTabsConfigReady: Boolean,
    isSectionDataLoading: Boolean
) {
    LaunchedEffect(pageScrollState, workoutDataId, initialSection) {
        snapshotFlow { pageScrollState.isScrollInProgress }.collect { isScrolling ->
            if (isScrolling && pendingScrollSection != null) onClearPendingScrollSection()
        }
    }
    WorkoutDetailPendingScrollEffect(
        pageIndex = pageIndex, workoutDataId = workoutDataId, initialSection = initialSection,
        pagerState = pagerState, pageScrollState = pageScrollState,
        orderedLowerSections = orderedLowerSections, pendingTargetTabSection = pendingTargetTabSection,
        pendingScrollSection = pendingScrollSection, onClearPendingScrollSection = onClearPendingScrollSection,
        scrollViewportRootY = scrollViewportRootY, sectionRootYMap = sectionRootYMap,
        isTabsConfigReady = isTabsConfigReady, isSectionDataLoading = isSectionDataLoading
    )
}

private enum class PendingScrollDecision {
    PROCEED,
    CLEAR_AND_STOP,
    WAIT
}

private fun evaluatePendingScrollDecision(
    targetScroll: WorkoutDetailSectionType,
    orderedLowerSections: List<WorkoutDetailSectionType>,
    hasViewportY: Boolean,
    hasTargetSectionY: Boolean,
    isSectionDataLoading: Boolean
): PendingScrollDecision {
    val sectionIndex = orderedLowerSections.indexOf(targetScroll)
    return when {
        sectionIndex < 0 -> if (isSectionDataLoading) {
            PendingScrollDecision.WAIT
        } else {
            PendingScrollDecision.CLEAR_AND_STOP
        }
        sectionIndex == 0 -> PendingScrollDecision.CLEAR_AND_STOP
        !hasViewportY || !hasTargetSectionY -> PendingScrollDecision.WAIT
        else -> PendingScrollDecision.PROCEED
    }
}

@Composable
private fun WorkoutDetailPendingScrollEffect(
    pageIndex: Int,
    workoutDataId: Long,
    initialSection: WorkoutDetailSectionType?,
    pagerState: PagerState,
    pageScrollState: ScrollState,
    orderedLowerSections: List<WorkoutDetailSectionType>,
    pendingTargetTabSection: WorkoutDetailSectionType?,
    pendingScrollSection: WorkoutDetailSectionType?,
    onClearPendingScrollSection: () -> Unit,
    scrollViewportRootY: Float?,
    sectionRootYMap: Map<WorkoutDetailSectionType, Float>,
    isTabsConfigReady: Boolean,
    isSectionDataLoading: Boolean
) {
    val pageCoroutineScope = rememberCoroutineScope()
    val hasTargetSectionY = pendingScrollSection != null && sectionRootYMap.containsKey(pendingScrollSection)
    val hasViewportY = scrollViewportRootY != null
    LaunchedEffect(
        pageIndex, workoutDataId, initialSection, pagerState.currentPage,
        pendingTargetTabSection, pendingScrollSection, hasTargetSectionY,
        hasViewportY, isTabsConfigReady, isSectionDataLoading
    ) {
        val targetScroll = pendingScrollSection ?: return@LaunchedEffect
        if (pendingTargetTabSection != null || pagerState.currentPage != pageIndex || !isTabsConfigReady) {
            return@LaunchedEffect
        }
        val decision = evaluatePendingScrollDecision(
            targetScroll = targetScroll,
            orderedLowerSections = orderedLowerSections,
            hasViewportY = hasViewportY,
            hasTargetSectionY = hasTargetSectionY,
            isSectionDataLoading = isSectionDataLoading
        )
        if (decision == PendingScrollDecision.CLEAR_AND_STOP) {
            onClearPendingScrollSection()
            return@LaunchedEffect
        }
        if (decision == PendingScrollDecision.WAIT) return@LaunchedEffect
        withFrameNanos { }
        val finalViewportY = scrollViewportRootY ?: return@LaunchedEffect
        val finalSectionY = sectionRootYMap[targetScroll] ?: return@LaunchedEffect
        if (pendingScrollSection != targetScroll || pageScrollState.isScrollInProgress) return@LaunchedEffect
        val delta = (finalSectionY - finalViewportY).roundToInt()
        val targetOffset = (pageScrollState.value + delta).coerceIn(0, pageScrollState.maxValue)
        onClearPendingScrollSection()
        if (targetOffset != pageScrollState.value) {
            pageCoroutineScope.launch { pageScrollState.animateScrollTo(targetOffset) }
        }
    }
}
