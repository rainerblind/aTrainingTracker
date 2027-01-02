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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.database.WorkoutMmpBenchmarkQueries
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPause
import com.atrainingtracker.trainingtracker.exporter.ExportManager
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.photos.WorkoutPhotoStrip
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvDurabilityResult
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.MmpReferenceMode
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.WorkoutPausesSection
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.GradeZoneDistributionCard
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.components.export.ExportStatus
import com.atrainingtracker.trainingtracker.ui.components.strava.StravaActivitySection
import com.atrainingtracker.trainingtracker.ui.components.workoutdescription.WorkoutDescription
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.WorkoutExtrema
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.LapDisplayMode
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.WorkoutLaps
import com.atrainingtracker.trainingtracker.ui.map.MapDetailLowerContentScope
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.zones.HrvSessionThreshold

/**
 * Renders the scrollable Workout Detail sections (including synchronized [WorkoutDetailSectionType.ELEVATION]
 * and [WorkoutDetailSectionType.CHARTS] via [lowerContentScope]) in their exact configured order
 * (`REQ-UI-408.1`, `REQ-UI-408.3`, `REQ-UI-2795` / `ATT-9508`).
 */
@Composable
internal fun RenderWorkoutDetailCardSections(
    sections: List<WorkoutDetailSectionType>,
    workoutData: WorkoutData,
    raceResult: RaceResult? = null,
    tuningConfig: TuningConfig,
    detailPreferences: WorkoutDetailPreferences = WorkoutDetailPreferences(),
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
    activeScrubPath: List<PathPoint>? = null,
    hrvTelemetryPath: List<PathPoint> = emptyList(),
    hrvDurabilityResult: HrvDurabilityResult? = null,
    photos: List<WorkoutPhotoEntry> = emptyList(),
    onPhotoClick: ((WorkoutPhotoEntry) -> Unit)? = null,
    onAddPhotos: ((List<Uri>) -> Unit)? = null,
    onSplitLapClick: (() -> Unit)? = null,
    onMoveBoundaryClick: ((boundaryLapNr: Long) -> Unit)? = null,
    onLapClick: ((LapData) -> Unit)? = null,
    activityCarriageTimeline: ActivityCarriageTimeline? = null,
    workoutMmpSnapshot: WorkoutMmpBenchmarkQueries.Snapshot? = null,
    athleteWeightKg: Double? = null,
    showMmpDensityHeatmap: Boolean? = null,
    onShowMmpDensityHeatmapChange: ((Boolean) -> Unit)? = null,
    defaultMmpReferenceMode: MmpReferenceMode? = null,
    onExcludedFromPrsChange: ((Boolean) -> Unit)? = null,
    pauses: List<WorkoutPause> = emptyList(),
    lowerContentScope: MapDetailLowerContentScope? = null,
    onSectionPositioned: ((WorkoutDetailSectionType, Float) -> Unit)? = null
) {
    val wrapModifier: (WorkoutDetailSectionType) -> Modifier = { sec ->
        buildSectionWrapperModifier(sec, onSectionPositioned)
    }
    val lowerScopePosModifier: (WorkoutDetailSectionType) -> Modifier = { sec ->
        buildPositionOnlyModifier(sec, onSectionPositioned)
    }
    sections.forEachIndexed { index, section ->
        RenderSingleWorkoutDetailSection(
            section = section, index = index, wrapModifier = wrapModifier,
            lowerScopePosModifier = lowerScopePosModifier, workoutData = workoutData,
            raceResult = raceResult, tuningConfig = tuningConfig, detailPreferences = detailPreferences,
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
            activeScrubPath = activeScrubPath, hrvTelemetryPath = hrvTelemetryPath,
            hrvDurabilityResult = hrvDurabilityResult, photos = photos,
            onPhotoClick = onPhotoClick, onAddPhotos = onAddPhotos,
            onSplitLapClick = onSplitLapClick, onMoveBoundaryClick = onMoveBoundaryClick,
            onLapClick = onLapClick, activityCarriageTimeline = activityCarriageTimeline,
            workoutMmpSnapshot = workoutMmpSnapshot, athleteWeightKg = athleteWeightKg,
            showMmpDensityHeatmap = showMmpDensityHeatmap,
            onShowMmpDensityHeatmapChange = onShowMmpDensityHeatmapChange,
            defaultMmpReferenceMode = defaultMmpReferenceMode,
            onExcludedFromPrsChange = onExcludedFromPrsChange, pauses = pauses,
            lowerContentScope = lowerContentScope
        )
    }
}

@Composable
private fun RenderSingleWorkoutDetailSection(
    section: WorkoutDetailSectionType,
    index: Int,
    wrapModifier: (WorkoutDetailSectionType) -> Modifier,
    lowerScopePosModifier: (WorkoutDetailSectionType) -> Modifier,
    workoutData: WorkoutData,
    raceResult: RaceResult?,
    tuningConfig: TuningConfig,
    detailPreferences: WorkoutDetailPreferences,
    selectedLapNr: Long?,
    onSelectLapNr: (Long?) -> Unit,
    hrZoneDistribution: ZoneDistributionData?,
    powerZoneDistribution: ZoneDistributionData?,
    gradeZoneDistribution: ZoneDistributionData?,
    effectiveHrZoneDisplayMode: ZoneCardDisplayMode,
    effectivePowerZoneDisplayMode: ZoneCardDisplayMode,
    effectiveGradeZoneDisplayMode: ZoneCardDisplayMode,
    onHrZoneDisplayModeChange: (ZoneCardDisplayMode) -> Unit,
    onPowerZoneDisplayModeChange: (ZoneCardDisplayMode) -> Unit,
    onGradeZoneDisplayModeChange: (ZoneCardDisplayMode) -> Unit,
    hrZoneThresholds: HeartRateZoneThresholds?,
    powerZoneThresholds: PowerZoneThresholds?,
    configuredFtp: Int?,
    configuredHrMax: Int?,
    recentSessions: List<HrvSessionThreshold>,
    isSmoothedStream: Boolean,
    onUpdateFtp: ((Int) -> Unit)?,
    onUpdatePowerThresholds: ((Int, Int?) -> Unit)?,
    onUpdateHrZones: ((Int, Int) -> Unit)?,
    onCalibrateMader: ((Int?, Int?) -> Unit)?,
    activeScrubPath: List<PathPoint>?,
    hrvTelemetryPath: List<PathPoint>,
    hrvDurabilityResult: HrvDurabilityResult?,
    photos: List<WorkoutPhotoEntry>,
    onPhotoClick: ((WorkoutPhotoEntry) -> Unit)?,
    onAddPhotos: ((List<Uri>) -> Unit)?,
    onSplitLapClick: (() -> Unit)?,
    onMoveBoundaryClick: ((boundaryLapNr: Long) -> Unit)?,
    onLapClick: ((LapData) -> Unit)?,
    activityCarriageTimeline: ActivityCarriageTimeline?,
    workoutMmpSnapshot: WorkoutMmpBenchmarkQueries.Snapshot?,
    athleteWeightKg: Double?,
    showMmpDensityHeatmap: Boolean?,
    onShowMmpDensityHeatmapChange: ((Boolean) -> Unit)?,
    defaultMmpReferenceMode: MmpReferenceMode?,
    onExcludedFromPrsChange: ((Boolean) -> Unit)?,
    pauses: List<WorkoutPause>,
    lowerContentScope: MapDetailLowerContentScope?
) {
    when (section) {
        WorkoutDetailSectionType.RPE_AND_FEEL,
        WorkoutDetailSectionType.DETAILS,
        WorkoutDetailSectionType.RUNNING_DYNAMICS,
        WorkoutDetailSectionType.DESCRIPTION,
        WorkoutDetailSectionType.EXTREMA,
        WorkoutDetailSectionType.ZONES,
        WorkoutDetailSectionType.GRADE_DISTRIBUTION,
        WorkoutDetailSectionType.POWER_CURVE,
        WorkoutDetailSectionType.HRV -> RenderWorkoutDetailPrimarySection(
            section = section, wrapModifier = wrapModifier, workoutData = workoutData,
            raceResult = raceResult, tuningConfig = tuningConfig,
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
            activeScrubPath = activeScrubPath, hrvTelemetryPath = hrvTelemetryPath,
            hrvDurabilityResult = hrvDurabilityResult, activityCarriageTimeline = activityCarriageTimeline,
            workoutMmpSnapshot = workoutMmpSnapshot, athleteWeightKg = athleteWeightKg,
            showMmpDensityHeatmap = showMmpDensityHeatmap,
            onShowMmpDensityHeatmapChange = onShowMmpDensityHeatmapChange,
            defaultMmpReferenceMode = defaultMmpReferenceMode,
            onExcludedFromPrsChange = onExcludedFromPrsChange
        )
        else -> RenderWorkoutDetailTrailingSection(
            section = section, index = index, wrapModifier = wrapModifier,
            lowerScopePosModifier = lowerScopePosModifier, workoutData = workoutData,
            detailPreferences = detailPreferences, selectedLapNr = selectedLapNr,
            onSelectLapNr = onSelectLapNr, photos = photos, onPhotoClick = onPhotoClick,
            onAddPhotos = onAddPhotos, onSplitLapClick = onSplitLapClick,
            onMoveBoundaryClick = onMoveBoundaryClick, onLapClick = onLapClick,
            pauses = pauses, lowerContentScope = lowerContentScope
        )
    }
}

@Composable
private fun RenderWorkoutDetailPrimarySection(
    section: WorkoutDetailSectionType,
    wrapModifier: (WorkoutDetailSectionType) -> Modifier,
    workoutData: WorkoutData,
    raceResult: RaceResult?,
    tuningConfig: TuningConfig,
    hrZoneDistribution: ZoneDistributionData?,
    powerZoneDistribution: ZoneDistributionData?,
    gradeZoneDistribution: ZoneDistributionData?,
    effectiveHrZoneDisplayMode: ZoneCardDisplayMode,
    effectivePowerZoneDisplayMode: ZoneCardDisplayMode,
    effectiveGradeZoneDisplayMode: ZoneCardDisplayMode,
    onHrZoneDisplayModeChange: (ZoneCardDisplayMode) -> Unit,
    onPowerZoneDisplayModeChange: (ZoneCardDisplayMode) -> Unit,
    onGradeZoneDisplayModeChange: (ZoneCardDisplayMode) -> Unit,
    hrZoneThresholds: HeartRateZoneThresholds?,
    powerZoneThresholds: PowerZoneThresholds?,
    configuredFtp: Int?,
    configuredHrMax: Int?,
    recentSessions: List<HrvSessionThreshold>,
    isSmoothedStream: Boolean,
    onUpdateFtp: ((Int) -> Unit)?,
    onUpdatePowerThresholds: ((Int, Int?) -> Unit)?,
    onUpdateHrZones: ((Int, Int) -> Unit)?,
    onCalibrateMader: ((Int?, Int?) -> Unit)?,
    activeScrubPath: List<PathPoint>?,
    hrvTelemetryPath: List<PathPoint>,
    hrvDurabilityResult: HrvDurabilityResult?,
    activityCarriageTimeline: ActivityCarriageTimeline?,
    workoutMmpSnapshot: WorkoutMmpBenchmarkQueries.Snapshot?,
    athleteWeightKg: Double?,
    showMmpDensityHeatmap: Boolean?,
    onShowMmpDensityHeatmapChange: ((Boolean) -> Unit)?,
    defaultMmpReferenceMode: MmpReferenceMode?,
    onExcludedFromPrsChange: ((Boolean) -> Unit)?
) {
    when (section) {
        WorkoutDetailSectionType.RPE_AND_FEEL -> WorkoutDetailRpeSection(
            workoutData = workoutData, modifier = wrapModifier(section)
        )
        WorkoutDetailSectionType.DETAILS -> WorkoutDetailDetailsSection(
            workoutData = workoutData, raceResult = raceResult, tuningConfig = tuningConfig,
            activeScrubPath = activeScrubPath, activityCarriageTimeline = activityCarriageTimeline,
            modifier = wrapModifier(section)
        )
        WorkoutDetailSectionType.RUNNING_DYNAMICS -> WorkoutDetailRunningDynamicsSection(
            workoutData = workoutData, activeScrubPath = activeScrubPath,
            tuningConfig = tuningConfig, modifier = wrapModifier(section)
        )
        WorkoutDetailSectionType.DESCRIPTION -> WorkoutDetailDescriptionSection(
            workoutData = workoutData, modifier = wrapModifier(section)
        )
        WorkoutDetailSectionType.EXTREMA -> WorkoutDetailExtremaSection(
            workoutData = workoutData, tuningConfig = tuningConfig, modifier = wrapModifier(section)
        )
        WorkoutDetailSectionType.ZONES -> WorkoutDetailZonesSection(
            hrZoneDistribution = hrZoneDistribution, powerZoneDistribution = powerZoneDistribution,
            effectiveHrZoneDisplayMode = effectiveHrZoneDisplayMode,
            effectivePowerZoneDisplayMode = effectivePowerZoneDisplayMode,
            onHrZoneDisplayModeChange = onHrZoneDisplayModeChange,
            onPowerZoneDisplayModeChange = onPowerZoneDisplayModeChange,
            modifier = wrapModifier(section)
        )
        WorkoutDetailSectionType.GRADE_DISTRIBUTION -> gradeZoneDistribution?.let { distribution ->
            Column(modifier = wrapModifier(section)) {
                GradeZoneDistributionCard(
                    distribution = distribution, displayMode = effectiveGradeZoneDisplayMode,
                    onDisplayModeChange = onGradeZoneDisplayModeChange,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
        }
        WorkoutDetailSectionType.POWER_CURVE -> WorkoutDetailPowerCurveSection(
            workoutMmpSnapshot = workoutMmpSnapshot, athleteWeightKg = athleteWeightKg,
            showMmpDensityHeatmap = showMmpDensityHeatmap,
            onShowMmpDensityHeatmapChange = onShowMmpDensityHeatmapChange,
            defaultMmpReferenceMode = defaultMmpReferenceMode,
            onExcludedFromPrsChange = onExcludedFromPrsChange, modifier = wrapModifier(section)
        )
        WorkoutDetailSectionType.HRV -> WorkoutDetailHrvSection(
            workoutData = workoutData, hrvTelemetryPath = hrvTelemetryPath,
            activeScrubPath = activeScrubPath, tuningConfig = tuningConfig,
            configuredFtp = configuredFtp, configuredHrMax = configuredHrMax,
            powerZoneThresholds = powerZoneThresholds, hrZoneThresholds = hrZoneThresholds,
            recentSessions = recentSessions, isSmoothedStream = isSmoothedStream,
            onUpdateFtp = onUpdateFtp, onUpdatePowerThresholds = onUpdatePowerThresholds,
            onUpdateHrZones = onUpdateHrZones, onCalibrateMader = onCalibrateMader,
            hrvDurabilityResult = hrvDurabilityResult, modifier = wrapModifier(section)
        )
        else -> Unit
    }
}

@Composable
private fun RenderWorkoutDetailTrailingSection(
    section: WorkoutDetailSectionType,
    index: Int,
    wrapModifier: (WorkoutDetailSectionType) -> Modifier,
    lowerScopePosModifier: (WorkoutDetailSectionType) -> Modifier,
    workoutData: WorkoutData,
    detailPreferences: WorkoutDetailPreferences,
    selectedLapNr: Long?,
    onSelectLapNr: (Long?) -> Unit,
    photos: List<WorkoutPhotoEntry>,
    onPhotoClick: ((WorkoutPhotoEntry) -> Unit)?,
    onAddPhotos: ((List<Uri>) -> Unit)?,
    onSplitLapClick: (() -> Unit)?,
    onMoveBoundaryClick: ((boundaryLapNr: Long) -> Unit)?,
    onLapClick: ((LapData) -> Unit)?,
    pauses: List<WorkoutPause>,
    lowerContentScope: MapDetailLowerContentScope?
) {
    when (section) {
        WorkoutDetailSectionType.LAPS -> WorkoutDetailLapsSection(
            workoutData = workoutData, selectedLapNr = selectedLapNr, onSelectLapNr = onSelectLapNr,
            onLapClick = onLapClick, onSplitLapClick = onSplitLapClick,
            onMoveBoundaryClick = onMoveBoundaryClick, modifier = wrapModifier(section)
        )
        WorkoutDetailSectionType.STRAVA -> if (!workoutData.stravaActivityData.isNullOrBlank()) {
            Column(modifier = wrapModifier(section)) {
                StravaActivitySection(
                    rawActivityJson = workoutData.stravaActivityData,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
        }
        WorkoutDetailSectionType.PAUSES -> if (pauses.isNotEmpty()) {
            Column(modifier = wrapModifier(section)) {
                WorkoutPausesSection(
                    pauses = pauses, totalElapsedTimeSec = workoutData.totalTimeSec,
                    activeTimeSec = workoutData.activeTimeSec, modifier = Modifier.fillMaxWidth()
                )
            }
        }
        WorkoutDetailSectionType.EXPORT_STATUS -> WorkoutDetailExportStatusSection(
            workoutData = workoutData, modifier = wrapModifier(section)
        )
        WorkoutDetailSectionType.PHOTOS -> WorkoutDetailPhotosSection(
            photos = photos, detailPreferences = detailPreferences,
            onPhotoClick = onPhotoClick, onAddPhotos = onAddPhotos, modifier = wrapModifier(section)
        )
        WorkoutDetailSectionType.ACTIVITY_CARRIAGE_BAR -> lowerContentScope?.ActivityCarriageBarSection(
            modifier = lowerScopePosModifier(section)
        )
        WorkoutDetailSectionType.ELEVATION -> lowerContentScope?.ElevationProfileSection(
            modifier = lowerScopePosModifier(section), applyLandscapeToolbarTopPadding = (index == 0)
        )
        WorkoutDetailSectionType.CHARTS -> lowerContentScope?.TelemetryChartsSection(
            modifier = lowerScopePosModifier(section), applyLandscapeToolbarTopPadding = (index == 0)
        )
        else -> Unit
    }
}

private fun buildSectionWrapperModifier(
    sec: WorkoutDetailSectionType,
    onSectionPositioned: ((WorkoutDetailSectionType, Float) -> Unit)?
): Modifier = Modifier
    .fillMaxWidth()
    .testTag("workout_detail_section_${sec.name}")
    .then(buildPositionOnlyModifier(sec, onSectionPositioned))

private fun buildPositionOnlyModifier(
    sec: WorkoutDetailSectionType,
    onSectionPositioned: ((WorkoutDetailSectionType, Float) -> Unit)?
): Modifier = if (onSectionPositioned != null) {
    Modifier.onGloballyPositioned { coords -> onSectionPositioned(sec, coords.positionInRoot().y) }
} else {
    Modifier
}

@Composable
private fun WorkoutDetailRpeSection(workoutData: WorkoutData, modifier: Modifier) {
    if (workoutData.rpe == null && workoutData.feel == null) return
    Column(modifier = modifier) {
        WorkoutRpeFeelSection(
            rpe = workoutData.rpe,
            feel = workoutData.feel,
            activeTimeSec = workoutData.activeTimeSec,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun WorkoutDetailDescriptionSection(workoutData: WorkoutData, modifier: Modifier) {
    val desc = workoutData.descriptionData
    if (desc.description.isNullOrBlank() && desc.goal.isNullOrBlank() && desc.method.isNullOrBlank()) return
    Column(modifier = modifier) {
        WorkoutDescription(
            data = desc,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun WorkoutDetailExtremaSection(
    workoutData: WorkoutData,
    tuningConfig: TuningConfig,
    modifier: Modifier
) {
    val visibleExtrema = remember(workoutData.extremaData, tuningConfig) {
        workoutData.extremaData.filterVisibleRunningDynamics(tuningConfig)
    }
    if (visibleExtrema.dataRows.isEmpty()) return
    Column(modifier = modifier) {
        WorkoutExtrema(
            data = visibleExtrema,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun WorkoutDetailLapsSection(
    workoutData: WorkoutData,
    selectedLapNr: Long?,
    onSelectLapNr: (Long?) -> Unit,
    onLapClick: ((LapData) -> Unit)?,
    onSplitLapClick: (() -> Unit)?,
    onMoveBoundaryClick: ((boundaryLapNr: Long) -> Unit)?,
    modifier: Modifier
) {
    if (workoutData.laps.isEmpty()) return
    val displayMode = if (workoutData.laps.size > 1) {
        LapDisplayMode.VISUALIZER_ONLY
    } else {
        LapDisplayMode.TABLE_ONLY
    }
    Column(modifier = modifier) {
        WorkoutLaps(
            laps = workoutData.laps,
            bSportType = workoutData.bSportType,
            lapDisplayMode = displayMode,
            onLapClick = { lap ->
                onSelectLapNr(if (selectedLapNr == lap.lapNr) null else lap.lapNr)
                onLapClick?.invoke(lap)
            },
            onSplitLapClick = onSplitLapClick,
            onMoveBoundaryClick = onMoveBoundaryClick,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun WorkoutDetailExportStatusSection(workoutData: WorkoutData, modifier: Modifier) {
    if (workoutData.exportStatuses.none { it.hasContent }) return
    val appContext = LocalContext.current.let { it.applicationContext ?: it }
    Column(modifier = modifier) {
        ExportStatus(
            exportStatuses = workoutData.exportStatuses,
            onRetryFailedExports = { group, failedDetails ->
                val formats = failedDetails.mapNotNull { it.fileFormat }.distinct()
                if (formats.isNotEmpty()) {
                    ExportManager.retryFailedExportsAsync(appContext, workoutData, group.exportType, formats)
                }
            }
        )
    }
}

@Composable
private fun WorkoutDetailPhotosSection(
    photos: List<WorkoutPhotoEntry>,
    detailPreferences: WorkoutDetailPreferences,
    onPhotoClick: ((WorkoutPhotoEntry) -> Unit)?,
    onAddPhotos: ((List<Uri>) -> Unit)?,
    modifier: Modifier
) {
    if (onPhotoClick == null || onAddPhotos == null) return
    if (photos.isEmpty() && !detailPreferences.showPhotoAddButton) return
    Column(modifier = modifier) {
        WorkoutPhotoStrip(
            photos = photos,
            onPhotoClick = onPhotoClick,
            onAddPhotos = onAddPhotos,
            showAddButton = detailPreferences.showPhotoAddButton,
            thumbnailSize = detailPreferences.photoThumbnailSize
        )
    }
}
