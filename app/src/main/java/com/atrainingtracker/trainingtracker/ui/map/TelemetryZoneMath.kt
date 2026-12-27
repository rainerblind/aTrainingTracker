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

import android.content.Context
import androidx.compose.ui.graphics.Color
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round

/**
 * Geometric and analytical representation of a single horizontal training zone band
 * rendered behind continuous telemetry curves. (REQ-UI-230 / ATT-1839)
 */
data class TelemetryZoneBand(
    val zoneIndex: Int, // 1..5
    val minVal: Double,
    val maxVal: Double,
    val color: Color,
    val label: String // "Z1".."Z5"
)

/**
 * Pure calculation engine for partitioning telemetry plot areas into training zones,
 * determining threshold guideline positions, and evaluating label clearance. (REQ-UI-230 / ATT-1839)
 */
object TelemetryZoneMath {

    private const val ZONE_1 = 1
    private const val ZONE_2 = 2
    private const val ZONE_3 = 3
    private const val ZONE_4 = 4
    private const val ZONE_5 = 5
    private const val ZONE_6 = 6
    private const val ZONE_7 = 7
    private const val BOUND_IDX_Z3 = 2
    private const val BOUND_IDX_Z4 = 3
    private const val BOUND_IDX_Z5 = 4
    private const val BOUND_IDX_Z6 = 5
    private const val DEFAULT_MIN_LABEL_HEIGHT_PX = 28f
    private const val GRADIENT_STOP_EPS = 0.001f
    private const val BOUNDARY_EPS = 1e-5
    private const val RANGE_EPS = 1e-6
    private const val ZERO_SNAP_EPS = 1e-9
    private const val MAX_EXACT_LONG_DOUBLE = 9e18
    private const val RMSSD_MIN_P95_SAMPLE_COUNT = 5
    private const val RMSSD_P95_FRACTION = 0.95
    private const val RMSSD_HEADROOM_SCALE = 1.15
    private const val RMSSD_STEP_1 = 1.0
    private const val RMSSD_STEP_2 = 2.0
    private const val RMSSD_STEP_5 = 5.0
    private const val RMSSD_STEP_10 = 10.0
    private const val RMSSD_STEP_20 = 20.0
    private const val RMSSD_TIER_10 = 10.0
    private const val RMSSD_TIER_20 = 20.0
    private const val RMSSD_TIER_50 = 50.0
    private const val RMSSD_TIER_100 = 100.0
    private const val MAX_NICE_TICK_CAP = 64
    private const val DEFAULT_MAX_TICK_COUNT = 4
    private val HR_NICE_STEPS = listOf(10.0, 20.0, 25.0, 50.0, 100.0)
    private val POWER_NICE_STEPS = listOf(25.0, 50.0, 100.0, 200.0, 250.0, 500.0)

    /**
     * Standard training zone colors matching TTColor palette (Z1..Z7).
     */
    val ZONE_COLORS = listOf(
        TTColor.Zone1,
        TTColor.Zone2,
        TTColor.Zone3,
        TTColor.Zone4,
        TTColor.Zone5,
        TTColor.Zone6,
        TTColor.Zone7
    )

    /**
     * Default subtle alpha for horizontal background zone bands.
     */
    const val ZONE_BAND_ALPHA = 0.10f

    /**
     * Minimum Y-axis upper bound (ms) for `HRV_RMSSD` graphs so empty, all-zero, or ultra-low
     * streams remain well-formed (`REQ-HRV-047.1`).
     */
    const val MIN_HRV_RMSSD_Y_CEILING = 5.0

    private fun hasValidRange(dataMin: Double, dataMax: Double): Boolean =
        dataMin.isFinite() && dataMax.isFinite() && dataMax > dataMin

    private fun isStrictlyAscendingPositive(vararg values: Int): Boolean {
        var prev = 0
        for (v in values) {
            if (v <= prev) return false
            prev = v
        }
        return values.isNotEmpty()
    }

    private fun clampZoneBands(
        rawBands: List<Triple<Int, Double, Double>>,
        dataMin: Double,
        dataMax: Double
    ): List<TelemetryZoneBand> = rawBands.mapNotNull { (zoneIndex, rawMin, rawMax) ->
        val clampedMin = maxOf(dataMin, rawMin)
        val clampedMax = minOf(dataMax, rawMax)
        if (clampedMin < clampedMax) {
            TelemetryZoneBand(
                zoneIndex = zoneIndex,
                minVal = clampedMin,
                maxVal = clampedMax,
                color = ZONE_COLORS[zoneIndex - 1],
                label = "Z$zoneIndex"
            )
        } else {
            null
        }
    }

    /**
     * Calculates the 5 horizontal zone bands for a given heart rate data range.
     * Each band's [minVal, maxVal] interval is clamped to [dataMin, dataMax].
     */
    fun calculateHeartRateZoneBands(
        thresholds: HeartRateZoneThresholds,
        dataMin: Double,
        dataMax: Double
    ): List<TelemetryZoneBand> {
        if (!hasValidRange(dataMin, dataMax)) return emptyList()
        val rawBands = listOf(
            Triple(ZONE_1, dataMin, thresholds.z1Max.toDouble()),
            Triple(ZONE_2, thresholds.z1Max.toDouble(), thresholds.z2Max.toDouble()),
            Triple(ZONE_3, thresholds.z2Max.toDouble(), thresholds.z3Max.toDouble()),
            Triple(ZONE_4, thresholds.z3Max.toDouble(), thresholds.z4Max.toDouble()),
            Triple(ZONE_5, thresholds.z4Max.toDouble(), dataMax)
        )
        return clampZoneBands(rawBands, dataMin, dataMax)
    }

    /**
     * Calculates the 7 horizontal zone bands for a given cycling power data range.
     * Each band's [minVal, maxVal] interval is clamped to [dataMin, dataMax].
     */
    fun calculatePowerZoneBands(
        thresholds: PowerZoneThresholds,
        dataMin: Double,
        dataMax: Double
    ): List<TelemetryZoneBand> {
        if (!hasValidRange(dataMin, dataMax)) return emptyList()
        val rawBands = listOf(
            Triple(ZONE_1, dataMin, thresholds.z1Max.toDouble()),
            Triple(ZONE_2, thresholds.z1Max.toDouble(), thresholds.z2Max.toDouble()),
            Triple(ZONE_3, thresholds.z2Max.toDouble(), thresholds.z3Max.toDouble()),
            Triple(ZONE_4, thresholds.z3Max.toDouble(), thresholds.z4Max.toDouble()),
            Triple(ZONE_5, thresholds.z4Max.toDouble(), thresholds.z5Max.toDouble()),
            Triple(ZONE_6, thresholds.z5Max.toDouble(), thresholds.z6Max.toDouble()),
            Triple(ZONE_7, thresholds.z6Max.toDouble(), dataMax)
        )
        return clampZoneBands(rawBands, dataMin, dataMax)
    }

    /**
     * Resolves the visible [TelemetryZoneBand] matching [zoneIndex] strictly by `band.zoneIndex`
     * rather than positional list offset, preventing marginal zone bars and labels from shifting
     * when lower bands (`dataMin > z1Max`) are filtered out (`REQ-STB-052.1`, `ATT-10235`).
     */
    internal fun findZoneBandForEntry(
        zoneBands: List<TelemetryZoneBand>,
        zoneIndex: Int
    ): TelemetryZoneBand? = zoneBands.firstOrNull { it.zoneIndex == zoneIndex }

    /**
     * Returns valid threshold boundary guidelines (Z1..Z4 for HR or custom list) that fall strictly
     * within the visible data range (dataMin < threshold < dataMax).
     */
    fun calculateThresholdDashes(
        z1Max: Int,
        z2Max: Int,
        z3Max: Int,
        z4Max: Int,
        dataMin: Double,
        dataMax: Double
    ): List<Double> = listOf(z1Max, z2Max, z3Max, z4Max)
        .map { it.toDouble() }
        .filter { it > dataMin && it < dataMax }

    /**
     * Returns valid threshold boundary guidelines for cycling power (Z1..Z6 upper limits)
     * that fall strictly within the visible data range (dataMin < threshold < dataMax).
     */
    fun calculatePowerThresholdDashes(
        thresholds: PowerZoneThresholds,
        dataMin: Double,
        dataMax: Double
    ): List<Double> = listOf(
        thresholds.z1Max,
        thresholds.z2Max,
        thresholds.z3Max,
        thresholds.z4Max,
        thresholds.z5Max,
        thresholds.z6Max
    )
        .map { it.toDouble() }
        .filter { it > dataMin && it < dataMax }

    /**
     * Determines whether a zone band has sufficient vertical height clearance to render its label.
     */
    fun shouldRenderZoneLabel(
        bandHeightPx: Float,
        minHeightPx: Float = DEFAULT_MIN_LABEL_HEIGHT_PX
    ): Boolean = bandHeightPx >= minHeightPx

    /**
     * Maps an instantaneous heart rate value to a 1-indexed zone (1..5).
     */
    fun determineHeartRateZone(hr: Double, thresholds: HeartRateZoneThresholds): Int = when {
        hr <= thresholds.z1Max -> ZONE_1
        hr <= thresholds.z2Max -> ZONE_2
        hr <= thresholds.z3Max -> ZONE_3
        hr <= thresholds.z4Max -> ZONE_4
        else -> ZONE_5
    }

    /**
     * Maps an instantaneous cycling power value (Watts) to a 1-indexed zone (1..7).
     * For all values <= z1Max (including 0 and negative values), returns 1 safely.
     */
    fun determinePowerZone(power: Double, thresholds: PowerZoneThresholds): Int = when {
        power <= thresholds.z1Max -> ZONE_1
        power <= thresholds.z2Max -> ZONE_2
        power <= thresholds.z3Max -> ZONE_3
        power <= thresholds.z4Max -> ZONE_4
        power <= thresholds.z5Max -> ZONE_5
        power <= thresholds.z6Max -> ZONE_6
        else -> ZONE_7
    }

    /**
     * Standardized factory method to load heart rate zone thresholds for a sport type
     * (REQ-UI-260 / ATT-2031 / REQ-UI-370), resolving effective historical boundaries
     * at [workoutStartTimeMs] when provided (REQ-SET-082.3).
     *
     * Validates that thresholds are strictly ascending and positive. Returns null if invalid.
     */
    fun loadHeartRateThresholds(
        context: Context,
        bSportType: BSportType,
        workoutStartTimeMs: Long = 0L
    ): HeartRateZoneThresholds? = runCatching {
        val zoneType = if (bSportType == BSportType.BIKE) {
            SettingsDataStore.ZoneType.HR_BIKE
        } else {
            SettingsDataStore.ZoneType.HR_RUN
        }
        val bounds = SettingsDataStoreJavaHelper.getEffectiveZoneBoundaries(context, zoneType, workoutStartTimeMs)
        val z1 = bounds.getOrElse(0) { 0 }
        val z2 = bounds.getOrElse(1) { 0 }
        val z3 = bounds.getOrElse(BOUND_IDX_Z3) { 0 }
        val z4 = bounds.getOrElse(BOUND_IDX_Z4) { 0 }
        if (isStrictlyAscendingPositive(z1, z2, z3, z4)) {
            HeartRateZoneThresholds(z1, z2, z3, z4)
        } else {
            null
        }
    }.getOrNull()

    /**
     * Standardized factory method to load cycling power zone thresholds from user preferences
     * (REQ-UI-260 / ATT-2031 / REQ-UI-370), resolving effective historical boundaries
     * at [workoutStartTimeMs] when provided (REQ-SET-082.3).
     *
     * Validates that thresholds are strictly ascending and positive. Returns null if invalid.
     */
    fun loadPowerThresholds(
        context: Context,
        workoutStartTimeMs: Long = 0L
    ): PowerZoneThresholds? = runCatching {
        val zoneType = SettingsDataStore.ZoneType.PWR_BIKE
        val bounds = SettingsDataStoreJavaHelper.getEffectiveZoneBoundaries(context, zoneType, workoutStartTimeMs)
        val z1 = bounds.getOrElse(0) { 0 }
        val z2 = bounds.getOrElse(1) { 0 }
        val z3 = bounds.getOrElse(BOUND_IDX_Z3) { 0 }
        val z4 = bounds.getOrElse(BOUND_IDX_Z4) { 0 }
        val z5 = bounds.getOrElse(BOUND_IDX_Z5) { 0 }
        val z6 = bounds.getOrElse(BOUND_IDX_Z6) { 0 }
        if (isStrictlyAscendingPositive(z1, z2, z3, z4, z5, z6)) {
            PowerZoneThresholds(z1, z2, z3, z4, z5, z6)
        } else {
            null
        }
    }.getOrNull()

    /**
     * Maps an instantaneous DFA alpha 1 value to an inverted 3-zone index (1..3) matching
     * [com.atrainingtracker.trainingtracker.ui.tracking.HrvZoneIndicator.calculateZoneColor]:
     * - Zone 1 (Aerob, `alpha1 > t1`): [TTColor.Zone2]
     * - Zone 2 (Schwelle, `t2 <= alpha1 <= t1`): [TTColor.Zone3] (preserves `alpha1 == t1 -> Zone3`)
     * - Zone 3 (Anaerob, `alpha1 < t2`): [TTColor.Zone4]
     * (REQ-HRV-044.1 / ATT-8710)
     */
    fun determineHrvDfaA1Zone(
        alpha1: Double,
        t1: Float = TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T1,
        t2: Float = TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T2
    ): Int {
        val effT2 = minOf(t1, t2)
        val effT1 = maxOf(t1, t2)
        return when {
            !alpha1.isFinite() -> ZONE_2
            alpha1 > effT1 -> ZONE_1
            alpha1 >= effT2 -> ZONE_2
            else -> ZONE_3
        }
    }

    /**
     * Resolves the semantic [TTColor] token for a DFA alpha 1 value against thresholds [t1] and [t2].
     * (REQ-HRV-044.1 / ATT-8710)
     */
    fun resolveHrvDfaA1ZoneColor(
        alpha1: Double,
        t1: Float = TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T1,
        t2: Float = TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T2
    ): Color = when (determineHrvDfaA1Zone(alpha1, t1, t2)) {
        ZONE_1 -> TTColor.Zone2
        ZONE_2 -> TTColor.Zone3
        else -> TTColor.Zone4
    }

    /**
     * Calculates up to 3 horizontal inverted DFA alpha 1 zone bands clamped to [dataMin, dataMax]:
     * - Anaerob (`[dataMin, t2]`, [TTColor.Zone4], `"Z3"`)
     * - Schwelle (`[t2, t1]`, [TTColor.Zone3], `"Z2"`)
     * - Aerob (`[t1, dataMax]`, [TTColor.Zone2], `"Z1"`)
     * (REQ-HRV-044.1 / ATT-8710)
     */
    fun calculateHrvDfaA1ZoneBands(
        t1: Float,
        t2: Float,
        dataMin: Double,
        dataMax: Double
    ): List<TelemetryZoneBand> {
        val validThresholds = t1.isFinite() && t2.isFinite()
        if (!hasValidRange(dataMin, dataMax) || !validThresholds) return emptyList()
        val effT2 = minOf(t1, t2).toDouble()
        val effT1 = maxOf(t1, t2).toDouble()
        val rawBands = listOf(
            Triple(ZONE_3, dataMin to effT2, TTColor.Zone4),
            Triple(ZONE_2, effT2 to effT1, TTColor.Zone3),
            Triple(ZONE_1, effT1 to dataMax, TTColor.Zone2)
        )
        return rawBands.mapNotNull { (zoneIndex, bounds, color) ->
            val clampedMin = maxOf(dataMin, bounds.first)
            val clampedMax = minOf(dataMax, bounds.second)
            if (clampedMin < clampedMax) {
                TelemetryZoneBand(
                    zoneIndex = zoneIndex,
                    minVal = clampedMin,
                    maxVal = clampedMax,
                    color = color,
                    label = "Z$zoneIndex"
                )
            } else {
                null
            }
        }
    }

    /**
     * Returns valid DFA alpha 1 threshold boundary guidelines ([t2], [t1]) that fall strictly
     * within the visible data range `(dataMin < threshold < dataMax)`.
     * (REQ-HRV-044.4 / ATT-8710)
     */
    fun calculateHrvDfaA1ThresholdDashes(
        t1: Float,
        t2: Float,
        dataMin: Double,
        dataMax: Double
    ): List<Double> {
        if (!hasValidRange(dataMin, dataMax)) return emptyList()
        return listOf(t2.toDouble(), t1.toDouble())
            .filter { it.isFinite() && it > dataMin + BOUNDARY_EPS && it < dataMax - BOUNDARY_EPS }
            .distinct()
    }

    /**
     * Returns true when smaller numeric values represent higher physiological effort and should be
     * plotted toward the top of the chart (`PACE` and `HRV_DFA_A1`) (`REQ-HRV-046.1`).
     */
    fun isInvertedTelemetryYAxis(metricType: TelemetryMetricType?): Boolean =
        metricType == TelemetryMetricType.PACE || metricType == TelemetryMetricType.HRV_DFA_A1

    /**
     * Maps a metric [value] within `[dataMin, dataMax]` onto canvas Y coordinates in
     * `[topPaddingPx, topPaddingPx + chartHeightPx]`, preserving exact scaling for positive finite
     * spans (including sub-1.0 Metric Step Length spans) with a safe `1.0` fallback when degenerate
     * (`REQ-HRV-046.1`, `REQ-REV-028.3`).
     *
     * When [isInverted] is true (`PACE`, `HRV_DFA_A1`), `dataMin` maps to `topPaddingPx` (top) and
     * `dataMax` maps to `topPaddingPx + chartHeightPx` (bottom).
     */
    fun mapTelemetryValueToY(
        value: Double,
        dataMin: Double,
        dataMax: Double,
        topPaddingPx: Float,
        chartHeightPx: Float,
        isInverted: Boolean
    ): Float {
        if (!topPaddingPx.isFinite() || !chartHeightPx.isFinite()) return 0f
        val safeHeight = chartHeightPx.coerceAtLeast(0f)
        val rawRange = dataMax - dataMin
        val boundsFinite = dataMin.isFinite() && dataMax.isFinite()
        val valRange = if (boundsFinite && rawRange.isFinite() && rawRange > RANGE_EPS) {
            rawRange
        } else {
            1.0
        }
        val ratio = if (!boundsFinite || value.isNaN()) {
            0.0
        } else {
            val rawRatio = (value - dataMin) / valRange
            if (rawRatio.isNaN()) 0.0 else rawRatio.coerceIn(0.0, 1.0)
        }
        return if (isInverted) {
            (topPaddingPx + ratio * safeHeight).toFloat()
        } else {
            (topPaddingPx + (1.0 - ratio) * safeHeight).toFloat()
        }
    }

    private fun interpolateAlpha(topAlpha: Float, bottomAlpha: Float, fraction: Float): Float =
        (topAlpha + (bottomAlpha - topAlpha) * fraction).coerceIn(0f, 1f)

    private fun appendHardTransition(
        stops: MutableList<Pair<Float, Color>>,
        lastStop: Float,
        frac: Float,
        upperColor: Color,
        lowerColor: Color,
        topAlpha: Float,
        bottomAlpha: Float
    ): Float {
        val upperStop = (frac - GRADIENT_STOP_EPS).coerceIn(lastStop, 1f)
        val lowerStop = (frac + GRADIENT_STOP_EPS).coerceIn(upperStop, 1f)
        stops.add(upperStop to upperColor.copy(alpha = interpolateAlpha(topAlpha, bottomAlpha, upperStop)))
        stops.add(lowerStop to lowerColor.copy(alpha = interpolateAlpha(topAlpha, bottomAlpha, lowerStop)))
        return lowerStop
    }

    private fun resolveDfaA1EdgeColor(
        edgeValue: Double,
        effT1: Double,
        effT2: Double,
        isTopEdge: Boolean
    ): Color = when {
        isTopEdge && effT2 > edgeValue + BOUNDARY_EPS -> TTColor.Zone4
        isTopEdge && effT1 > edgeValue + BOUNDARY_EPS -> TTColor.Zone3
        !isTopEdge && effT2 >= edgeValue - BOUNDARY_EPS -> TTColor.Zone4
        !isTopEdge && effT1 >= edgeValue - BOUNDARY_EPS -> TTColor.Zone3
        else -> TTColor.Zone2
    }

    /**
     * Builds monotonically non-decreasing `[0f, 1f]` vertical gradient color stops spanning
     * `[dataMin, dataMax]` on the inverted DFA alpha 1 Y-axis where `0f` maps to `dataMin`
     * (top, Anaerob / harder effort) and `1f` maps to `dataMax` (bottom, Aerob / easier effort).
     * (`REQ-HRV-044.1`, `REQ-HRV-046.2` / `ATT-8953`)
     */
    fun buildHrvDfaA1VerticalGradientStops(
        t1: Float,
        t2: Float,
        dataMin: Double,
        dataMax: Double,
        topAlpha: Float = 1f,
        bottomAlpha: Float = 1f
    ): List<Pair<Float, Color>> {
        val validThresholds = t1.isFinite() && t2.isFinite()
        if (!hasValidRange(dataMin, dataMax) || !validThresholds) return emptyList()
        val effT2 = minOf(t1, t2).toDouble()
        val effT1 = maxOf(t1, t2).toDouble()
        val range = dataMax - dataMin
        val topBaseColor = resolveDfaA1EdgeColor(dataMin, effT1, effT2, isTopEdge = true)
        val bottomBaseColor = resolveDfaA1EdgeColor(dataMax, effT1, effT2, isTopEdge = false)

        val stops = mutableListOf<Pair<Float, Color>>()
        stops.add(0f to topBaseColor.copy(alpha = interpolateAlpha(topAlpha, bottomAlpha, 0f)))
        var lastStop = 0f

        if (effT2 > dataMin + BOUNDARY_EPS && effT2 < dataMax - BOUNDARY_EPS) {
            val frac = ((effT2 - dataMin) / range).toFloat().coerceIn(0f, 1f)
            val belowColor = if (effT2 < effT1 - BOUNDARY_EPS) TTColor.Zone3 else TTColor.Zone2
            lastStop = appendHardTransition(stops, lastStop, frac, TTColor.Zone4, belowColor, topAlpha, bottomAlpha)
        }
        val hasDistinctT1 = effT1 > dataMin + BOUNDARY_EPS &&
            effT1 < dataMax - BOUNDARY_EPS &&
            effT1 > effT2 + BOUNDARY_EPS
        if (hasDistinctT1) {
            val frac = ((effT1 - dataMin) / range).toFloat().coerceIn(0f, 1f)
            appendHardTransition(stops, lastStop, frac, TTColor.Zone3, TTColor.Zone2, topAlpha, bottomAlpha)
        }

        stops.add(1f to bottomBaseColor.copy(alpha = interpolateAlpha(topAlpha, bottomAlpha, 1f)))
        return stops
    }

    /**
     * Computes dynamic, outlier-resilient `(dataMin, dataMax)` Y-axis bounds for `HRV_RMSSD`
     * telemetry graphs (`REQ-HRV-047.1` / `ATT-9171`).
     */
    fun calculateHrvRmssdYAxisBounds(values: List<Double>): Pair<Double, Double> {
        val finiteValues = values.filter { it.isFinite() && it >= 0.0 }
        if (finiteValues.isEmpty()) return 0.0 to MIN_HRV_RMSSD_Y_CEILING

        val sorted = finiteValues.sorted()
        val max = sorted.last()
        val base = if (sorted.size >= RMSSD_MIN_P95_SAMPLE_COUNT) {
            val p95Index = floor(RMSSD_P95_FRACTION * (sorted.size - 1)).toInt().coerceIn(0, sorted.lastIndex)
            val p95 = sorted[p95Index]
            if (p95 > 0.0 && max > p95 * 2.0) p95 else max
        } else {
            max
        }

        val scaled = base * RMSSD_HEADROOM_SCALE
        val rawUpper = (if (scaled.isFinite()) scaled else base).coerceAtLeast(MIN_HRV_RMSSD_Y_CEILING)
        val step = when {
            rawUpper <= RMSSD_TIER_10 -> RMSSD_STEP_1
            rawUpper <= RMSSD_TIER_20 -> RMSSD_STEP_2
            rawUpper <= RMSSD_TIER_50 -> RMSSD_STEP_5
            rawUpper <= RMSSD_TIER_100 -> RMSSD_STEP_10
            else -> RMSSD_STEP_20
        }
        val rounded = ceil(rawUpper / step) * step
        val niceCeiling = if (rounded.isFinite()) rounded else rawUpper
        return 0.0 to niceCeiling
    }

    /**
     * Validates that heart rate zone thresholds are strictly ascending and positive (`REQ-UI-2798.1`).
     */
    fun isValidHeartRateThresholds(thresholds: HeartRateZoneThresholds): Boolean =
        isStrictlyAscendingPositive(thresholds.z1Max, thresholds.z2Max, thresholds.z3Max, thresholds.z4Max)

    /**
     * Validates that cycling power zone thresholds are strictly ascending and positive (`REQ-UI-2798.1`).
     */
    fun isValidPowerThresholds(thresholds: PowerZoneThresholds): Boolean =
        isStrictlyAscendingPositive(
            thresholds.z1Max,
            thresholds.z2Max,
            thresholds.z3Max,
            thresholds.z4Max,
            thresholds.z5Max,
            thresholds.z6Max
        )

    /**
     * Builds monotonically non-decreasing `[0f, 1f]` hard-stepped vertical gradient color stops
     * spanning `[dataMin, dataMax]` for non-inverted zoned metrics (`HEART_RATE`, `POWER`,
     * `VERTICAL_OSCILLATION`, `GROUND_CONTACT_TIME`) where `0f` maps to `dataMax` (top) and `1f`
     * maps to `dataMin` (bottom) (`REQ-UI-2798.1` / `ATT-9164`, `REQ-REV-025.3` / `ATT-10013`).
     *
     * Uses canonical zone colors resolved by [bandColorResolver] (defaulting to
     * [TTColor.resolveCanonicalZoneColor], returning `TTColor.Zone1..Zone6` verbatim across themes
     * and applying `Zone7StrokeDark` strictly for `Zone7` on Dark/AMOLED surfaces; `ATT-10831`).
     */
    fun buildZoneBandsVerticalGradientStops(
        zoneBands: List<TelemetryZoneBand>,
        dataMin: Double,
        dataMax: Double,
        isDarkSurface: Boolean,
        topAlpha: Float = 1f,
        bottomAlpha: Float = 1f,
        bandColorResolver: (Int, Boolean) -> Color = TTColor::resolveCanonicalZoneColor
    ): List<Pair<Float, Color>> {
        val orderedTopToBottom = if (zoneBands.isEmpty() || !hasValidRange(dataMin, dataMax)) {
            emptyList()
        } else {
            zoneBands
                .mapNotNull { band ->
                    val clampedMin = maxOf(dataMin, band.minVal)
                    val clampedMax = minOf(dataMax, band.maxVal)
                    if (clampedMin < clampedMax) band.copy(minVal = clampedMin, maxVal = clampedMax) else null
                }
                .sortedByDescending { it.maxVal }
        }
        return if (orderedTopToBottom.isEmpty()) {
            emptyList()
        } else {
            val range = dataMax - dataMin
            val stops = mutableListOf<Pair<Float, Color>>()
            var prevColor = bandColorResolver(orderedTopToBottom.first().zoneIndex, isDarkSurface)
            stops.add(0f to prevColor.copy(alpha = interpolateAlpha(topAlpha, bottomAlpha, 0f)))
            var lastStop = 0f

            for (i in 1 until orderedTopToBottom.size) {
                val band = orderedTopToBottom[i]
                val currColor = bandColorResolver(band.zoneIndex, isDarkSurface)
                val frac = ((dataMax - band.maxVal) / range).toFloat().coerceIn(0f, 1f)
                lastStop = appendHardTransition(stops, lastStop, frac, prevColor, currColor, topAlpha, bottomAlpha)
                prevColor = currColor
            }

            stops.add(1f to prevColor.copy(alpha = interpolateAlpha(topAlpha, bottomAlpha, 1f)))
            stops
        }
    }

    /**
     * Unified dispatcher producing vertical gradient color stops for zone-colored metrics
     * (`HRV_DFA_A1`, zoned `HEART_RATE`, zoned `POWER`, and 5-tier Running Dynamics form-banded
     * `VERTICAL_OSCILLATION` / `GROUND_CONTACT_TIME` unless [hasCustomColorOverride] is set),
     * or an empty list when unzoned (`REQ-UI-2798.1`, `REQ-REV-025.3`, `ATT-10013`).
     */
    fun buildMetricZoneGradientStops(
        metricType: TelemetryMetricType,
        zoneBands: List<TelemetryZoneBand>,
        hrThresholds: HeartRateZoneThresholds? = null,
        powerThresholds: PowerZoneThresholds? = null,
        dfaA1ThresholdT1: Float = TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T1,
        dfaA1ThresholdT2: Float = TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T2,
        dataMin: Double,
        dataMax: Double,
        isDarkSurface: Boolean,
        topAlpha: Float = 1f,
        bottomAlpha: Float = 1f,
        hasCustomColorOverride: Boolean = false
    ): List<Pair<Float, Color>> = when (metricType) {
        TelemetryMetricType.HRV_DFA_A1 -> buildHrvDfaA1VerticalGradientStops(
            t1 = dfaA1ThresholdT1,
            t2 = dfaA1ThresholdT2,
            dataMin = dataMin,
            dataMax = dataMax,
            topAlpha = topAlpha,
            bottomAlpha = bottomAlpha
        )
        TelemetryMetricType.HEART_RATE -> {
            val valid = hrThresholds != null && isValidHeartRateThresholds(hrThresholds) && zoneBands.isNotEmpty()
            if (valid) {
                buildZoneBandsVerticalGradientStops(zoneBands, dataMin, dataMax, isDarkSurface, topAlpha, bottomAlpha)
            } else {
                emptyList()
            }
        }
        TelemetryMetricType.POWER -> {
            val valid = powerThresholds != null && isValidPowerThresholds(powerThresholds) && zoneBands.isNotEmpty()
            if (valid) {
                buildZoneBandsVerticalGradientStops(zoneBands, dataMin, dataMax, isDarkSurface, topAlpha, bottomAlpha)
            } else {
                emptyList()
            }
        }
        TelemetryMetricType.VERTICAL_OSCILLATION,
        TelemetryMetricType.GROUND_CONTACT_TIME,
        TelemetryMetricType.VERTICAL_RATIO -> if (!hasCustomColorOverride && zoneBands.isNotEmpty()) {
            buildZoneBandsVerticalGradientStops(
                zoneBands = zoneBands,
                dataMin = dataMin,
                dataMax = dataMax,
                isDarkSurface = isDarkSurface,
                topAlpha = topAlpha,
                bottomAlpha = bottomAlpha,
                bandColorResolver = TTColor::runningFormBandColor
            )
        } else {
            emptyList()
        }
        else -> emptyList()
    }

    /**
     * Resolves a single-point or scrub-marker zone stroke color for [metricType] when zone coloring
     * is active, or `null` to fall back to the metric's standard accent color
     * (`REQ-UI-2798.1`, `REQ-REV-025.3`, `ATT-10013`).
     */
    fun resolveMetricZoneStrokeColor(
        metricType: TelemetryMetricType,
        value: Double,
        hrThresholds: HeartRateZoneThresholds?,
        powerThresholds: PowerZoneThresholds?,
        dfaA1ThresholdT1: Float,
        dfaA1ThresholdT2: Float,
        isDarkSurface: Boolean,
        unit: MyUnits = MyUnits.METRIC,
        hasCustomColorOverride: Boolean = false
    ): Color? = when (metricType) {
        TelemetryMetricType.HRV_DFA_A1 -> resolveHrvDfaA1ZoneColor(
            alpha1 = value,
            t1 = dfaA1ThresholdT1,
            t2 = dfaA1ThresholdT2
        )
        TelemetryMetricType.HEART_RATE -> hrThresholds?.takeIf(::isValidHeartRateThresholds)?.let {
            TTColor.resolveCanonicalZoneColor(determineHeartRateZone(value, it), isDarkSurface)
        }
        TelemetryMetricType.POWER -> powerThresholds?.takeIf(::isValidPowerThresholds)?.let {
            TTColor.resolveCanonicalZoneColor(determinePowerZone(value, it), isDarkSurface)
        }
        TelemetryMetricType.VERTICAL_OSCILLATION -> if (!hasCustomColorOverride) {
            RunningDynamicsChartMath.resolveVerticalOscillationFormColor(
                displayValue = value,
                unit = unit,
                isDarkTheme = isDarkSurface
            )
        } else {
            null
        }
        TelemetryMetricType.GROUND_CONTACT_TIME -> if (!hasCustomColorOverride) {
            RunningDynamicsChartMath.resolveGroundContactTimeFormColor(
                gctMs = value,
                isDarkTheme = isDarkSurface
            )
        } else {
            null
        }
        TelemetryMetricType.VERTICAL_RATIO -> if (!hasCustomColorOverride) {
            RunningDynamicsChartMath.resolveVerticalRatioFormColor(
                ratioPct = value,
                isDarkTheme = isDarkSurface
            )
        } else {
            null
        }
        else -> null
    }

    /**
     * Computes clean intermediate round-number Y-axis tick values strictly inside `(dataMin, dataMax)`
     * for unzoned `HEART_RATE` (10/20/25/50/100 bpm) and `POWER` (25/50/100/200/250/500 W) graphs,
     * dynamically choosing the finest step that stays within [maxTickCount] (`REQ-UI-2798.3` / `ATT-9164`).
     */
    fun calculateNiceIntermediateTicks(
        metricType: TelemetryMetricType,
        dataMin: Double,
        dataMax: Double,
        maxTickCount: Int = DEFAULT_MAX_TICK_COUNT
    ): List<Double> {
        val candidateSteps = when (metricType) {
            TelemetryMetricType.HEART_RATE -> HR_NICE_STEPS
            TelemetryMetricType.POWER -> POWER_NICE_STEPS
            else -> emptyList()
        }
        val span = dataMax - dataMin
        val validRange = hasValidRange(dataMin, dataMax) && span.isFinite()
        val valid = candidateSteps.isNotEmpty() && maxTickCount > 0 && validRange
        return if (!valid) {
            emptyList()
        } else {
            val hardCap = maxTickCount.coerceAtMost(MAX_NICE_TICK_CAP)
            candidateSteps.firstNotNullOfOrNull { step ->
                buildNiceTicksForStep(dataMin, dataMax, span, step, hardCap)?.takeIf { it.size <= maxTickCount }
            } ?: findScaledNiceTicks(dataMin, dataMax, span, candidateSteps.last(), maxTickCount, hardCap)
        }
    }

    private fun buildNiceTicksForStep(
        dataMin: Double,
        dataMax: Double,
        span: Double,
        step: Double,
        hardCap: Int
    ): List<Double>? {
        val estimatedCount = span / step
        val validStep = step.isFinite() && step > 0.0 && estimatedCount.isFinite()
        return if (!validStep || estimatedCount > hardCap + 2.0) {
            null
        } else {
            val result = mutableListOf<Double>()
            var v = ceil((dataMin + RANGE_EPS) / step) * step
            while (v < dataMax - RANGE_EPS && result.size <= hardCap) {
                result.add(v)
                val nextV = v + step
                if (!nextV.isFinite() || nextV <= v) break
                v = nextV
            }
            result
        }
    }

    private fun findScaledNiceTicks(
        dataMin: Double,
        dataMax: Double,
        span: Double,
        initialStep: Double,
        maxTickCount: Int,
        hardCap: Int
    ): List<Double> {
        var scaledStep = initialStep
        var iterations = 0
        var resolved: List<Double>? = null
        while (resolved == null && iterations < MAX_NICE_TICK_CAP) {
            val ticks = buildNiceTicksForStep(dataMin, dataMax, span, scaledStep, hardCap)
            if (ticks != null && ticks.size <= maxTickCount) {
                resolved = ticks
            } else {
                val nextStep = scaledStep * 2.0
                if (!nextStep.isFinite() || nextStep <= scaledStep) break
                scaledStep = nextStep
                iterations++
            }
        }
        return resolved.orEmpty()
    }

    /**
     * Formats an `HRV_RMSSD` Y-axis boundary label cleanly without silent integer truncation or
     * `-0.0` / non-finite artifacts (`REQ-HRV-047.2` / `ATT-9171`).
     */
    fun formatHrvRmssdAxisLabel(value: Double, locale: Locale = Locale.getDefault()): String {
        if (!value.isFinite()) return "0"
        val clean = if (abs(value) < ZERO_SNAP_EPS) 0.0 else value
        val nearestInt = round(clean)
        return when {
            abs(clean - nearestInt) < RANGE_EPS && abs(nearestInt) < MAX_EXACT_LONG_DOUBLE -> "${nearestInt.toLong()}"
            abs(clean - nearestInt) < RANGE_EPS -> String.format(locale, "%.0f", clean)
            else -> String.format(locale, "%.1f", clean)
        }
    }
}
