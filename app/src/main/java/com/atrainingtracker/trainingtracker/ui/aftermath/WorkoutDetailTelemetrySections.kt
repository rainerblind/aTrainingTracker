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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.database.WorkoutMmpBenchmarkQueries
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvAlpha1ScatterCard
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvDurabilityCard
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvDurabilityResult
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvScatterMath
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvThresholdSummaryCard
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.MmpReferenceMode
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.OfficialRaceResultSummaryCard
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.RunningDynamicsSummaryCard
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.SwimWorkoutAdjustCard
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.WorkoutMmpCurveCard
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneDistributionCard
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneDistributionCard
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.components.workoutdetails.WorkoutDetails
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricUtils
import com.atrainingtracker.trainingtracker.zones.HrvSessionThreshold
import kotlin.math.roundToInt

private const val DEFAULT_SWIM_POOL_METERS = 25.0
private const val FTP_Z2_THRESHOLD_FACTOR = 0.75
private const val HR_MAX_Z2_THRESHOLD_FACTOR = 0.69
private const val SECONDS_TO_MILLIS = 1000L

@Composable
internal fun WorkoutDetailDetailsSection(
    workoutData: WorkoutData,
    raceResult: RaceResult?,
    tuningConfig: TuningConfig,
    activeScrubPath: List<PathPoint>?,
    activityCarriageTimeline: ActivityCarriageTimeline?,
    modifier: Modifier
) {
    val cardModifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (workoutData.race && raceResult != null) {
            OfficialRaceResultSummaryCard(
                raceResult = raceResult,
                bSportType = workoutData.bSportType,
                modifier = cardModifier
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
        if (isSwimSportName(workoutData)) {
            WorkoutDetailSwimAdjustCard(workoutData = workoutData, tuningConfig = tuningConfig, modifier = cardModifier)
        }
        if (tuningConfig.enableCardioPowerDynamics && workoutData.cardioPowerDynamics != null) {
            CardioPowerDynamicsCard(record = workoutData.cardioPowerDynamics, modifier = cardModifier)
        }
        if (workoutData.radarTrafficSummary != null) {
            RadarTrafficSummaryCard(summary = workoutData.radarTrafficSummary, modifier = cardModifier)
        }
        if (activityCarriageTimeline != null && activityCarriageTimeline.segments.isNotEmpty()) {
            ActivityCarriageTimelineCard(timeline = activityCarriageTimeline, modifier = cardModifier)
        }
    }
}

private fun isSwimSportName(workoutData: WorkoutData): Boolean {
    val swimKeywords = listOf("swim", "schwimm", "natat", "nuot", "zwem", "pływ", "nataç", "水泳")
    val matchesUi = swimKeywords.any { workoutData.sportName.contains(it, ignoreCase = true) }
    val matchesStrava = workoutData.stravaSportName?.contains("swim", ignoreCase = true) == true
    return matchesUi || matchesStrava
}

@Composable
private fun WorkoutDetailSwimAdjustCard(
    workoutData: WorkoutData,
    tuningConfig: TuningConfig,
    modifier: Modifier
) {
    val currentContext = LocalContext.current
    val repo = remember(currentContext) { WorkoutRepository.getInstance(currentContext) }
    val laps = remember(workoutData.id, workoutData.totalDistance) {
        if (workoutData.laps.isNotEmpty()) workoutData.laps else repo.getLaps(workoutData.id)
    }
    val lapCount = if (laps.isNotEmpty()) {
        laps.size
    } else {
        (workoutData.totalDistance / DEFAULT_SWIM_POOL_METERS).toInt().coerceAtLeast(1)
    }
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
        modifier = modifier
    )
}

@Composable
internal fun WorkoutDetailRunningDynamicsSection(
    workoutData: WorkoutData,
    activeScrubPath: List<PathPoint>?,
    tuningConfig: TuningConfig,
    modifier: Modifier
) {
    val rdSummary = remember(workoutData, activeScrubPath, tuningConfig) {
        RunningDynamicsSummary.resolveEffective(workoutData, activeScrubPath)
            ?.filterVisible(tuningConfig)
    } ?: return
    Column(modifier = modifier) {
        RunningDynamicsSummaryCard(
            summary = rdSummary,
            workoutId = workoutData.id,
            tuningConfig = tuningConfig,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
        )
    }
}

@Composable
internal fun WorkoutDetailZonesSection(
    hrZoneDistribution: ZoneDistributionData?,
    powerZoneDistribution: ZoneDistributionData?,
    effectiveHrZoneDisplayMode: ZoneCardDisplayMode,
    effectivePowerZoneDisplayMode: ZoneCardDisplayMode,
    onHrZoneDisplayModeChange: (ZoneCardDisplayMode) -> Unit,
    onPowerZoneDisplayModeChange: (ZoneCardDisplayMode) -> Unit,
    modifier: Modifier
) {
    if (hrZoneDistribution == null && powerZoneDistribution == null) return
    val cardModifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        hrZoneDistribution?.let { distribution ->
            HeartRateZoneDistributionCard(
                distribution = distribution,
                displayMode = effectiveHrZoneDisplayMode,
                onDisplayModeChange = onHrZoneDisplayModeChange,
                modifier = cardModifier
            )
        }
        powerZoneDistribution?.let { distribution ->
            PowerZoneDistributionCard(
                distribution = distribution,
                displayMode = effectivePowerZoneDisplayMode,
                onDisplayModeChange = onPowerZoneDisplayModeChange,
                modifier = cardModifier
            )
        }
    }
}

@Composable
internal fun WorkoutDetailPowerCurveSection(
    workoutMmpSnapshot: WorkoutMmpBenchmarkQueries.Snapshot?,
    athleteWeightKg: Double?,
    showMmpDensityHeatmap: Boolean?,
    onShowMmpDensityHeatmapChange: ((Boolean) -> Unit)?,
    defaultMmpReferenceMode: MmpReferenceMode?,
    onExcludedFromPrsChange: ((Boolean) -> Unit)?,
    modifier: Modifier
) {
    if (workoutMmpSnapshot == null || !workoutMmpSnapshot.hasSessionPeaks) return
    Column(modifier = modifier) {
        WorkoutMmpCurveCard(
            snapshot = workoutMmpSnapshot,
            athleteWeightKg = athleteWeightKg,
            showDensityHeatmap = showMmpDensityHeatmap,
            onShowDensityHeatmapChange = onShowMmpDensityHeatmapChange,
            defaultReferenceMode = defaultMmpReferenceMode,
            onExcludedFromPrsChange = onExcludedFromPrsChange,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
        )
    }
}

@Composable
internal fun WorkoutDetailHrvSection(
    workoutData: WorkoutData,
    hrvTelemetryPath: List<PathPoint>,
    activeScrubPath: List<PathPoint>?,
    tuningConfig: TuningConfig,
    configuredFtp: Int?,
    configuredHrMax: Int?,
    powerZoneThresholds: PowerZoneThresholds?,
    hrZoneThresholds: HeartRateZoneThresholds?,
    recentSessions: List<HrvSessionThreshold>,
    isSmoothedStream: Boolean,
    onUpdateFtp: ((Int) -> Unit)?,
    onUpdatePowerThresholds: ((Int, Int?) -> Unit)?,
    onUpdateHrZones: ((Int, Int) -> Unit)?,
    onCalibrateMader: ((Int?, Int?) -> Unit)?,
    hrvDurabilityResult: HrvDurabilityResult?,
    modifier: Modifier
) {
    val hrvPoints = hrvTelemetryPath.ifEmpty { activeScrubPath.orEmpty() }
    if (!TelemetryMetricUtils.hasHrvData(hrvPoints)) return
    val hrvHasHr = remember(hrvPoints) { hrvPoints.any { it.hr != null && it.hr > 0 } }
    val hrvHasPower = remember(hrvPoints) { hrvPoints.any { it.power != null && it.power > 0 } }
    val hrvHasPace = remember(hrvPoints) {
        hrvPoints.any {
            val speed = it.speedMps
            speed != null && speed.isFinite() && speed >= HrvScatterMath.MIN_PACE_SPEED_MPS
        }
    }
    var selectedMode by rememberSaveable(workoutData.id, hrvHasHr, hrvHasPower, hrvHasPace) {
        mutableStateOf(
            HrvScatterMath.defaultIntensityMode(hasHr = hrvHasHr, hasPower = hrvHasPower, hasPace = hrvHasPace)
        )
    }
    val resolvedFtp = configuredFtp ?: powerZoneThresholds?.let { (it.z2Max / FTP_Z2_THRESHOLD_FACTOR).roundToInt() }
    val resolvedHrMax = configuredHrMax ?: hrZoneThresholds?.let {
        (it.z2Max / HR_MAX_Z2_THRESHOLD_FACTOR).roundToInt()
    }
    val cardModifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HrvAlpha1ScatterCard(
            points = hrvPoints, isSmoothedStream = isSmoothedStream,
            dfaA1ThresholdT1 = tuningConfig.dfaA1ThresholdT1, dfaA1ThresholdT2 = tuningConfig.dfaA1ThresholdT2,
            selectedMode = selectedMode, onSelectMode = { selectedMode = it }, modifier = cardModifier
        )
        HrvThresholdSummaryCard(
            points = hrvPoints, protocolType = workoutData.protocolType,
            dfaA1ThresholdT1 = tuningConfig.dfaA1ThresholdT1, dfaA1ThresholdT2 = tuningConfig.dfaA1ThresholdT2,
            configuredFtp = resolvedFtp, configuredHrMax = resolvedHrMax, hrZoneThresholds = hrZoneThresholds,
            recentSessions = recentSessions, onUpdateFtp = onUpdateFtp,
            onUpdatePowerThresholds = onUpdatePowerThresholds, onUpdateHrZones = onUpdateHrZones,
            onCalibrateMader = onCalibrateMader, selectedMode = selectedMode,
            onSelectMode = { selectedMode = it }, currentWorkoutId = workoutData.id,
            currentTimestampMs = workoutData.startTimeS.takeIf { it > 0L }?.let { it * SECONDS_TO_MILLIS },
            modifier = cardModifier
        )
        HrvDurabilityCard(
            points = hrvPoints, freshBaseline = workoutData.dfaA1FreshBaseline,
            lateMean = workoutData.dfaA1LateMean, durabilityDriftPct = workoutData.dfaA1DurabilityDriftPct,
            precomputedResult = hrvDurabilityResult, modifier = cardModifier
        )
    }
}
