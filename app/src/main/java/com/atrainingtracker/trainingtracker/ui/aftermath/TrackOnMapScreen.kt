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

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.database.WorkoutMmpBenchmarkQueries
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPause
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvDurabilityResult
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.map.LocationMarker
import com.atrainingtracker.trainingtracker.ui.map.MapRoute
import com.atrainingtracker.trainingtracker.ui.map.MapSegment
import com.atrainingtracker.trainingtracker.ui.map.MapTrack
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricType
import com.atrainingtracker.trainingtracker.ui.map.TelemetrySourceSeries
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.zones.HrvSessionThreshold

@Composable
fun TrackOnMapScreen(
    workoutData: WorkoutData,
    modifier: Modifier = Modifier,
    tracks: List<MapTrack> = emptyList(),
    availableTrackTypes: Set<TrackType> = setOf(TrackType.BEST),
    segments: List<MapSegment> = emptyList(),
    routes: List<MapRoute> = emptyList(),
    markers: List<LocationMarker> = emptyList(),
    @Suppress("UnusedParameter") climbs: List<Climb> = emptyList(),
    @Suppress("UnusedParameter") knownLocations: List<KnownLocationItem> = emptyList(),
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
    initialSection: WorkoutDetailSectionType? = null,
    isAftermathLoading: Boolean = false,
    pauses: List<WorkoutPause>? = null,
    photos: List<WorkoutPhotoEntry>? = null
) {
    val bundle = rememberTrackOnMapScreenBundle(
        workoutData = workoutData, tracks = tracks, enabledTrackTypes = enabledTrackTypes,
        telemetryPath = telemetryPath, hrvTelemetryPath = hrvTelemetryPath, showMap = showMap,
        detailPreferences = detailPreferences, tabsConfig = tabsConfig,
        hrZoneDistribution = hrZoneDistribution, powerZoneDistribution = powerZoneDistribution,
        gradeZoneDistribution = gradeZoneDistribution, workoutMmpSnapshot = workoutMmpSnapshot,
        activityCarriageTimeline = activityCarriageTimeline, pauses = pauses, photos = photos,
        initialAutoShareSnapshot = initialAutoShareSnapshot, onChangeCluster = onChangeCluster,
        onUpdateFtp = onUpdateFtp, onUpdatePowerThresholds = onUpdatePowerThresholds,
        onUpdateHrZones = onUpdateHrZones
    )
    TrackOnMapTabbedBody(
        workoutData = workoutData, bundle = bundle, tracks = tracks,
        availableTrackTypes = availableTrackTypes, segments = segments, routes = routes,
        markers = markers, enabledTrackTypes = enabledTrackTypes, onToggleTrackType = onToggleTrackType,
        showTechnicalTracks = showTechnicalTracks, useStatusBarsPadding = useStatusBarsPadding,
        showMap = showMap, onClusterClick = onClusterClick, onEditWorkout = onEditWorkout,
        headerActions = headerActions, hrZoneDistribution = hrZoneDistribution,
        powerZoneDistribution = powerZoneDistribution, gradeZoneDistribution = gradeZoneDistribution,
        hrZoneThresholds = hrZoneThresholds, powerZoneThresholds = powerZoneThresholds,
        hrvTelemetryPath = hrvTelemetryPath, hrvDurabilityResult = hrvDurabilityResult,
        onSaveTabsConfig = onSaveTabsConfig, recentSessions = recentSessions,
        isSmoothedStream = isSmoothedStream, initialAutoShareSnapshot = initialAutoShareSnapshot,
        onSnapshotComplete = onSnapshotComplete, multiSensorOverlays = multiSensorOverlays,
        activityCarriageTimeline = activityCarriageTimeline, workoutMmpSnapshot = workoutMmpSnapshot,
        athleteWeightKg = athleteWeightKg, onToggleExcludeFromPrs = onToggleExcludeFromPrs,
        onDismissSoftPowerAnomaly = onDismissSoftPowerAnomaly, initialSection = initialSection,
        isAftermathLoading = isAftermathLoading, modifier = modifier
    )
}

@Composable
private fun TrackOnMapTabbedBody(
    workoutData: WorkoutData,
    bundle: TrackOnMapScreenBundle,
    tracks: List<MapTrack>,
    availableTrackTypes: Set<TrackType>,
    segments: List<MapSegment>,
    routes: List<MapRoute>,
    markers: List<LocationMarker>,
    enabledTrackTypes: Set<TrackType>,
    onToggleTrackType: (TrackType) -> Unit,
    showTechnicalTracks: Boolean,
    useStatusBarsPadding: Boolean,
    showMap: Boolean,
    onClusterClick: ((Long) -> Unit)?,
    onEditWorkout: ((Long) -> Unit)?,
    headerActions: @Composable RowScope.() -> Unit,
    hrZoneDistribution: ZoneDistributionData?,
    powerZoneDistribution: ZoneDistributionData?,
    gradeZoneDistribution: ZoneDistributionData?,
    hrZoneThresholds: HeartRateZoneThresholds?,
    powerZoneThresholds: PowerZoneThresholds?,
    hrvTelemetryPath: List<PathPoint>,
    hrvDurabilityResult: HrvDurabilityResult?,
    onSaveTabsConfig: ((List<WorkoutDetailTabConfig>) -> Unit)?,
    recentSessions: List<HrvSessionThreshold>,
    isSmoothedStream: Boolean,
    initialAutoShareSnapshot: Boolean,
    onSnapshotComplete: (() -> Unit)?,
    multiSensorOverlays: Map<TelemetryMetricType, List<TelemetrySourceSeries>>,
    activityCarriageTimeline: ActivityCarriageTimeline?,
    workoutMmpSnapshot: WorkoutMmpBenchmarkQueries.Snapshot?,
    athleteWeightKg: Double?,
    onToggleExcludeFromPrs: ((Long, Boolean) -> Unit)?,
    onDismissSoftPowerAnomaly: ((Long) -> Unit)?,
    initialSection: WorkoutDetailSectionType?,
    isAftermathLoading: Boolean,
    modifier: Modifier = Modifier
) {
    TrackOnMapDetailContent(
        workoutData = workoutData, bundle = bundle, availableTrackTypes = availableTrackTypes,
        segments = segments, routes = routes, markers = markers, enabledTrackTypes = enabledTrackTypes,
        onToggleTrackType = onToggleTrackType, showTechnicalTracks = showTechnicalTracks,
        useStatusBarsPadding = useStatusBarsPadding, showMap = showMap, onClusterClick = onClusterClick,
        onEditWorkout = onEditWorkout, headerActions = headerActions, hrZoneDistribution = hrZoneDistribution,
        powerZoneDistribution = powerZoneDistribution, gradeZoneDistribution = gradeZoneDistribution,
        hrZoneThresholds = hrZoneThresholds, powerZoneThresholds = powerZoneThresholds,
        hrvTelemetryPath = hrvTelemetryPath, hrvDurabilityResult = hrvDurabilityResult,
        recentSessions = recentSessions, isSmoothedStream = isSmoothedStream,
        initialAutoShareSnapshot = initialAutoShareSnapshot, onSnapshotComplete = onSnapshotComplete,
        multiSensorOverlays = multiSensorOverlays, activityCarriageTimeline = activityCarriageTimeline,
        workoutMmpSnapshot = workoutMmpSnapshot, athleteWeightKg = athleteWeightKg,
        onToggleExcludeFromPrs = onToggleExcludeFromPrs, onDismissSoftPowerAnomaly = onDismissSoftPowerAnomaly,
        initialSection = initialSection, isAftermathLoading = isAftermathLoading, modifier = modifier
    )
    TrackOnMapModalHost(
        workoutData = workoutData, bundle = bundle, onSaveTabsConfig = onSaveTabsConfig, tracks = tracks,
        availableTrackTypes = availableTrackTypes, enabledTrackTypes = enabledTrackTypes,
        onToggleTrackType = onToggleTrackType, showTechnicalTracks = showTechnicalTracks,
        segments = segments, routes = routes, markers = markers, hrZoneThresholds = hrZoneThresholds,
        powerZoneThresholds = powerZoneThresholds, hrZoneDistribution = hrZoneDistribution,
        powerZoneDistribution = powerZoneDistribution, showMap = showMap
    )
}

@Composable
private fun TrackOnMapDetailContent(
    workoutData: WorkoutData,
    bundle: TrackOnMapScreenBundle,
    availableTrackTypes: Set<TrackType>,
    segments: List<MapSegment>,
    routes: List<MapRoute>,
    markers: List<LocationMarker>,
    enabledTrackTypes: Set<TrackType>,
    onToggleTrackType: (TrackType) -> Unit,
    showTechnicalTracks: Boolean,
    useStatusBarsPadding: Boolean,
    showMap: Boolean,
    onClusterClick: ((Long) -> Unit)?,
    onEditWorkout: ((Long) -> Unit)?,
    headerActions: @Composable RowScope.() -> Unit,
    hrZoneDistribution: ZoneDistributionData?,
    powerZoneDistribution: ZoneDistributionData?,
    gradeZoneDistribution: ZoneDistributionData?,
    hrZoneThresholds: HeartRateZoneThresholds?,
    powerZoneThresholds: PowerZoneThresholds?,
    hrvTelemetryPath: List<PathPoint>,
    hrvDurabilityResult: HrvDurabilityResult?,
    recentSessions: List<HrvSessionThreshold>,
    isSmoothedStream: Boolean,
    initialAutoShareSnapshot: Boolean,
    onSnapshotComplete: (() -> Unit)?,
    multiSensorOverlays: Map<TelemetryMetricType, List<TelemetrySourceSeries>>,
    activityCarriageTimeline: ActivityCarriageTimeline?,
    workoutMmpSnapshot: WorkoutMmpBenchmarkQueries.Snapshot?,
    athleteWeightKg: Double?,
    onToggleExcludeFromPrs: ((Long, Boolean) -> Unit)?,
    onDismissSoftPowerAnomaly: ((Long) -> Unit)?,
    initialSection: WorkoutDetailSectionType?,
    isAftermathLoading: Boolean,
    modifier: Modifier = Modifier
) {
    val p = bundle.prefs
    val ui = bundle.uiState
    val ps = bundle.pauseState
    val cb = bundle.callbacks
    val ds = ui.dialogStates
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
        renderThemeOverride = bundle.sessionRenderThemeOverrideState.value,
        onShowMmpDensityHeatmapChange = cb.onToggleMmpDensityHeatmap,
        defaultMmpReferenceMode = p.defaultMmpReferenceMode, pauses = ps.loadedPauses,
        onExcludedFromPrsChange = onToggleExcludeFromPrs?.let { fn -> { ex -> fn(workoutData.id, ex) } },
        onDismissSoftPowerAnomaly = onDismissSoftPowerAnomaly?.let { fn -> { fn(workoutData.id) } },
        photosOverride = bundle.photoState.loadedPhotos,
        onPhotosRefreshRequested = bundle.photoState.onRefreshPhotos,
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
        mapTopEndActions = {
            WorkoutMapTopEndActions(
                canInteractWithMap, initialAutoShareSnapshot, showTechnicalTracks,
                availableTrackTypes, enabledTrackTypes, onToggleTrackType, ps, ui.openFullscreenMap,
                bundle.resolvedDisplayTheme
            ) { bundle.sessionRenderThemeOverrideState.value = it }
        },
        onMapClick = buildWorkoutMapClickHandler(canInteractWithMap, ps, ui.openFullscreenMap),
        onSplitLapClick = { ui.openCreateLapSheet(null) },
        onMoveBoundaryClick = { ui.openMoveBoundarySheet(it) },
        onCreateLapClick = { d -> ui.openCreateLapSheet(findSplitIndex(ui.activeScrubPath, d)) },
        onLapClick = { ui.selectLapForEditing(it) }, modifier = modifier
    )
}
