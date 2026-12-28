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
import com.atrainingtracker.banalservice.sensor.formater.GroundContactBalanceFormatter
import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.tracker.model.LiveLapSnapshot
import com.atrainingtracker.trainingtracker.tracker.model.LiveWorkoutCardSnapshot
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.ExtremaDataRow
import com.atrainingtracker.trainingtracker.ui.tracking.PedalPowerBalanceMath
import com.atrainingtracker.trainingtracker.ui.util.MetricFormatterContext
import java.util.Locale

private const val MIN_VALID_AVG_SPEED_MPS = 0.001

/**
 * Formats a numeric extrema cell value for compact tabular rows ([ExtremaDataRow]).
 *
 * [SensorType.GROUND_CONTACT_BALANCE] uses single-value 1-decimal left-foot percentage formatting
 * (`"50,9"` / `"50.9"`) paired with its localized `[% L]` unit badge (`ATT-10485`), while full
 * dual-side `"50,9% L / 49,1% R"` formatting stays on Cockpit tiles, summary cards, and charts.
 */
internal fun formatExtremaSensorValue(
    sensorType: SensorType,
    value: Double,
    locale: Locale = Locale.getDefault()
): String = when (sensorType) {
    SensorType.GROUND_CONTACT_BALANCE ->
        (sensorType.myFormatter as? GroundContactBalanceFormatter ?: GroundContactBalanceFormatter())
            .formatLeftShareNumeric(value, locale)
    SensorType.PEDAL_POWER_BALANCE ->
        PedalPowerBalanceMath.formatCompactSplit(value)
    else -> sensorType.myFormatter.format(value)
}

/**
 * Resolves the bracketed unit text for an extrema table row ([ExtremaDataRow.unitLabel]).
 *
 * [SensorType.GROUND_CONTACT_BALANCE] reuses the 9-locale [R.string.gct_balance_left_short]
 * marker to emit `"% L"` / `"% G"` / `"% I"` / `"% S"` / `"% E"` / `"% 左"` (`ATT-10485`).
 */
internal fun resolveExtremaUnitLabel(
    context: Context,
    sensorType: SensorType
): String = when (sensorType) {
    SensorType.GROUND_CONTACT_BALANCE ->
        GroundContactBalanceFormatter.formatLeftShareUnit(
            context.getString(R.string.gct_balance_left_short)
        )
    SensorType.PEDAL_POWER_BALANCE ->
        PedalPowerBalanceMath.formatCompactUnit(
            leftLabel = context.getString(R.string.pedal_balance_left_marker),
            rightLabel = context.getString(R.string.pedal_balance_right_marker)
        )
    else -> context.getString(MyHelper.getUnitsId(sensorType))
}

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
    val cadenceUnit: String = "rpm",
    val gctBalanceLabel: String = "GCT Bal.",
    val gctBalanceUnit: String = GroundContactBalanceFormatter.formatLeftShareUnit()
) {
    companion object {
        val Default: LiveExtremaLabels = LiveExtremaLabels()

        fun from(context: Context): LiveExtremaLabels {
            return LiveExtremaLabels(
                hrLabel = SensorType.HR.getShortName(context),
                hrUnit = resolveExtremaUnitLabel(context, SensorType.HR),
                speedLabel = SensorType.SPEED_mps.getShortName(context),
                speedUnit = resolveExtremaUnitLabel(context, SensorType.SPEED_mps),
                paceLabel = SensorType.PACE_spm.getShortName(context),
                paceUnit = resolveExtremaUnitLabel(context, SensorType.PACE_spm),
                powerLabel = SensorType.POWER.getShortName(context),
                powerUnit = resolveExtremaUnitLabel(context, SensorType.POWER),
                cadenceLabel = SensorType.CADENCE.getShortName(context),
                cadenceUnit = resolveExtremaUnitLabel(context, SensorType.CADENCE),
                gctBalanceLabel = SensorType.GROUND_CONTACT_BALANCE.getShortName(context),
                gctBalanceUnit = resolveExtremaUnitLabel(context, SensorType.GROUND_CONTACT_BALANCE)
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
    formatters: MetricFormatterContext = MetricFormatterContext(),
    tuningConfig: TuningConfig? = null
): WorkoutData {
    if (snapshot == null || workoutData.finished || snapshot.workoutId != workoutData.id) {
        return workoutData
    }

    val mergedRows = mergeLiveExtremaRows(workoutData, snapshot, extremaLabels, formatters)
    return workoutData.copy(
        activeTimeSec = snapshot.activeTimeSec ?: workoutData.activeTimeSec,
        totalTimeSec = snapshot.totalTimeSec ?: workoutData.totalTimeSec,
        totalDistance = snapshot.distanceM ?: workoutData.totalDistance,
        avgSpeedMps = snapshot.avgSpeedMps ?: workoutData.avgSpeedMps,
        ascentMeters = snapshot.ascentM ?: workoutData.ascentMeters,
        descentMeters = snapshot.descentM ?: workoutData.descentMeters,
        extremaRows = if (tuningConfig != null) mergedRows.filterVisibleRunningDynamics(tuningConfig) else mergedRows,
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

private fun Double?.takeValidFinite(minExclusive: Double? = null, minInclusive: Double? = null): Double? =
    this?.takeIf { value ->
        value.isFinite() &&
            (minExclusive == null || value > minExclusive) &&
            (minInclusive == null || value >= minInclusive)
    }

private fun mergeLiveExtremaRows(
    workoutData: WorkoutData,
    snapshot: LiveWorkoutCardSnapshot,
    extremaLabels: LiveExtremaLabels,
    formatters: MetricFormatterContext
): List<ExtremaDataRow> {
    val validAvgSpeed = snapshot.avgSpeedMps.takeValidFinite(minExclusive = MIN_VALID_AVG_SPEED_MPS)
    val validAvgHr = snapshot.avgHeartRateBpm.takeValidFinite(minExclusive = 0.0)
    val validAvgPower = snapshot.avgPowerWatts.takeValidFinite(minInclusive = 0.0)
    val validAvgCadence = snapshot.avgCadenceRpm.takeValidFinite(minInclusive = 0.0)

    val normalizedRows = normalizeGctBalanceExtremaRows(workoutData.extremaRows, extremaLabels.gctBalanceUnit)
    if (listOfNotNull(validAvgHr, validAvgSpeed, validAvgPower, validAvgCadence).isEmpty()) {
        return normalizedRows
    }

    val rows = normalizedRows.toMutableList()
    validAvgHr?.let { avgHr ->
        upsertLiveExtremaAvgRow(
            rows = rows,
            spec = LiveExtremaUpsertSpec(
                sensorType = SensorType.HR,
                sensorLabel = extremaLabels.hrLabel,
                unitLabel = extremaLabels.hrUnit,
                formattedAvg = formatExtremaSensorValue(SensorType.HR, avgHr),
                iconResId = R.drawable.ic_heart_rate,
                boldMax = true
            ),
            fallbackMatches = { it.sensorLabel == extremaLabels.hrLabel || it.iconResId == R.drawable.ic_heart_rate }
        )
    }
    validAvgSpeed?.let { avgSpeed ->
        upsertSpeedAndPaceRows(rows, workoutData.bSportType, avgSpeed, extremaLabels, formatters)
    }
    validAvgPower?.let { avgPower ->
        upsertLiveExtremaAvgRow(
            rows = rows,
            spec = LiveExtremaUpsertSpec(
                sensorType = SensorType.POWER,
                sensorLabel = extremaLabels.powerLabel,
                unitLabel = extremaLabels.powerUnit,
                formattedAvg = formatExtremaSensorValue(SensorType.POWER, avgPower),
                iconResId = R.drawable.ic_power,
                boldMax = true
            ),
            fallbackMatches = { it.sensorLabel == extremaLabels.powerLabel || it.iconResId == R.drawable.ic_power }
        )
    }
    validAvgCadence?.let { avgCadence ->
        upsertLiveExtremaAvgRow(
            rows = rows,
            spec = LiveExtremaUpsertSpec(
                sensorType = SensorType.CADENCE,
                sensorLabel = extremaLabels.cadenceLabel,
                unitLabel = extremaLabels.cadenceUnit,
                formattedAvg = formatExtremaSensorValue(SensorType.CADENCE, avgCadence),
                iconResId = R.drawable.ic_cadence,
                boldMax = false
            ),
            fallbackMatches = { it.sensorLabel == extremaLabels.cadenceLabel }
        )
    }
    return rows.toList()
}

private fun normalizeGctBalanceExtremaRows(
    rows: List<ExtremaDataRow>,
    gctBalanceUnit: String
): List<ExtremaDataRow> {
    if (rows.none { it.sensorType == SensorType.GROUND_CONTACT_BALANCE && it.unitLabel.isBlank() }) {
        return rows
    }
    return rows.map { row ->
        if (row.sensorType == SensorType.GROUND_CONTACT_BALANCE && row.unitLabel.isBlank()) {
            row.copy(unitLabel = gctBalanceUnit)
        } else {
            row
        }
    }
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
