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

import android.database.Cursor
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng

/**
 * Resolved column indices for shared telemetry streams read into [PathPoint] across GPS-tracked,
 * trackless, and multi-track workout sample loaders (`Rule 20`, `REQ-REV-025.1`, `ATT-9969`).
 */
internal data class WorkoutPathCursorColumns(
    val altIdx: Int,
    val distIdx: Int,
    val timeActiveIdx: Int,
    val timeTotalIdx: Int,
    val timeIdx: Int,
    val hrIdx: Int,
    val powerIdx: Int,
    val cadenceIdx: Int,
    val speedIdx: Int,
    val slopeIdx: Int,
    val wPrimeIdx: Int,
    val hrvDfaIdx: Int,
    val hrvRmssdIdx: Int,
    val hrvArtifactIdx: Int,
    val verticalOscillationIdx: Int,
    val groundContactTimeIdx: Int,
    val stepLengthIdx: Int,
    val verticalRatioIdx: Int,
    val groundContactBalanceIdx: Int,
    val temperatureIdx: Int,
    val pedalPowerBalanceIdx: Int
)

/**
 * Decoded per-row telemetry fields extracted symmetrically from a workout sample [Cursor] row.
 */
internal data class WorkoutPathTelemetryRow(
    val distance: Double,
    val altitude: Double?,
    val timeSec: Long,
    val hr: Int?,
    val power: Int?,
    val cadence: Int?,
    val speedMps: Double?,
    val slope: Double?,
    val wPrimeBalKj: Double?,
    val hrvDfaA1: Double?,
    val hrvRmssd: Double?,
    val hrvArtifactRate: Double?,
    val verticalOscillationCm: Double?,
    val groundContactTimeMs: Double?,
    val stepLengthM: Double?,
    val verticalRatioPct: Double?,
    val groundContactBalancePct: Double?,
    val temperatureC: Double?,
    val pedalPowerBalancePct: Double?
) {
    /** Returns `true` when at least one non-coordinate telemetry channel is present on this row. */
    fun hasAnyTelemetrySample(): Boolean = hasCoreTelemetrySample() || hasExtendedTelemetrySample()

    private fun hasCoreTelemetrySample(): Boolean =
        hr != null ||
            power != null ||
            cadence != null ||
            speedMps != null ||
            slope != null ||
            altitude != null ||
            hrvDfaA1 != null ||
            hrvRmssd != null

    private fun hasExtendedTelemetrySample(): Boolean =
        verticalOscillationCm != null ||
            groundContactTimeMs != null ||
            stepLengthM != null ||
            verticalRatioPct != null ||
            groundContactBalancePct != null ||
            temperatureC != null ||
            pedalPowerBalancePct != null

    /** Converts this telemetry row into a [PathPoint] anchored at [latLng]. */
    fun toPathPoint(latLng: LatLng): PathPoint = PathPoint(
        distance = distance,
        latLng = latLng,
        altitude = altitude,
        timeSec = timeSec,
        hr = hr,
        power = power,
        speedMps = speedMps,
        slope = slope,
        wPrimeBalKj = wPrimeBalKj,
        hrvDfaA1 = hrvDfaA1,
        hrvRmssd = hrvRmssd,
        hrvArtifactRate = hrvArtifactRate,
        cadence = cadence,
        verticalOscillationCm = verticalOscillationCm,
        groundContactTimeMs = groundContactTimeMs,
        stepLengthM = stepLengthM,
        verticalRatioPct = verticalRatioPct,
        groundContactBalancePct = groundContactBalancePct,
        temperatureC = temperatureC,
        pedalPowerBalancePct = pedalPowerBalancePct
    )
}

/**
 * Shared cursor extraction helpers for building [PathPoint] lists from workout sample tables
 * without duplicating column lists or field reads across [WorkoutRepository] loaders (`ATT-9969`).
 */
internal object WorkoutPathCursorExtractor {

    /**
     * Returns the canonical list of shared telemetry columns projected for [PathPoint] loading,
     * including `VERTICAL_OSCILLATION` (`cm`) and `GROUND_CONTACT_TIME` (`ms`).
     */
    fun commonTelemetryColumns(timeColumnName: String): List<String> = listOf(
        SensorType.ALTITUDE.name,
        SensorType.DISTANCE_m.name,
        SensorType.TIME_ACTIVE.name,
        SensorType.TIME_TOTAL.name,
        timeColumnName,
        SensorType.HR.name,
        SensorType.POWER.name,
        SensorType.CADENCE.name,
        SensorType.SPEED_mps.name,
        SensorType.SLOPE.name,
        SensorType.W_PRIME_BAL.name,
        SensorType.HRV_DFA_A1.name,
        SensorType.HRV_RMSSD.name,
        SensorType.HRV_ARTIFACT_RATE.name,
        SensorType.VERTICAL_OSCILLATION.name,
        SensorType.GROUND_CONTACT_TIME.name,
        SensorType.STEP_LENGTH.name,
        SensorType.VERTICAL_RATIO.name,
        SensorType.GROUND_CONTACT_BALANCE.name,
        SensorType.TEMPERATURE.name,
        SensorType.PEDAL_POWER_BALANCE.name
    )

    /** Resolves all shared [PathPoint] column indices once per [cursor]. */
    fun resolveColumns(cursor: Cursor, timeColumnName: String): WorkoutPathCursorColumns =
        WorkoutPathCursorColumns(
            altIdx = cursor.getColumnIndex(SensorType.ALTITUDE.name),
            distIdx = cursor.getColumnIndex(SensorType.DISTANCE_m.name),
            timeActiveIdx = cursor.getColumnIndex(SensorType.TIME_ACTIVE.name),
            timeTotalIdx = cursor.getColumnIndex(SensorType.TIME_TOTAL.name),
            timeIdx = cursor.getColumnIndex(timeColumnName),
            hrIdx = cursor.getColumnIndex(SensorType.HR.name),
            powerIdx = cursor.getColumnIndex(SensorType.POWER.name),
            cadenceIdx = cursor.getColumnIndex(SensorType.CADENCE.name),
            speedIdx = cursor.getColumnIndex(SensorType.SPEED_mps.name),
            slopeIdx = cursor.getColumnIndex(SensorType.SLOPE.name),
            wPrimeIdx = cursor.getColumnIndex(SensorType.W_PRIME_BAL.name),
            hrvDfaIdx = cursor.getColumnIndex(SensorType.HRV_DFA_A1.name),
            hrvRmssdIdx = cursor.getColumnIndex(SensorType.HRV_RMSSD.name),
            hrvArtifactIdx = cursor.getColumnIndex(SensorType.HRV_ARTIFACT_RATE.name),
            verticalOscillationIdx = cursor.getColumnIndex(SensorType.VERTICAL_OSCILLATION.name),
            groundContactTimeIdx = cursor.getColumnIndex(SensorType.GROUND_CONTACT_TIME.name),
            stepLengthIdx = cursor.getColumnIndex(SensorType.STEP_LENGTH.name),
            verticalRatioIdx = cursor.getColumnIndex(SensorType.VERTICAL_RATIO.name),
            groundContactBalanceIdx = cursor.getColumnIndex(SensorType.GROUND_CONTACT_BALANCE.name),
            temperatureIdx = cursor.getColumnIndex(SensorType.TEMPERATURE.name),
            pedalPowerBalanceIdx = cursor.getColumnIndex(SensorType.PEDAL_POWER_BALANCE.name)
        )

    /** Reads one [WorkoutPathTelemetryRow] from [cursor] at its current row position. */
    fun readRow(
        cursor: Cursor,
        columns: WorkoutPathCursorColumns,
        timeSec: Long
    ): WorkoutPathTelemetryRow = WorkoutPathTelemetryRow(
        distance = cursor.optDouble(columns.distIdx) ?: 0.0,
        altitude = cursor.optDouble(columns.altIdx),
        timeSec = timeSec,
        hr = cursor.optInt(columns.hrIdx),
        power = cursor.optInt(columns.powerIdx),
        cadence = cursor.optInt(columns.cadenceIdx),
        speedMps = cursor.optDouble(columns.speedIdx),
        slope = cursor.optDouble(columns.slopeIdx),
        wPrimeBalKj = cursor.optDouble(columns.wPrimeIdx),
        hrvDfaA1 = cursor.optDouble(columns.hrvDfaIdx),
        hrvRmssd = cursor.optDouble(columns.hrvRmssdIdx),
        hrvArtifactRate = cursor.optDouble(columns.hrvArtifactIdx),
        verticalOscillationCm = cursor.optDouble(columns.verticalOscillationIdx),
        groundContactTimeMs = cursor.optDouble(columns.groundContactTimeIdx),
        stepLengthM = cursor.optDouble(columns.stepLengthIdx),
        verticalRatioPct = cursor.optDouble(columns.verticalRatioIdx),
        groundContactBalancePct = cursor.optDouble(columns.groundContactBalanceIdx),
        temperatureC = cursor.optDouble(columns.temperatureIdx),
        pedalPowerBalancePct = cursor.optDouble(columns.pedalPowerBalanceIdx)
    )

    private fun Cursor.optInt(idx: Int): Int? =
        if (idx != -1 && !isNull(idx)) getInt(idx) else null

    private fun Cursor.optDouble(idx: Int): Double? =
        if (idx != -1 && !isNull(idx)) getDouble(idx) else null
}
