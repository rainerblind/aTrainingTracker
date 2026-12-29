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

package com.atrainingtracker.trainingtracker.ui.map

import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.sensor.RunningDynamicsMath
import com.atrainingtracker.banalservice.sensor.formater.GroundContactBalanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.PaceFormatter
import com.atrainingtracker.banalservice.sensor.formater.SpeedFormatter
import com.atrainingtracker.banalservice.sensor.formater.StepLengthFormatter
import com.atrainingtracker.banalservice.sensor.formater.VerticalOscillationFormatter
import com.atrainingtracker.banalservice.sensor.formater.VerticalRatioFormatter
import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.tracking.PedalPowerBalanceMath
import java.util.Locale
import kotlin.math.abs

/**
 * Utility functions for extracting and formatting continuous telemetry metric values
 * (REQ-UI-206 / ATT-1740, REQ-UI-260 / ATT-2031).
 */
object TelemetryMetricUtils {

    private const val MIN_VALID_PACE_SPEED_MPS = 0.55
    private const val METERS_PER_KM = 1000.0
    private const val SECONDS_PER_MINUTE_DOUBLE = 60.0
    private const val SECONDS_PER_MINUTE_INT = 60
    private const val MAX_PACE_MINUTES = 20.0
    private const val HRV_MAX_CLEAN_ARTIFACT_RATE = 5.0
    private const val METRIC_SHORT_SPAN_THRESHOLD_M = 1500
    private const val ZERO_SNAP_EPSILON = 0.05
    private const val DEFAULT_MILESTONE_MIN_SPACING_PX = 36f

    /** Mathematical average symbol (`U+00D8`) used on telemetry Y-axis average reference labels (`REQ-UI-2797.2`). */
    const val AVERAGE_SYMBOL = "\u00D8"

    /**
     * Efficiently searches for the nearest [PathPoint] to the given [targetValue] along the timeline
     * in O(log N) time using binary search (REQ-UI-260 / ATT-2031).
     *
     * Exploits the monotonic ordering of [points] by distance (default) or elapsed seconds
     * ([isTimeDomain] = true). Guarantees 100% numerical parity with linear `minByOrNull`
     * nearest-neighbor resolution, including tie-breaking toward the earlier point.
     */
    fun findNearestPoint(
        points: List<PathPoint>,
        targetValue: Double,
        isTimeDomain: Boolean = false
    ): PathPoint? = when {
        points.isEmpty() || targetValue.isNaN() -> null
        points.size == 1 -> points[0]
        targetValue == Double.NEGATIVE_INFINITY -> points.first()
        targetValue == Double.POSITIVE_INFINITY -> points.last()
        isTimeDomain -> findNearestByTime(points, targetValue)
        else -> findNearestByDistance(points, targetValue)
    }

    private fun findNearestByTime(points: List<PathPoint>, targetValue: Double): PathPoint {
        val target = targetValue.toLong()
        val index = points.binarySearch { it.timeSec.compareTo(target) }
        val insertionPoint = if (index >= 0) index else -(index + 1)
        return when {
            target <= points.first().timeSec || insertionPoint <= 0 -> points.first()
            target >= points.last().timeSec || insertionPoint >= points.size -> points.last()
            index >= 0 -> points[index]
            else -> {
                val left = points[insertionPoint - 1]
                val right = points[insertionPoint]
                if (abs(right.timeSec - targetValue) < abs(left.timeSec - targetValue)) right else left
            }
        }
    }

    private fun findNearestByDistance(points: List<PathPoint>, targetValue: Double): PathPoint {
        val index = points.binarySearch { it.distance.compareTo(targetValue) }
        val insertionPoint = if (index >= 0) index else -(index + 1)
        return when {
            targetValue <= points.first().distance || insertionPoint <= 0 -> points.first()
            targetValue >= points.last().distance || insertionPoint >= points.size -> points.last()
            index >= 0 -> points[index]
            else -> {
                val left = points[insertionPoint - 1]
                val right = points[insertionPoint]
                if (abs(right.distance - targetValue) < abs(left.distance - targetValue)) right else left
            }
        }
    }

    /**
     * Searches for the nearest [TelemetrySourcePoint] sample to [targetValue] in O(log N) time (REQ-PER-042.3).
     */
    fun findNearestSourceValue(
        points: List<TelemetrySourcePoint>,
        targetValue: Double,
        isTimeDomain: Boolean = false
    ): Double? = when {
        points.isEmpty() || targetValue.isNaN() -> null
        targetValue == Double.NEGATIVE_INFINITY -> points.first().value
        targetValue == Double.POSITIVE_INFINITY -> points.last().value
        else -> {
            val coordAt: (Int) -> Double = { idx ->
                if (isTimeDomain) points[idx].timeSec.toDouble() else points[idx].distance
            }
            points[nearestIndexByCoord(points.size, targetValue, coordAt)].value
        }
    }

    private fun nearestIndexByCoord(
        size: Int,
        targetValue: Double,
        coordAt: (Int) -> Double
    ): Int {
        if (size <= 1 || targetValue.isNaN()) return 0
        val firstCoord = coordAt(0)
        val lastCoord = coordAt(size - 1)
        var result: Int? = when {
            firstCoord.isFinite() && targetValue <= firstCoord -> 0
            lastCoord.isFinite() && targetValue >= lastCoord -> size - 1
            else -> null
        }
        var low = 0
        var high = size - 1
        while (result == null && low <= high) {
            val mid = (low + high) ushr 1
            val midVal = coordAt(mid)
            when {
                !midVal.isFinite() -> result = mid
                midVal < targetValue -> low = mid + 1
                midVal > targetValue -> high = mid - 1
                else -> result = mid
            }
        }
        return result ?: run {
            val leftIdx = high.coerceIn(0, size - 1)
            val rightIdx = low.coerceIn(0, size - 1)
            val leftDiff = abs(coordAt(leftIdx) - targetValue)
            val rightDiff = abs(coordAt(rightIdx) - targetValue)
            when {
                !leftDiff.isFinite() -> rightIdx
                !rightDiff.isFinite() -> leftIdx
                rightDiff < leftDiff -> rightIdx
                else -> leftIdx
            }
        }
    }

    /** Checks whether valid heart rate samples exist in [path]. */
    fun hasHeartRateData(path: List<PathPoint>?): Boolean =
        !path.isNullOrEmpty() && path.any { it.hr != null && it.hr > 0 }

    /** Checks whether valid speed samples exist in [path]. */
    fun hasSpeedData(path: List<PathPoint>?): Boolean =
        !path.isNullOrEmpty() && path.any { it.speedMps != null && it.speedMps.isFinite() && it.speedMps > 0.0 }

    /** Checks whether valid cycling power samples exist in [path]. */
    fun hasPowerData(path: List<PathPoint>?): Boolean =
        !path.isNullOrEmpty() && path.any { it.power != null && it.power > 0 }

    /** Checks whether valid cadence samples exist in [path] (REQ-PER-042.2). */
    fun hasCadenceData(path: List<PathPoint>?): Boolean =
        !path.isNullOrEmpty() && path.any { it.cadence != null && it.cadence > 0 }

    /** Checks whether valid slope/grade samples (including 0% and negative descents) exist in [path]. */
    fun hasSlopeData(path: List<PathPoint>?): Boolean =
        !path.isNullOrEmpty() && path.any { it.slope != null && it.slope.isFinite() }

    /**
     * Converts raw speed in m/s to user display pace in decimal minutes (min/km or min/mi) clamped to
     * `[paceCeilingMinKm, 20.0]`, returning null for standstill/invalid samples (`< 0.55 m/s`).
     */
    fun convertSpeedMpsToPaceMinutes(
        speedMps: Double,
        unit: MyUnits,
        paceCeilingMinKm: Float = TuningPreferencesDefaults.DEFAULT_PACE_CEILING_MIN_KM
    ): Double? {
        if (!speedMps.isFinite() || speedMps < MIN_VALID_PACE_SPEED_MPS) return null
        val secPerKm = METERS_PER_KM / speedMps
        val unitRatio = BANALService.METER_PER_MILE / METERS_PER_KM
        val secPerUnit = if (unit == MyUnits.METRIC) secPerKm else secPerKm * unitRatio
        val effectiveCeiling = if (unit == MyUnits.METRIC) {
            paceCeilingMinKm.toDouble()
        } else {
            paceCeilingMinKm.toDouble() * unitRatio
        }
        return (secPerUnit / SECONDS_PER_MINUTE_DOUBLE).coerceIn(effectiveCeiling, MAX_PACE_MINUTES)
    }

    /**
     * Checks whether valid Skiba W'bal samples exist in [path] (`REQ-UI-399.3`).
     * Strictly gated on [hasPowerData] to suppress phantom flat-line W'-Bilanz charts.
     */
    fun hasWPrimeBalData(path: List<PathPoint>?): Boolean =
        !path.isNullOrEmpty() && hasPowerData(path) && path.any {
            it.wPrimeBalKj != null && it.wPrimeBalKj.isFinite() && it.wPrimeBalKj >= 0.0
        }

    /** Checks whether valid HRV telemetry samples (DFA a1 or rMSSD) exist in [path] (REQ-PER-035.1). */
    fun hasHrvData(path: List<PathPoint>?): Boolean =
        !path.isNullOrEmpty() && path.any {
            (it.hrvDfaA1 != null && it.hrvDfaA1.isFinite()) ||
                (it.hrvRmssd != null && it.hrvRmssd.isFinite() && it.hrvRmssd >= 0.0)
        }

    /** Checks whether valid DFA a1 samples exist in [path] (REQ-PER-035.1). */
    fun hasHrvDfaA1Data(path: List<PathPoint>?): Boolean =
        !path.isNullOrEmpty() && path.any { it.hrvDfaA1 != null && it.hrvDfaA1.isFinite() }

    /** Checks whether valid rMSSD samples exist in [path] (REQ-PER-035.1). */
    fun hasHrvRmssdData(path: List<PathPoint>?): Boolean =
        !path.isNullOrEmpty() && path.any { it.hrvRmssd != null && it.hrvRmssd.isFinite() && it.hrvRmssd >= 0.0 }

    /** Checks whether valid positive Vertical Oscillation (`cm`) samples exist in [path]. */
    fun hasVerticalOscillationData(path: List<PathPoint>?): Boolean =
        !path.isNullOrEmpty() && path.any {
            val vo = it.verticalOscillationCm
            vo != null && vo.isFinite() && vo > 0.0
        }

    /** Checks whether valid positive Ground Contact Time (`ms`) samples exist in [path]. */
    fun hasGroundContactTimeData(path: List<PathPoint>?): Boolean =
        !path.isNullOrEmpty() && path.any {
            val gct = it.groundContactTimeMs
            gct != null && gct.isFinite() && gct > 0.0
        }

    /** Checks whether valid positive Step Length (`m`) samples exist in [path]. */
    fun hasStepLengthData(path: List<PathPoint>?): Boolean =
        !path.isNullOrEmpty() && path.any {
            val sl = it.stepLengthM
            sl != null && sl.isFinite() && sl > 0.0
        }

    /** Checks whether valid positive Vertical Ratio (`%`) samples exist in [path]. */
    fun hasVerticalRatioData(path: List<PathPoint>?): Boolean =
        !path.isNullOrEmpty() && path.any {
            val vr = it.verticalRatioPct
            vr != null && vr.isFinite() && vr > 0.0
        }

    /** Checks whether valid Ground Contact Balance (`%` Left share in `(0, 100]`) samples exist. */
    fun hasGroundContactBalanceData(path: List<PathPoint>?): Boolean =
        !path.isNullOrEmpty() && path.any {
            val bal = it.groundContactBalancePct
            bal != null && bal.isFinite() && bal > 0.0 && bal <= RunningDynamicsChartMath.GCT_BALANCE_MAX_PCT
        }

    /** Checks whether valid finite Temperature (`°C`, including `0.0` and negative values) exist. */
    fun hasTemperatureData(path: List<PathPoint>?): Boolean =
        !path.isNullOrEmpty() && path.any {
            val temp = it.temperatureC
            temp != null && temp.isFinite()
        }

    /**
     * Checks whether [path] contains valid non-coasting L/R Pedal Power Balance telemetry (`REQ-REV-030.3`).
     */
    fun hasPedalPowerBalanceData(path: List<PathPoint>?): Boolean {
        if (path.isNullOrEmpty()) return false
        val hasPowerChannel = path.any { it.power != null }
        return path.any {
            PedalPowerBalanceMath.isValidActiveBalanceSample(
                balancePct = it.pedalPowerBalancePct,
                powerWatts = it.power?.toDouble(),
                hasPowerChannel = hasPowerChannel
            )
        }
    }

    /**
     * Checks whether [path] contains valid non-coasting L/R Pedal Power Balance telemetry (`REQ-REV-030.3`).
     */
    fun hasPedalPowerBalanceData(path: List<PathPoint>?): Boolean {
        if (path.isNullOrEmpty()) return false
        val hasPowerChannel = path.any { it.power != null }
        return path.any {
            PedalPowerBalanceMath.isValidActiveBalanceSample(
                balancePct = it.pedalPowerBalancePct,
                powerWatts = it.power?.toDouble(),
                hasPowerChannel = hasPowerChannel
            )
        }
    }

    /**
     * Extracts scalar value for a given [PathPoint] according to [metricType] and [unit].
     * Returns null if sample is invalid or unrecorded.
     */
    fun extractMetricValue(
        point: PathPoint,
        metricType: TelemetryMetricType,
        unit: MyUnits,
        paceCeilingMinKm: Float = TuningPreferencesDefaults.DEFAULT_PACE_CEILING_MIN_KM,
        hasPowerChannel: Boolean = point.power != null
    ): Double? = when (metricType) {
        TelemetryMetricType.HEART_RATE -> point.hr?.takeIf { it > 0 }?.toDouble()
        TelemetryMetricType.SPEED -> point.speedMps?.takeIf { it.isFinite() && it > 0.0 }?.let {
            MyHelper.mps2userUnit(it, unit)
        }
        TelemetryMetricType.PACE -> point.speedMps?.let {
            convertSpeedMpsToPaceMinutes(it, unit, paceCeilingMinKm)
        }
        TelemetryMetricType.POWER -> point.power?.takeIf { it >= 0 }?.toDouble()
        TelemetryMetricType.CADENCE -> point.cadence?.takeIf { it > 0 }?.toDouble()
        TelemetryMetricType.SLOPE -> point.slope?.takeIf { it.isFinite() }
        TelemetryMetricType.ALTITUDE -> point.altitude?.takeIf { it.isFinite() }
        TelemetryMetricType.W_PRIME_BAL -> point.wPrimeBalKj?.takeIf { it.isFinite() && it >= 0.0 }
        TelemetryMetricType.HRV_DFA_A1 -> point.hrvDfaA1?.takeIf { it.isFinite() }
        TelemetryMetricType.HRV_RMSSD -> point.hrvRmssd?.takeIf { it.isFinite() && it >= 0.0 }
        TelemetryMetricType.VERTICAL_OSCILLATION,
        TelemetryMetricType.GROUND_CONTACT_TIME,
        TelemetryMetricType.STEP_LENGTH,
        TelemetryMetricType.VERTICAL_RATIO,
        TelemetryMetricType.GROUND_CONTACT_BALANCE,
        TelemetryMetricType.PEDAL_POWER_BALANCE,
        TelemetryMetricType.TEMPERATURE -> extractExtendedMetricValue(point, metricType, unit, hasPowerChannel)
    }

    private fun extractExtendedMetricValue(
        point: PathPoint,
        metricType: TelemetryMetricType,
        unit: MyUnits,
        hasPowerChannel: Boolean = point.power != null
    ): Double? = when (metricType) {
        TelemetryMetricType.VERTICAL_OSCILLATION -> point.verticalOscillationCm
            ?.takeIf { it.isFinite() && it > 0.0 }
            ?.let { RunningDynamicsChartMath.verticalOscillationToDisplayUnit(it, unit) }
        TelemetryMetricType.GROUND_CONTACT_TIME -> point.groundContactTimeMs?.takeIf { it.isFinite() && it > 0.0 }
        TelemetryMetricType.STEP_LENGTH -> point.stepLengthM
            ?.takeIf { it.isFinite() && it > 0.0 }
            ?.let { RunningDynamicsChartMath.stepLengthToDisplayUnit(it, unit) }
        TelemetryMetricType.VERTICAL_RATIO -> point.verticalRatioPct?.takeIf { it.isFinite() && it > 0.0 }
        TelemetryMetricType.GROUND_CONTACT_BALANCE -> point.groundContactBalancePct?.takeIf {
            it.isFinite() && it > 0.0 && it <= RunningDynamicsChartMath.GCT_BALANCE_MAX_PCT
        }
        TelemetryMetricType.PEDAL_POWER_BALANCE -> point.pedalPowerBalancePct?.takeIf {
            PedalPowerBalanceMath.isValidActiveBalanceSample(
                balancePct = it,
                powerWatts = point.power?.toDouble(),
                hasPowerChannel = hasPowerChannel
            )
        }
        TelemetryMetricType.TEMPERATURE -> point.temperatureC
            ?.takeIf { it.isFinite() }
            ?.let { RunningDynamicsChartMath.temperatureToDisplayUnit(it, unit) }
        else -> null
    }

    /**
     * Computes the entire-workout overall average for [metricType] across all valid samples in [points]
     * (`REQ-UI-2797.1` / `ATT-9170`).
     */
    fun computeWorkoutAverage(
        points: List<PathPoint>,
        metricType: TelemetryMetricType,
        unit: MyUnits = MyUnits.METRIC
    ): Double? = when {
        points.isEmpty() -> null
        metricType == TelemetryMetricType.PACE -> computePaceWorkoutAverage(points, unit)
        metricType == TelemetryMetricType.HRV_DFA_A1 ||
            metricType == TelemetryMetricType.HRV_RMSSD -> computeHrvWorkoutAverage(points, metricType, unit)
        metricType == TelemetryMetricType.PEDAL_POWER_BALANCE -> computePedalBalanceWorkoutAverage(points)
        else -> computeArithmeticWorkoutAverage(points, metricType, unit)
    }

    private fun computePaceWorkoutAverage(points: List<PathPoint>, unit: MyUnits): Double? {
        var speedSum = 0.0
        var speedCount = 0
        for (pt in points) {
            val mps = pt.speedMps
            if (mps != null && mps.isFinite() && mps > 0.0) {
                speedSum += mps
                speedCount++
            }
        }
        val meanSpeedMps = if (speedCount > 0) speedSum / speedCount else 0.0
        return if (!meanSpeedMps.isFinite() || meanSpeedMps <= 0.0) {
            null
        } else {
            val unitMeters = if (unit == MyUnits.METRIC) METERS_PER_KM else BANALService.METER_PER_MILE
            ((unitMeters / meanSpeedMps) / SECONDS_PER_MINUTE_DOUBLE).takeIf { it.isFinite() && it > 0.0 }
        }
    }

    private fun computeHrvWorkoutAverage(
        points: List<PathPoint>,
        metricType: TelemetryMetricType,
        unit: MyUnits
    ): Double? {
        var cleanSum = 0.0
        var cleanCount = 0
        var allSum = 0.0
        var allCount = 0
        for (pt in points) {
            val value = extractMetricValue(pt, metricType, unit)
            if (value != null && value.isFinite()) {
                allSum += value
                allCount++
                val artifactRate = pt.hrvArtifactRate
                if (artifactRate == null || artifactRate <= HRV_MAX_CLEAN_ARTIFACT_RATE) {
                    cleanSum += value
                    cleanCount++
                }
            }
        }
        val mean = when {
            cleanCount > 0 -> cleanSum / cleanCount
            allCount > 0 -> allSum / allCount
            else -> null
        }
        return mean?.takeIf { it.isFinite() }
    }

    private fun computePedalBalanceWorkoutAverage(points: List<PathPoint>): Double? {
        val hasPowerChannel = points.any { it.power != null }
        var sum = 0.0
        var count = 0
        for (pt in points) {
            val bal = pt.pedalPowerBalancePct
            if (PedalPowerBalanceMath.isValidActiveBalanceSample(bal, pt.power?.toDouble(), hasPowerChannel)) {
                sum += bal!!
                count++
            }
        }
        return if (count == 0) null else (sum / count).takeIf { it.isFinite() }
    }

    private fun computeArithmeticWorkoutAverage(
        points: List<PathPoint>,
        metricType: TelemetryMetricType,
        unit: MyUnits
    ): Double? {
        var sum = 0.0
        var count = 0
        for (pt in points) {
            val value = extractMetricValue(pt, metricType, unit)
            if (value != null && value.isFinite()) {
                sum += value
                count++
            }
        }
        return if (count == 0) null else (sum / count).takeIf { it.isFinite() }
    }

    /**
     * Formats a scalar metric value using the canonical compact Y-axis style for [metricType]
     * (`REQ-UI-2797.2` / `ATT-9170`).
     */
    fun formatYAxisValue(
        value: Double,
        metricType: TelemetryMetricType,
        locale: Locale = Locale.getDefault(),
        roundIntegerMetrics: Boolean = false
    ): String {
        if (!value.isFinite()) return ""
        return when (metricType) {
            TelemetryMetricType.PACE -> formatPaceMinutes(value)
            TelemetryMetricType.HRV_DFA_A1 -> String.format(locale, "%.2f", value)
            TelemetryMetricType.HRV_RMSSD -> TelemetryZoneMath.formatHrvRmssdAxisLabel(value, locale)
            TelemetryMetricType.VERTICAL_OSCILLATION -> String.format(locale, "%.1f", value)
            TelemetryMetricType.GROUND_CONTACT_TIME -> "${kotlin.math.round(value).toInt()}"
            TelemetryMetricType.STEP_LENGTH -> String.format(locale, "%.2f", value)
            TelemetryMetricType.VERTICAL_RATIO -> String.format(locale, "%.1f", value)
            TelemetryMetricType.GROUND_CONTACT_BALANCE -> String.format(locale, "%.1f%%", value)
            TelemetryMetricType.PEDAL_POWER_BALANCE -> PedalPowerBalanceMath.formatCompactSplit(value)
            TelemetryMetricType.TEMPERATURE -> formatTemperatureYAxisValue(value, locale, roundIntegerMetrics)
            TelemetryMetricType.SLOPE -> "${kotlin.math.round(value).toInt()}%"
            else -> if (roundIntegerMetrics) "${kotlin.math.round(value).toInt()}" else "${value.toInt()}"
        }
    }

    private fun formatTemperatureYAxisValue(
        value: Double,
        locale: Locale,
        roundIntegerMetrics: Boolean
    ): String {
        val normalized = if (abs(value) < ZERO_SNAP_EPSILON) 0.0 else value
        return if (roundIntegerMetrics) {
            String.format(locale, "%.1f°", normalized)
        } else {
            "${kotlin.math.round(normalized).toInt()}°"
        }
    }

    /**
     * Formats the `Ø `-prefixed entire-workout average Y-axis label for [metricType]
     * (e.g., `Ø 155`, `Ø 8:15`, `Ø 0,83`, `Ø 235`, `Ø 1%`) (`REQ-UI-2797.2` / `ATT-9170`, `ATT-9744`).
     */
    fun formatAverageYAxisLabel(
        value: Double,
        metricType: TelemetryMetricType,
        locale: Locale = Locale.getDefault()
    ): String {
        if (!value.isFinite()) return ""
        val formatted = formatYAxisValue(
            value = value,
            metricType = metricType,
            locale = locale,
            roundIntegerMetrics = true
        )
        return if (formatted.isEmpty()) "" else "$AVERAGE_SYMBOL $formatted"
    }

    /**
     * Formats a pace value in decimal minutes (e.g. 4.5) to athletic "mm:ss" format (e.g. "4:30").
     * (REQ-UI-219 / ATT-1818)
     */
    fun formatPaceMinutes(paceMinutes: Double): String {
        val totalSec = kotlin.math.round(paceMinutes * SECONDS_PER_MINUTE_DOUBLE).toInt().coerceAtLeast(0)
        val min = totalSec / SECONDS_PER_MINUTE_INT
        val sec = totalSec % SECONDS_PER_MINUTE_INT
        return String.format(Locale.US, "%d:%02d", min, sec)
    }

    /**
     * Formats instantaneous or extreme metric value for display.
     */
    fun formatValue(
        value: Double?,
        metricType: TelemetryMetricType,
        unit: MyUnits,
        speedFormatter: SpeedFormatter,
        paceFormatter: PaceFormatter,
        hrZoneThresholds: HeartRateZoneThresholds? = null,
        powerZoneThresholds: PowerZoneThresholds? = null,
        dfaA1ThresholdT1: Float? = null,
        dfaA1ThresholdT2: Float? = null,
        locale: Locale = Locale.getDefault(),
        gctLeftLabel: String = "L",
        gctRightLabel: String = "R"
    ): String = if (value == null || !value.isFinite()) {
        "--"
    } else {
        formatCoreOrExtendedValue(
            value = value,
            metricType = metricType,
            unit = unit,
            speedFormatter = speedFormatter,
            paceFormatter = paceFormatter,
            hrZoneThresholds = hrZoneThresholds,
            powerZoneThresholds = powerZoneThresholds,
            dfaA1ThresholdT1 = dfaA1ThresholdT1,
            dfaA1ThresholdT2 = dfaA1ThresholdT2,
            locale = locale,
            gctLeftLabel = gctLeftLabel,
            gctRightLabel = gctRightLabel
        )
    }

    private fun formatCoreOrExtendedValue(
        value: Double,
        metricType: TelemetryMetricType,
        unit: MyUnits,
        speedFormatter: SpeedFormatter,
        paceFormatter: PaceFormatter,
        hrZoneThresholds: HeartRateZoneThresholds? = null,
        powerZoneThresholds: PowerZoneThresholds? = null,
        dfaA1ThresholdT1: Float? = null,
        dfaA1ThresholdT2: Float? = null,
        locale: Locale = Locale.getDefault(),
        gctLeftLabel: String = "L",
        gctRightLabel: String = "R"
    ): String = when (metricType) {
        TelemetryMetricType.HEART_RATE -> formatHrValue(value, hrZoneThresholds)
        TelemetryMetricType.SPEED -> speedFormatter.formatUserUnitWithUnits(value, unit, locale)
        TelemetryMetricType.PACE -> paceFormatter.formatPaceMinutesWithUnits(value, unit)
        TelemetryMetricType.POWER -> formatPowerValue(value, powerZoneThresholds)
        TelemetryMetricType.CADENCE -> "${value.toInt()} rpm"
        TelemetryMetricType.SLOPE -> String.format(locale, "%.1f%%", value)
        TelemetryMetricType.ALTITUDE -> formatAltitudeDisplayValue(value, unit)
        TelemetryMetricType.W_PRIME_BAL -> String.format(Locale.US, "%.1f kJ", value)
        TelemetryMetricType.HRV_DFA_A1 -> formatDfaA1Value(value, dfaA1ThresholdT1, dfaA1ThresholdT2)
        TelemetryMetricType.HRV_RMSSD -> String.format(Locale.US, "%.1f ms", value)
        else -> formatExtendedDisplayValue(value, metricType, unit, locale, gctLeftLabel, gctRightLabel)
    }

    private fun formatHrValue(value: Double, thresholds: HeartRateZoneThresholds?): String {
        val base = "${value.toInt()} bpm"
        return thresholds?.let { "$base • Z${TelemetryZoneMath.determineHeartRateZone(value, it)}" } ?: base
    }

    private fun formatPowerValue(value: Double, thresholds: PowerZoneThresholds?): String {
        val base = "${value.toInt()} W"
        return thresholds?.let { "$base • Z${TelemetryZoneMath.determinePowerZone(value, it)}" } ?: base
    }

    private fun formatAltitudeDisplayValue(value: Double, unit: MyUnits): String {
        val displayVal = if (unit == MyUnits.IMPERIAL) value / BANALService.METER_PER_FOOT else value
        val unitLabel = if (unit == MyUnits.IMPERIAL) "ft" else "m"
        return "${kotlin.math.round(displayVal).toInt()} $unitLabel"
    }

    private fun formatExtendedDisplayValue(
        value: Double,
        metricType: TelemetryMetricType,
        unit: MyUnits,
        locale: Locale,
        gctLeftLabel: String,
        gctRightLabel: String
    ): String = when (metricType) {
        TelemetryMetricType.VERTICAL_OSCILLATION -> {
            val cm = if (unit == MyUnits.IMPERIAL) value * RunningDynamicsMath.CM_PER_INCH else value
            VerticalOscillationFormatter().formatWithUnits(cm, unit, locale)
        }
        TelemetryMetricType.GROUND_CONTACT_TIME -> "${kotlin.math.round(value).toInt()} ms"
        TelemetryMetricType.STEP_LENGTH -> {
            val meters = if (unit == MyUnits.IMPERIAL) value * BANALService.METER_PER_FOOT else value
            StepLengthFormatter().formatWithUnits(meters, unit, locale)
        }
        TelemetryMetricType.VERTICAL_RATIO -> VerticalRatioFormatter().formatWithUnits(value, locale)
        TelemetryMetricType.GROUND_CONTACT_BALANCE ->
            GroundContactBalanceFormatter().format(value, locale, gctLeftLabel, gctRightLabel)
        TelemetryMetricType.PEDAL_POWER_BALANCE ->
            PedalPowerBalanceMath.formatLeftRightPair(value, gctLeftLabel, gctRightLabel)
        TelemetryMetricType.TEMPERATURE -> formatTemperatureDisplayValue(value, unit, locale)
        else -> "--"
    }

    private fun formatDfaA1Value(value: Double, t1: Float?, t2: Float?): String {
        val base = String.format(Locale.US, "%.2f", value)
        return if (t1 != null && t2 != null) {
            "$base • Z${TelemetryZoneMath.determineHrvDfaA1Zone(value, t1, t2)}"
        } else {
            base
        }
    }

    private fun formatTemperatureDisplayValue(value: Double, unit: MyUnits, locale: Locale): String {
        val normalized = if (abs(value) < ZERO_SNAP_EPSILON) 0.0 else value
        val suffix = if (unit == MyUnits.IMPERIAL) "°F" else "°C"
        return String.format(locale, "%.1f %s", normalized, suffix)
    }

    /**
     * Formats an intermediate milestone distance label without repeating units.
     * (REQ-UI-220 / ATT-1819)
     */
    fun formatMilestoneLabel(dist: Double, visibleSpan: Double, unit: MyUnits): String =
        if (unit == MyUnits.METRIC) {
            if (visibleSpan < METRIC_SHORT_SPAN_THRESHOLD_M) {
                "${dist.toInt()}m"
            } else if (dist % METERS_PER_KM != 0.0) {
                String.format(Locale.US, "%.1f", dist / METERS_PER_KM)
            } else {
                "${(dist / METERS_PER_KM).toInt()}"
            }
        } else {
            val miles = dist / BANALService.METER_PER_MILE
            if (miles % 1.0 != 0.0) {
                String.format(Locale.US, "%.1f", miles)
            } else {
                "${miles.toInt()}"
            }
        }

    /**
     * Determines whether an intermediate milestone label satisfies boundary clearance
     * and minimum spacing clearance from the previously rendered label.
     * (REQ-UI-220 / ATT-1819)
     */
    fun shouldRenderMilestoneLabel(
        labelLeft: Float,
        labelRight: Float,
        lastDrawnRightX: Float,
        startBoundaryThreshold: Float,
        endBoundaryThreshold: Float,
        minSpacing: Float = DEFAULT_MILESTONE_MIN_SPACING_PX
    ): Boolean {
        val startClearance = labelLeft >= startBoundaryThreshold
        val endClearance = labelRight <= endBoundaryThreshold
        val spacingClearance = labelLeft >= lastDrawnRightX + minSpacing
        return startClearance && endClearance && spacingClearance
    }
}
