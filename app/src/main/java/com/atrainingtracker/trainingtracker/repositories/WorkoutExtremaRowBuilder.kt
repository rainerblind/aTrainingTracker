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

package com.atrainingtracker.trainingtracker.repositories

import android.content.Context
import android.util.Log
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorSubCategory
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.ui.aftermath.formatExtremaSensorValue
import com.atrainingtracker.trainingtracker.ui.aftermath.resolveExtremaUnitLabel
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.ExtremaDataRow
import com.google.android.gms.maps.model.LatLng
import java.text.DateFormat
import java.text.ParseException
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private const val MILLIS_PER_SECOND = 1000L
private const val MIN_SPEED_FOR_PACE = 0.001

internal data class WorkoutDateTimeResult(
    val date: String,
    val time: String,
    val timestampS: Long,
    val localDateTime: LocalDateTime
)

internal class ExtremaLookup(val records: List<WorkoutSummariesDatabaseManager.ExtremaRecord>) {
    fun value(sensor: SensorType, type: ExtremaType): Double? =
        records.find { it.sensorType == sensor && it.extremaType == type }?.value

    fun pos(sensor: SensorType, type: ExtremaType): LatLng? =
        records.find { it.sensorType == sensor && it.extremaType == type }?.position
}

/**
 * Builds [ExtremaDataRow] summary items and localized start date/time representations for
 * [WorkoutDataMapper].
 */
internal fun buildWorkoutExtremaRows(
    context: Context,
    sensorsToCheck: List<SensorType>,
    bSportType: BSportType,
    lookup: ExtremaLookup
): List<ExtremaDataRow> = sensorsToCheck.flatMap { sensorType ->
    val rows = mutableListOf<ExtremaDataRow>()
    val rawMinVal = lookup.value(sensorType, ExtremaType.MIN)
    val rawMinPos = lookup.pos(sensorType, ExtremaType.MIN)
    val avgVal = lookup.value(sensorType, ExtremaType.AVG)
    val rawMaxVal = lookup.value(sensorType, ExtremaType.MAX)
    val rawMaxPos = lookup.pos(sensorType, ExtremaType.MAX)

    createExtremaRow(context, sensorType, rawMinVal, rawMinPos, avgVal, rawMaxVal, rawMaxPos)?.let(rows::add)
    if (bSportType == BSportType.RUN && sensorType == SensorType.SPEED_mps) {
        createDerivedPaceRow(context, rawMinVal, rawMinPos, avgVal, rawMaxVal, rawMaxPos)?.let(rows::add)
    }
    rows
}

internal fun createExtremaRow(
    context: Context,
    sensorType: SensorType,
    rawMinVal: Double?,
    minPos: LatLng?,
    avgVal: Double?,
    rawMaxVal: Double?,
    maxPos: LatLng?
): ExtremaDataRow? {
    val min = rawMinVal?.let { formatExtremaSensorValue(sensorType, it) }
    val avg = avgVal?.let { formatExtremaSensorValue(sensorType, it) }
    val max = rawMaxVal?.let { formatExtremaSensorValue(sensorType, it) }

    val isRunningDynamics = sensorType.subCategory == SensorSubCategory.RUNNING_DYNAMICS
    val isPedalBalance = sensorType == SensorType.PEDAL_POWER_BALANCE
    val isPositiveOnly = isPositiveOnlySensor(sensorType, isRunningDynamics)
    val isMinRelevant = computeIsMinRelevant(isPedalBalance, isPositiveOnly, rawMinVal, min)
    @Suppress("DEPRECATION")
    val sensorLabel = context.getString(
        if (isPedalBalance) R.string.pedal_power_balance_extrema_label else sensorType.shortNameId
    )

    val data = ExtremaDataRow(
        sensorLabel = sensorLabel,
        unitLabel = resolveExtremaUnitLabel(context, sensorType),
        minValue = min,
        minLatLng = minPos,
        avgValue = avg,
        maxValue = max,
        maxLatLng = maxPos,
        iconResId = resolveExtremaIconRes(sensorType, isRunningDynamics),
        isMinRelevant = isMinRelevant,
        boldMin = sensorType == SensorType.ALTITUDE || sensorType == SensorType.TEMPERATURE,
        boldAvg = sensorType == SensorType.HR || isPositiveOnly || isPedalBalance,
        boldMax = isBoldMaxSensor(sensorType),
        sensorType = sensorType
    )
    return if (data.hasAnyData()) data else null
}

internal fun createDerivedPaceRow(
    context: Context,
    speedMin: Double?,
    minPos: LatLng?,
    speedAvg: Double?,
    speedMax: Double?,
    maxPos: LatLng?
): ExtremaDataRow? {
    val paceType = SensorType.PACE_spm
    val paceAtMaxSpeed = speedMax?.takeIf { it > MIN_SPEED_FOR_PACE }?.let { paceType.myFormatter.format(1.0 / it) }
    val paceAtAvgSpeed = speedAvg?.takeIf { it > MIN_SPEED_FOR_PACE }?.let { paceType.myFormatter.format(1.0 / it) }
    val paceAtMinSpeed = speedMin?.takeIf { it > MIN_SPEED_FOR_PACE }?.let { paceType.myFormatter.format(1.0 / it) }
    val isMinRelevant = speedMax != null && speedMax.isFinite() &&
        speedMax > MIN_SPEED_FOR_PACE && paceAtMaxSpeed != null && paceAtMaxSpeed != "~~"

    @Suppress("DEPRECATION")
    val data = ExtremaDataRow(
        sensorLabel = context.getString(paceType.shortNameId),
        unitLabel = context.getString(MyHelper.getUnitsId(paceType)),
        minValue = paceAtMaxSpeed,
        minLatLng = maxPos,
        avgValue = paceAtAvgSpeed,
        maxValue = paceAtMinSpeed,
        maxLatLng = minPos,
        iconResId = R.drawable.ic_speed,
        isMinRelevant = isMinRelevant,
        boldMin = false,
        boldAvg = true,
        boldMax = false,
        sensorType = paceType
    )
    return if (data.hasAnyData()) data else null
}

internal fun formatWorkoutStartDateTime(context: Context, startTimeString: String?): WorkoutDateTimeResult {
    val dbFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    return try {
        val raw = startTimeString ?: throw ParseException("Date string is null", 0)
        val startTimeDate: Date = dbFormat.parse(raw) ?: throw ParseException("Parsed date is null", 0)
        val localeDateFormat = DateFormat.getDateInstance(DateFormat.DEFAULT)
        val localeTimeFormat = DateFormat.getTimeInstance(DateFormat.SHORT)
        val localDateTime = startTimeDate.toInstant()
            .atZone(ZoneId.systemDefault())
            .toLocalDateTime()

        WorkoutDateTimeResult(
            date = localeDateFormat.format(startTimeDate),
            time = localeTimeFormat.format(startTimeDate),
            timestampS = startTimeDate.time / MILLIS_PER_SECOND,
            localDateTime = localDateTime
        )
    } catch (e: ParseException) {
        Log.e("WorkoutHeaderProvider", "Failed to parse date string: $startTimeString", e)
        WorkoutDateTimeResult(
            date = context.getString(R.string.invalid_date),
            time = "",
            timestampS = 0L,
            localDateTime = LocalDateTime.ofInstant(Instant.EPOCH, ZoneId.systemDefault())
        )
    }
}
