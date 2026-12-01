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
import androidx.compose.runtime.Immutable
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.tracker.model.LiveLapSnapshot
import com.atrainingtracker.trainingtracker.tracker.model.LiveWorkoutCardSnapshot
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.ExtremaDataRow
import com.atrainingtracker.trainingtracker.ui.util.MetricFormatterContext

private const val MIN_VALID_AVG_SPEED_MPS = 0.001

/**
 * Localized labels and unit strings used when overlaying live averages onto [ExtremaDataRow]s
 * inside the active workout summary card (`REQ-PER-047.3`, `REQ-PRO-143.4`).
 */
@Immutable
data class LiveExtremaLabels(
    val hrLabel: String = "HR",
    val hrUnit: String = "bpm",
    val speedLabel: String = "Speed",
    val speedUnit: String = "km/h",
    val paceLabel: String = "Pace",
    val paceUnit: String = "min/km",
    val powerLabel: String = "Power",
    val powerUnit: String = "W",
    val cadenceLabel: String = "Cadence",
    val cadenceUnit: String = "rpm"
) {
    companion object {
        val Default: LiveExtremaLabels = LiveExtremaLabels()

        fun from(context: Context): LiveExtremaLabels {
            return LiveExtremaLabels(
                hrLabel = SensorType.HR.getShortName(context),
                hrUnit = context.getString(MyHelper.getUnitsId(SensorType.HR)),
                speedLabel = SensorType.SPEED_mps.getShortName(context),
                speedUnit = context.getString(MyHelper.getUnitsId(SensorType.SPEED_mps)),
                paceLabel = SensorType.PACE_spm.getShortName(context),
                paceUnit = context.getString(MyHelper.getUnitsId(SensorType.PACE_spm)),
                powerLabel = SensorType.POWER.getShortName(context),
                powerUnit = context.getString(MyHelper.getUnitsId(SensorType.POWER)),
                cadenceLabel = SensorType.CADENCE.getShortName(context),
                cadenceUnit = context.getString(MyHelper.getUnitsId(SensorType.CADENCE))
            )
        }
    }
}

/**
 * Converts a UI-independent [LiveLapSnapshot] from `tracker.model` into an aftermath [LapData] DTO.
 */
fun LiveLapSnapshot.toLapData(): LapData = LapData(
    id = id,
    workoutId = workoutId,
    lapNr = lapNr,
    timeStart = timeStart,
    timeTotalS = timeTotalS,
    distanceTotalM = distanceTotalM,
    speedAverageMps = speedAverageMps,
    name = name,
    description = description
)

/**
 * Pure transformation overlaying a live [LiveWorkoutCardSnapshot] onto a card's [WorkoutData]
 * (`REQ-PER-047.2`, `REQ-PER-047.3`, `REQ-PRO-143.4`).
 *
 * Returns [workoutData] unchanged by reference whenever [snapshot] is `null`, the workout is
 * already finished, or [snapshot.workoutId] does not match [workoutData.id].
 */
fun applyLiveSnapshot(
    workoutData: WorkoutData,
    snapshot: LiveWorkoutCardSnapshot?,
    extremaLabels: LiveExtremaLabels = LiveExtremaLabels.Default,
    formatters: MetricFormatterContext = MetricFormatterContext()
): WorkoutData {
    if (snapshot == null || workoutData.finished || snapshot.workoutId != workoutData.id) {
        return workoutData
    }

    return workoutData.copy(
        activeTimeSec = snapshot.activeTimeSec ?: workoutData.activeTimeSec,
        totalTimeSec = snapshot.totalTimeSec ?: workoutData.totalTimeSec,
        totalDistance = snapshot.distanceM ?: workoutData.totalDistance,
        avgSpeedMps = snapshot.avgSpeedMps ?: workoutData.avgSpeedMps,
        ascentMeters = snapshot.ascentM ?: workoutData.ascentMeters,
        descentMeters = snapshot.descentM ?: workoutData.descentMeters,
        extremaRows = mergeLiveExtremaRows(workoutData, snapshot, extremaLabels, formatters),
        laps = mergeLiveLaps(workoutData.laps, snapshot.laps)
    )
}

private fun mergeLiveLaps(existingLaps: List<LapData>, liveLaps: List<LiveLapSnapshot>): List<LapData> {
    if (liveLaps.isEmpty()) return existingLaps
    val byLapNr = LinkedHashMap<Long, LapData>(existingLaps.size + liveLaps.size)
    for (lap in existingLaps) {
        byLapNr[lap.lapNr] = lap
    }
    for (lap in liveLaps) {
        byLapNr[lap.lapNr] = lap.toLapData()
    }
    return byLapNr.values.sortedBy { it.lapNr }
}

private fun mergeLiveExtremaRows(
    workoutData: WorkoutData,
    snapshot: LiveWorkoutCardSnapshot,
    extremaLabels: LiveExtremaLabels,
    formatters: MetricFormatterContext
): List<ExtremaDataRow> {
    val validAvgSpeed = snapshot.avgSpeedMps?.takeIf { it.isFinite() && it > MIN_VALID_AVG_SPEED_MPS }
    val validAvgHr = snapshot.avgHeartRateBpm?.takeIf { it.isFinite() && it > 0.0 }
    val validAvgPower = snapshot.avgPowerWatts?.takeIf { it.isFinite() && it >= 0.0 }
    val validAvgCadence = snapshot.avgCadenceRpm?.takeIf { it.isFinite() && it >= 0.0 }

    val hasAnyValidAvg = listOf(validAvgHr, validAvgSpeed, validAvgPower, validAvgCadence).any { it != null }
    if (!hasAnyValidAvg) {
        return workoutData.extremaRows
    }

    val rows = workoutData.extremaRows.toMutableList()
    if (validAvgHr != null) {
        upsertLiveExtremaAvgRow(
            rows = rows,
            spec = LiveExtremaUpsertSpec(
                sensorType = SensorType.HR,
                sensorLabel = extremaLabels.hrLabel,
                unitLabel = extremaLabels.hrUnit,
                formattedAvg = SensorType.HR.myFormatter.format(validAvgHr),
                iconResId = R.drawable.ic_heart_rate,
                boldMax = true
            ),
            fallbackMatches = { it.sensorLabel == extremaLabels.hrLabel || it.iconResId == R.drawable.ic_heart_rate }
        )
    }
    if (validAvgSpeed != null) {
        upsertSpeedAndPaceRows(rows, workoutData.bSportType, validAvgSpeed, extremaLabels, formatters)
    }
    if (validAvgPower != null) {
        upsertLiveExtremaAvgRow(
            rows = rows,
            spec = LiveExtremaUpsertSpec(
                sensorType = SensorType.POWER,
                sensorLabel = extremaLabels.powerLabel,
                unitLabel = extremaLabels.powerUnit,
                formattedAvg = SensorType.POWER.myFormatter.format(validAvgPower),
                iconResId = R.drawable.ic_power,
                boldMax = true
            ),
            fallbackMatches = { it.sensorLabel == extremaLabels.powerLabel || it.iconResId == R.drawable.ic_power }
        )
    }
    if (validAvgCadence != null) {
        upsertLiveExtremaAvgRow(
            rows = rows,
            spec = LiveExtremaUpsertSpec(
                sensorType = SensorType.CADENCE,
                sensorLabel = extremaLabels.cadenceLabel,
                unitLabel = extremaLabels.cadenceUnit,
                formattedAvg = SensorType.CADENCE.myFormatter.format(validAvgCadence),
                iconResId = R.drawable.ic_cadence,
                boldMax = false
            ),
            fallbackMatches = { it.sensorLabel == extremaLabels.cadenceLabel }
        )
    }
    return rows.toList()
}

private fun upsertSpeedAndPaceRows(
    rows: MutableList<ExtremaDataRow>,
    bSportType: BSportType,
    validAvgSpeed: Double,
    extremaLabels: LiveExtremaLabels,
    formatters: MetricFormatterContext
) {
    upsertLiveExtremaAvgRow(
        rows = rows,
        spec = LiveExtremaUpsertSpec(
            sensorType = SensorType.SPEED_mps,
            sensorLabel = extremaLabels.speedLabel,
            unitLabel = extremaLabels.speedUnit,
            formattedAvg = formatters.speed.format(validAvgSpeed),
            iconResId = R.drawable.ic_speed,
            boldMax = false
        ),
        fallbackMatches = { it.sensorLabel == extremaLabels.speedLabel }
    )
    if (bSportType == BSportType.RUN) {
        upsertLiveExtremaAvgRow(
            rows = rows,
            spec = LiveExtremaUpsertSpec(
                sensorType = SensorType.PACE_spm,
                sensorLabel = extremaLabels.paceLabel,
                unitLabel = extremaLabels.paceUnit,
                formattedAvg = formatters.pace.format(1.0 / validAvgSpeed),
                iconResId = R.drawable.ic_speed,
                boldMax = false
            ),
            fallbackMatches = { it.sensorLabel == extremaLabels.paceLabel }
        )
    }
}

private data class LiveExtremaUpsertSpec(
    val sensorType: SensorType,
    val sensorLabel: String,
    val unitLabel: String,
    val formattedAvg: String,
    val iconResId: Int,
    val boldMax: Boolean
)

private fun upsertLiveExtremaAvgRow(
    rows: MutableList<ExtremaDataRow>,
    spec: LiveExtremaUpsertSpec,
    fallbackMatches: (ExtremaDataRow) -> Boolean
) {
    val existingIdx = rows.indexOfFirst { row ->
        row.sensorType == spec.sensorType || (row.sensorType == null && fallbackMatches(row))
    }
    if (existingIdx >= 0) {
        rows[existingIdx] = rows[existingIdx].copy(avgValue = spec.formattedAvg)
    } else {
        rows.add(
            ExtremaDataRow(
                sensorLabel = spec.sensorLabel,
                unitLabel = spec.unitLabel,
                minValue = null,
                avgValue = spec.formattedAvg,
                maxValue = null,
                iconResId = spec.iconResId,
                isMinRelevant = false,
                boldMin = false,
                boldAvg = true,
                boldMax = spec.boldMax,
                sensorType = spec.sensorType
            )
        )
    }
}
