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
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.ui.aftermath.RadarTrafficExtrema
import com.atrainingtracker.trainingtracker.ui.aftermath.RadarTrafficSummary
import com.atrainingtracker.trainingtracker.ui.aftermath.RadarTrafficSummaryCalculator
import com.atrainingtracker.trainingtracker.ui.tracking.PedalPowerBalanceMath
import com.google.android.gms.maps.model.LatLng

private const val MILLIS_PER_SECOND = 1000L
private const val DECOUPLING_BOUNDS = 1000.0
private const val WATTS_TO_KJ_DIVISOR = 1000.0
private const val ALTITUDE_RECONCILE_TOLERANCE_M = 15.0
private const val APEX_MISMATCH_METERS = 25.0
private const val APEX_MISMATCH_METERS_F = 25f

internal fun cleanPositiveMetric(value: Double?): Double? =
    value?.takeIf { it.isFinite() && it > 0.0 && it < Double.MAX_VALUE }

internal fun cleanFiniteDecoupling(value: Double?): Double? =
    value?.takeIf { it.isFinite() && it > -DECOUPLING_BOUNDS && it < DECOUPLING_BOUNDS }

internal fun resolveEffectiveFtpSafe(context: Context, startTimeS: Long): Double = runCatching {
    SettingsDataStoreJavaHelper.resolveEffectiveFtpAt(context, startTimeS * MILLIS_PER_SECOND)?.toDouble() ?: 0.0
}.getOrDefault(0.0)

internal fun resolveEffectiveWeightSafe(context: Context, startTimeS: Long): Double = runCatching {
    SettingsDataStoreJavaHelper.resolveEffectiveWeightKgAt(context, startTimeS * MILLIS_PER_SECOND).toDouble()
}.getOrDefault(0.0)

internal data class AerobicEfficiencyInput(
    val powerEf: Double?,
    val powerDecouplingPct: Double?,
    val speedEf: Double?,
    val speedDecouplingPct: Double?,
    val avgHrBpm: Double?,
    val avgPowerWatts: Double?,
    val avgSpeedMps: Double?,
    val bSportType: BSportType
)

internal fun computeAerobicEfficiencySummary(
    input: AerobicEfficiencyInput
): WorkoutDataMapper.AerobicEfficiencySummary {
    val validPowerEf = cleanPositiveMetric(input.powerEf)
    val validPowerDec = cleanFiniteDecoupling(input.powerDecouplingPct)
    val validSpeedEf = cleanPositiveMetric(input.speedEf)
    val validSpeedDec = cleanFiniteDecoupling(input.speedDecouplingPct)
    val validHr = cleanPositiveMetric(input.avgHrBpm)
    val validPowerAvg = cleanPositiveMetric(input.avgPowerWatts)
    val validSpeedAvg = cleanPositiveMetric(input.avgSpeedMps)

    val (ef, dec, isPower) = when {
        validPowerEf != null || validPowerDec != null -> Triple(
            validPowerEf ?: computeFallbackPowerEf(validPowerAvg, validHr),
            validPowerDec,
            true
        )
        validSpeedEf != null || validSpeedDec != null -> Triple(
            validSpeedEf ?: computeFallbackSpeedEf(validSpeedAvg, validHr),
            validSpeedDec,
            false
        )
        validHr != null && validPowerAvg != null && (input.bSportType != BSportType.RUN || validSpeedAvg == null) ->
            Triple(PowerPhysiologyCalculator.calculateEfficiencyFactorPower(validPowerAvg, validHr), null, true)
        validHr != null && validSpeedAvg != null ->
            Triple(PowerPhysiologyCalculator.calculateEfficiencyFactorSpeed(validSpeedAvg, validHr), null, false)
        else -> Triple(null, null, input.bSportType != BSportType.RUN)
    }

    val isHighDrift = dec != null && dec >= PowerPhysiologyCalculator.AEROBIC_DECOUPLING_DRIFT_THRESHOLD_PCT
    return WorkoutDataMapper.AerobicEfficiencySummary(
        efficiencyFactor = ef,
        aerobicDecouplingPct = dec,
        isPowerBasedEfficiency = isPower,
        isAerobicDecouplingHighDrift = isHighDrift
    )
}

private fun computeFallbackPowerEf(avgPower: Double?, avgHr: Double?): Double? =
    if (avgPower != null && avgHr != null) {
        PowerPhysiologyCalculator.calculateEfficiencyFactorPower(avgPower, avgHr)
    } else {
        null
    }

private fun computeFallbackSpeedEf(avgSpeed: Double?, avgHr: Double?): Double? =
    if (avgSpeed != null && avgHr != null) {
        PowerPhysiologyCalculator.calculateEfficiencyFactorSpeed(avgSpeed, avgHr)
    } else {
        null
    }

internal data class PowerTrainingInput(
    val npEnd: Double?,
    val npAvg: Double?,
    val ifEnd: Double?,
    val ifAvg: Double?,
    val tssEnd: Double?,
    val tssAvg: Double?,
    val tssMax: Double?,
    val workEnd: Double?,
    val workAvg: Double?,
    val workMax: Double?,
    val ptwAvg: Double?,
    val ptwMax: Double?,
    val avgPowerWatts: Double?,
    val maxPowerWatts: Double?,
    val activeTimeSec: Long,
    val effectiveFtpWatts: Double,
    val effectiveWeightKg: Double
)

internal fun computePowerTrainingSummary(input: PowerTrainingInput): WorkoutDataMapper.PowerTrainingSummary {
    val validNp = firstPositive(input.npEnd, input.npAvg)
    val validAvgPower = cleanPositiveMetric(input.avgPowerWatts)
    val validMaxPower = cleanPositiveMetric(input.maxPowerWatts)
    val validIf = firstPositive(input.ifEnd, input.ifAvg)
    val validTss = firstPositive(input.tssEnd, input.tssMax, input.tssAvg)
    val validWorkKj = firstPositive(input.workEnd, input.workMax, input.workAvg)
    val validAvgPtw = cleanPositiveMetric(input.ptwAvg)
    val validMaxPtw = cleanPositiveMetric(input.ptwMax)

    val hasAnyMetric = listOf(
        validNp, validAvgPower, validMaxPower, validIf, validTss, validWorkKj, validAvgPtw, validMaxPtw
    ).any { it != null }
    if (!hasAnyMetric) return WorkoutDataMapper.PowerTrainingSummary()

    val effectiveNp = validNp ?: validAvgPower
    val resolvedVi = computeVariabilityIndex(validNp, validAvgPower)
    val resolvedIf = validIf ?: computeIntensityFactor(effectiveNp, input.effectiveFtpWatts)
    val resolvedTss = validTss ?: computeTss(input.activeTimeSec, effectiveNp, resolvedIf, input.effectiveFtpWatts)
    val resolvedWorkKj = validWorkKj ?: computeWorkKj(validAvgPower, input.activeTimeSec)
    val resolvedAvgPtw = validAvgPtw ?: computePowerToWeight(validAvgPower, input.effectiveWeightKg)
    val resolvedMaxPtw = validMaxPtw ?: computePowerToWeight(validMaxPower, input.effectiveWeightKg)

    return WorkoutDataMapper.PowerTrainingSummary(
        normalizedPowerWatts = effectiveNp,
        intensityFactor = resolvedIf,
        tss = resolvedTss,
        workKj = resolvedWorkKj,
        avgPowerToWeight = resolvedAvgPtw,
        maxPowerToWeight = resolvedMaxPtw,
        variabilityIndex = resolvedVi
    )
}

private fun firstPositive(vararg values: Double?): Double? = values.firstNotNullOfOrNull(::cleanPositiveMetric)

private fun computeVariabilityIndex(validNp: Double?, validAvgPower: Double?): Double? =
    if (validNp != null && validAvgPower != null) {
        PowerPhysiologyCalculator.calculateVariabilityIndex(validNp, validAvgPower)
    } else {
        null
    }

private fun computeIntensityFactor(effectiveNp: Double?, effectiveFtpWatts: Double): Double? =
    if (effectiveNp != null && effectiveFtpWatts > 0.0) {
        PowerPhysiologyCalculator.calculateIntensityFactor(effectiveNp, effectiveFtpWatts)
    } else {
        null
    }

private fun computeTss(
    activeTimeSec: Long,
    effectiveNp: Double?,
    resolvedIf: Double?,
    effectiveFtpWatts: Double
): Double? {
    val hasPowerInputs = effectiveNp != null && resolvedIf != null
    val hasValidScale = activeTimeSec > 0L && effectiveFtpWatts > 0.0
    return if (hasPowerInputs && hasValidScale) {
        PowerPhysiologyCalculator.calculateTss(activeTimeSec.toDouble(), effectiveNp, resolvedIf, effectiveFtpWatts)
    } else {
        null
    }
}

private fun computeWorkKj(avgPower: Double?, activeTimeSec: Long): Double? =
    if (avgPower != null && activeTimeSec > 0L) (avgPower * activeTimeSec.toDouble()) / WATTS_TO_KJ_DIVISOR else null

private fun computePowerToWeight(power: Double?, weightKg: Double): Double? =
    if (power != null && weightKg > 0.0) PowerPhysiologyCalculator.calculatePowerToWeight(power, weightKg) else null

internal fun resolveEffectiveStreamMin(
    streamPoints: List<Double>,
    streamMin: Double,
    recordedMin: Double?
): Double {
    val isSuspiciousZeroMin = streamMin == 0.0 && recordedMin != null && recordedMin > ALTITUDE_RECONCILE_TOLERANCE_M
    if (!isSuspiciousZeroMin) return streamMin
    val nonZeroMin = streamPoints.asSequence().filter { it != 0.0 && !it.isNaN() }.minOrNull()
    return when {
        nonZeroMin == null -> recordedMin
        nonZeroMin > ALTITUDE_RECONCILE_TOLERANCE_M -> minOf(recordedMin, nonZeroMin)
        else -> streamMin
    }
}

internal fun shouldHealApex(
    startLatLng: LatLng,
    recordedMaxDisp: Double?,
    recordedApex: LatLng?,
    calculatedMax: Double,
    calculatedApex: LatLng
): Boolean {
    if (recordedApex == null || recordedMaxDisp == null) return true
    val recordedDistToApex = WorkoutClusterEngine.distanceBetween(startLatLng, recordedApex).toDouble()
    val apexMismatch = WorkoutClusterEngine.distanceBetween(recordedApex, calculatedApex) > APEX_MISMATCH_METERS_F
    return apexMismatch || calculatedMax > recordedDistToApex + APEX_MISMATCH_METERS
}

internal fun isPositiveOnlySensor(sensorType: SensorType, isRunningDynamics: Boolean): Boolean =
    sensorType == SensorType.SPEED_mps || sensorType == SensorType.PACE_spm ||
        sensorType == SensorType.CADENCE || sensorType == SensorType.POWER || isRunningDynamics

internal fun isBoldMaxSensor(sensorType: SensorType): Boolean =
    sensorType == SensorType.HR || sensorType == SensorType.POWER ||
        sensorType == SensorType.ALTITUDE || sensorType == SensorType.TEMPERATURE

internal fun computeIsMinRelevant(
    isPedalBalance: Boolean,
    isPositiveOnly: Boolean,
    rawMinVal: Double?,
    formattedMin: String?
): Boolean = when {
    isPedalBalance ->
        PedalPowerBalanceMath.isValidBalancePct(rawMinVal) && formattedMin != null && formattedMin != "--"
    !isPositiveOnly -> true
    else -> rawMinVal != null && rawMinVal.isFinite() && rawMinVal > 0.0 &&
        formattedMin != null && formattedMin != "~~" && formattedMin != "--"
}

internal fun computeWPrimeBalSummary(
    rawMinWPrimeBalKj: Double?,
    effectiveWPrimeKj: Double,
    hasPowerData: Boolean
): Triple<Double?, Double?, Boolean> {
    val validMinKj = if (hasPowerData) {
        rawMinWPrimeBalKj?.takeIf { !it.isNaN() && !it.isInfinite() && it >= 0.0 && it < Double.MAX_VALUE }
    } else {
        null
    }
    if (validMinKj == null) return Triple(null, null, false)
    val pct = if (effectiveWPrimeKj > 0.0) {
        PowerPhysiologyCalculator.calculateWPrimeBalancePct(
            wPrimeBal = validMinKj,
            wPrimeTotal = effectiveWPrimeKj
        )
    } else {
        null
    }
    val isEmptyTank = pct != null && pct < PowerPhysiologyCalculator.EMPTY_TANK_WARNING_THRESHOLD_PCT
    return Triple(validMinKj, pct, isEmptyTank)
}

internal fun computePowerSummaryFromLookup(
    snapshot: WorkoutDataMapper.RawCursorSnapshot,
    lookup: ExtremaLookup,
    avgPower: Double?,
    maxPower: Double?,
    effectiveFtpWatts: Double,
    effectiveWeightKg: Double
): WorkoutDataMapper.PowerTrainingSummary = computePowerTrainingSummary(
    PowerTrainingInput(
        npEnd = lookup.value(SensorType.NORMALIZED_POWER, ExtremaType.END),
        npAvg = lookup.value(SensorType.NORMALIZED_POWER, ExtremaType.AVG),
        ifEnd = lookup.value(SensorType.INTENSITY_FACTOR, ExtremaType.END),
        ifAvg = lookup.value(SensorType.INTENSITY_FACTOR, ExtremaType.AVG),
        tssEnd = lookup.value(SensorType.TSS, ExtremaType.END),
        tssAvg = lookup.value(SensorType.TSS, ExtremaType.AVG),
        tssMax = lookup.value(SensorType.TSS, ExtremaType.MAX),
        workEnd = lookup.value(SensorType.WORK_KJ, ExtremaType.END),
        workAvg = lookup.value(SensorType.WORK_KJ, ExtremaType.AVG),
        workMax = lookup.value(SensorType.WORK_KJ, ExtremaType.MAX),
        ptwAvg = lookup.value(SensorType.POWER_TO_WEIGHT, ExtremaType.AVG),
        ptwMax = lookup.value(SensorType.POWER_TO_WEIGHT, ExtremaType.MAX),
        avgPowerWatts = avgPower,
        maxPowerWatts = maxPower,
        activeTimeSec = snapshot.activeTimeSec,
        effectiveFtpWatts = effectiveFtpWatts,
        effectiveWeightKg = effectiveWeightKg
    )
)

internal fun computeSnapshotRadarSummary(
    snapshot: WorkoutDataMapper.RawCursorSnapshot,
    lookup: ExtremaLookup
): RadarTrafficSummary? = RadarTrafficSummaryCalculator.fromExtrema(
    RadarTrafficExtrema(
        totalVehiclesVal = lookup.value(SensorType.RADAR_VEHICLE_COUNT, ExtremaType.MAX)
            ?: lookup.value(SensorType.RADAR_VEHICLE_COUNT, ExtremaType.END),
        maxApproachSpeedVal = lookup.value(SensorType.RADAR_APPROACH_SPEED_mps, ExtremaType.MAX),
        maxVehicleSpeedVal = null,
        highThreatPassVal = null,
        totalDistanceM = snapshot.totalDistance,
        activeTimeSec = snapshot.activeTimeSec,
        riderMaxSpeedMps = lookup.value(SensorType.SPEED_mps, ExtremaType.MAX),
        minPassingDistanceVal = lookup.value(SensorType.RADAR_PASSING_DISTANCE_m, ExtremaType.MIN),
        heavyVehicleCountVal = lookup.value(SensorType.RADAR_LARGE_VEHICLE_COUNT, ExtremaType.MAX)
    )
)

internal fun resolveExtremaIconRes(sensorType: SensorType, isRunningDynamics: Boolean): Int? = when {
    sensorType == SensorType.HR -> R.drawable.ic_heart_rate
    sensorType == SensorType.SPEED_mps || sensorType == SensorType.PACE_spm -> R.drawable.ic_speed
    sensorType == SensorType.CADENCE || isRunningDynamics -> R.drawable.ic_cadence
    sensorType == SensorType.POWER || sensorType == SensorType.PEDAL_POWER_BALANCE -> R.drawable.ic_power
    sensorType == SensorType.ALTITUDE -> R.drawable.ic_altitude
    sensorType == SensorType.TEMPERATURE -> R.drawable.ic_temp_max
    else -> null
}
