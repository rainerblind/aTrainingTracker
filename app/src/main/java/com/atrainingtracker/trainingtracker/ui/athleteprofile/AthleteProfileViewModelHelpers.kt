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

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import android.app.Application
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.CardioPowerDynamicsRecord
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.ExtremaDataRow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

internal fun observeIsImperialFlow(application: Application): Flow<Boolean> = callbackFlow {
    val prefs = runCatching { PreferenceManager.getDefaultSharedPreferences(application) }.getOrNull()
    fun currentIsImperial(): Boolean {
        val prefVal = prefs?.getString(TrainingApplication.SP_UNITS, null)
        return if (prefVal != null) {
            prefVal == MyUnits.IMPERIAL.name
        } else {
            runCatching { TrainingApplication.getUnit() == MyUnits.IMPERIAL }.getOrDefault(false)
        }
    }
    trySend(currentIsImperial())
    val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == TrainingApplication.SP_UNITS) {
            trySend(currentIsImperial())
        }
    }
    runCatching { prefs?.registerOnSharedPreferenceChangeListener(listener) }
    awaitClose {
        runCatching { prefs?.unregisterOnSharedPreferenceChangeListener(listener) }
    }
}

internal fun WorkoutData.toFinishedSyncKey(
    hrShortLabel: String?,
    powerShortLabel: String?
): FinishedWorkoutSyncKey {
    val cpd: CardioPowerDynamicsRecord? = cardioPowerDynamics
    val rows: List<ExtremaDataRow> = extremaRows.orEmpty()
    return FinishedWorkoutSyncKey(
        id = id,
        finished = finished,
        startTimeS = startTimeS,
        activeTimeSec = activeTimeSec,
        totalTimeSec = totalTimeSec,
        totalDistance = totalDistance,
        sportId = sportId,
        bSportType = bSportType,
        rpe = rpe,
        tss = tss,
        normalizedPowerWatts = normalizedPowerWatts,
        polarSyncPending = polarSyncPending,
        excludeFromPrs = excludeFromPrs,
        cardioTauStart = cpd?.tauStart,
        cardioHr0Start = cpd?.hr0Start,
        cardioKStart = cpd?.kStart,
        cardioHr200Start = cpd?.hr200Start,
        cardioR2Start = cpd?.r2Start,
        cardioRmseStart = cpd?.rmseStart,
        cardioTauEnd = cpd?.tauEnd,
        cardioHr0End = cpd?.hr0End,
        cardioKEnd = cpd?.kEnd,
        cardioHr200End = cpd?.hr200End,
        cardioR2End = cpd?.r2End,
        cardioRmseEnd = cpd?.rmseEnd,
        hrAvg = rows.findExtremaAvg(SensorType.HR, R.drawable.ic_heart_rate, "HR", hrShortLabel),
        powerAvg = rows.findExtremaAvg(SensorType.POWER, R.drawable.ic_power, "Power", powerShortLabel)
    )
}

private fun List<ExtremaDataRow>.findExtremaAvg(
    expectedSensorType: SensorType,
    iconResId: Int,
    canonicalFallbackLabel: String,
    localizedLabel: String?
): String? {
    firstOrNull { it.sensorType == expectedSensorType }?.let { return it.avgValue }
    return firstOrNull { row ->
        row.sensorType == null && (
            row.iconResId == iconResId ||
                row.sensorLabel.equals(canonicalFallbackLabel, ignoreCase = true) ||
                (!localizedLabel.isNullOrEmpty() && row.sensorLabel == localizedLabel)
            )
    }?.avgValue
}

internal data class FinishedWorkoutSyncKey(
    val id: Long,
    val finished: Boolean,
    val startTimeS: Long,
    val activeTimeSec: Long,
    val totalTimeSec: Long,
    val totalDistance: Double,
    val sportId: Long,
    val bSportType: BSportType,
    val rpe: Int?,
    val tss: Double?,
    val normalizedPowerWatts: Double?,
    val polarSyncPending: Boolean,
    val excludeFromPrs: Boolean,
    val cardioTauStart: Double?,
    val cardioHr0Start: Double?,
    val cardioKStart: Double?,
    val cardioHr200Start: Double?,
    val cardioR2Start: Double?,
    val cardioRmseStart: Double?,
    val cardioTauEnd: Double?,
    val cardioHr0End: Double?,
    val cardioKEnd: Double?,
    val cardioHr200End: Double?,
    val cardioR2End: Double?,
    val cardioRmseEnd: Double?,
    val hrAvg: String?,
    val powerAvg: String?
)
