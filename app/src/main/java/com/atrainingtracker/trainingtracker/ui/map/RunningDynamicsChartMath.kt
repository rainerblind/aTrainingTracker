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

import androidx.compose.ui.graphics.Color
import com.atrainingtracker.banalservice.sensor.RunningDynamicsMath
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Pure-Kotlin physiological form reference bands, threshold ticks, and outlier-resilient Y-axis
 * domain calculations for Aftermath Running Dynamics charts (`VERTICAL_OSCILLATION` and
 * `GROUND_CONTACT_TIME`) (`REQ-REV-025.3`, `ATT-9969`).
 *
 * Canonical 5-tier physiological form thresholds (Garmin Running Dynamics biomechanics scale):
 * - Vertical Oscillation (internal `cm`, converted by `/ 2.54` in Imperial `in`):
 *   `< 6.5` (Band 1 Superior) | `6.5–8.0` (Band 2 Good) | `8.0–9.5` (Band 3 Average) |
 *   `9.5–11.0` (Band 4 Fair) | `> 11.0 cm` (Band 5 High)
 * - Ground Contact Time (`ms`):
 *   `< 210` (Band 1 Superior) | `210–240` (Band 2 Good) | `240–270` (Band 3 Average) |
 *   `270–300` (Band 4 Fair) | `> 300 ms` (Band 5 High)
 */
object RunningDynamicsChartMath {

    const val VO_THRESHOLD_1_CM = 6.5
    const val VO_THRESHOLD_2_CM = 8.0
    const val VO_THRESHOLD_3_CM = 9.5
    const val VO_THRESHOLD_4_CM = 11.0

    const val GCT_THRESHOLD_1_MS = 210.0
    const val GCT_THRESHOLD_2_MS = 240.0
    const val GCT_THRESHOLD_3_MS = 270.0
    const val GCT_THRESHOLD_4_MS = 300.0

    private const val DEFAULT_VO_MIN_CM = 5.0
    private const val DEFAULT_VO_MAX_CM = 12.0
    private const val MIN_VO_SPAN_CM = 2.0
    // TelemetryZoneMath.mapTelemetryValueToY clamps valRange >= 1.0, so Imperial VO bounds must span >= 1.0 in.
    private const val MIN_VO_SPAN_IN = 1.0
    private const val MIN_VO_PAD_CM = 0.5
    private const val VO_STEP_CM = 0.5
    private const val VO_STEP_IN = 0.2

    private const val DEFAULT_GCT_MIN_MS = 180.0
    private const val DEFAULT_GCT_MAX_MS = 320.0
    private const val MIN_GCT_SPAN_MS = 30.0
    private const val MIN_GCT_PAD_MS = 10.0
    private const val GCT_STEP_MS = 10.0
    private const val GCT_FLOOR_MS = 100.0

    private const val OUTLIER_MIN_SAMPLE_COUNT = 10
    private const val P02_FRACTION = 0.02
    private const val P25_FRACTION = 0.25
    private const val P75_FRACTION = 0.75
    private const val P98_FRACTION = 0.98
    private const val IQR_FENCE_MULTIPLIER = 1.5
    private const val RELATIVE_PADDING_FRACTION = 0.12
    private const val BAND_1 = 1
    private const val BAND_2 = 2
    private const val BAND_3 = 3
    private const val BAND_4 = 4
    private const val BAND_5 = 5
    private const val THRESHOLD_IDX_4 = 3
    private const val HALF_DIVISOR = 2.0

    /**
     * Converts an internal `cm` Vertical Oscillation value into the active display unit
     * (`cm` in [MyUnits.METRIC], `in` in [MyUnits.IMPERIAL]).
     */
    fun verticalOscillationToDisplayUnit(cm: Double, unit: MyUnits): Double =
        if (unit == MyUnits.IMPERIAL) cm / RunningDynamicsMath.CM_PER_INCH else cm

    /**
     * Returns the 4 physiological form reference thresholds for Vertical Oscillation in the active
     * display [unit] (`[6.5, 8.0, 9.5, 11.0]` cm or equivalent inches).
     */
    fun verticalOscillationThresholds(unit: MyUnits): List<Double> = listOf(
        VO_THRESHOLD_1_CM,
        VO_THRESHOLD_2_CM,
        VO_THRESHOLD_3_CM,
        VO_THRESHOLD_4_CM
    ).map { verticalOscillationToDisplayUnit(it, unit) }

    /**
     * Returns the 4 physiological form reference thresholds for Ground Contact Time in `ms`
     * (`[210, 240, 270, 300]`).
     */
    fun groundContactTimeThresholds(): List<Double> = listOf(
        GCT_THRESHOLD_1_MS,
        GCT_THRESHOLD_2_MS,
        GCT_THRESHOLD_3_MS,
        GCT_THRESHOLD_4_MS
    )

    /**
     * Computes outlier-resilient `(dataMin, dataMax)` Y-axis bounds for Vertical Oscillation
     * values already expressed in [unit] (`cm` or `in`), guarding against transient jump/walk spikes
     * while snapping to crisp `0.5 cm` / `0.2 in` axis steps (`Design Guidelines §2.6`).
     */
    fun calculateVerticalOscillationYAxisBounds(
        values: List<Double>,
        unit: MyUnits
    ): Pair<Double, Double> {
        val finite = values.filter { it.isFinite() && it > 0.0 }
        if (finite.isEmpty()) {
            return verticalOscillationToDisplayUnit(DEFAULT_VO_MIN_CM, unit) to
                verticalOscillationToDisplayUnit(DEFAULT_VO_MAX_CM, unit)
        }
        val (robustMin, robustMax) = computeRobustExtrema(finite)
        val minPad = verticalOscillationToDisplayUnit(MIN_VO_PAD_CM, unit)
        val minSpan = if (unit == MyUnits.IMPERIAL) MIN_VO_SPAN_IN else MIN_VO_SPAN_CM
        val step = if (unit == MyUnits.IMPERIAL) VO_STEP_IN else VO_STEP_CM
        return snapPaddedBounds(
            lo = robustMin,
            hi = robustMax,
            minPad = minPad,
            minSpan = minSpan,
            step = step,
            hardFloor = 0.0
        )
    }

    /**
     * Computes outlier-resilient `(dataMin, dataMax)` Y-axis bounds for Ground Contact Time (`ms`),
     * preventing brief walking-transition spikes (`500+ ms`) from compressing steady-state running
     * curves (`Design Guidelines §2.6`).
     */
    fun calculateGroundContactTimeYAxisBounds(values: List<Double>): Pair<Double, Double> {
        val finite = values.filter { it.isFinite() && it > 0.0 }
        if (finite.isEmpty()) {
            return DEFAULT_GCT_MIN_MS to DEFAULT_GCT_MAX_MS
        }
        val (robustMin, robustMax) = computeRobustExtrema(finite)
        val hardFloor = if (robustMin < GCT_FLOOR_MS) 0.0 else GCT_FLOOR_MS
        return snapPaddedBounds(
            lo = robustMin,
            hi = robustMax,
            minPad = MIN_GCT_PAD_MS,
            minSpan = MIN_GCT_SPAN_MS,
            step = GCT_STEP_MS,
            hardFloor = hardFloor
        )
    }

    /**
     * Maps a Vertical Oscillation display value (in [unit]) to its 1-based physiological form band (`1..5`).
     */
    fun determineVerticalOscillationBand(displayValue: Double, unit: MyUnits): Int =
        determineBandIndex(displayValue, verticalOscillationThresholds(unit))

    /**
     * Maps a Ground Contact Time value (`ms`) to its 1-based physiological form band (`1..5`).
     */
    fun determineGroundContactTimeBand(gctMs: Double): Int =
        determineBandIndex(gctMs, groundContactTimeThresholds())

    /**
     * Resolves the theme-aware physiological form color for a Vertical Oscillation display value.
     */
    fun resolveVerticalOscillationFormColor(
        displayValue: Double,
        unit: MyUnits,
        isDarkTheme: Boolean
    ): Color = TTColor.runningFormBandColor(
        bandIndex = determineVerticalOscillationBand(displayValue, unit),
        isDarkTheme = isDarkTheme
    )

    /**
     * Resolves the theme-aware physiological form color for a Ground Contact Time value (`ms`).
     */
    fun resolveGroundContactTimeFormColor(
        gctMs: Double,
        isDarkTheme: Boolean
    ): Color = TTColor.runningFormBandColor(
        bandIndex = determineGroundContactTimeBand(gctMs),
        isDarkTheme = isDarkTheme
    )

    /**
     * Builds clamped 5-tier physiological form reference bands for Vertical Oscillation across
     * `[dataMin, dataMax]` (in [unit]).
     */
    fun calculateVerticalOscillationFormBands(
        unit: MyUnits,
        dataMin: Double,
        dataMax: Double,
        isDarkTheme: Boolean
    ): List<TelemetryZoneBand> = buildFiveTierBands(
        thresholds = verticalOscillationThresholds(unit),
        dataMin = dataMin,
        dataMax = dataMax,
        isDarkTheme = isDarkTheme
    )

    /**
     * Builds clamped 5-tier physiological form reference bands for Ground Contact Time across
     * `[dataMin, dataMax]` (`ms`).
     */
    fun calculateGroundContactTimeFormBands(
        dataMin: Double,
        dataMax: Double,
        isDarkTheme: Boolean
    ): List<TelemetryZoneBand> = buildFiveTierBands(
        thresholds = groundContactTimeThresholds(),
        dataMin = dataMin,
        dataMax = dataMax,
        isDarkTheme = isDarkTheme
    )

    /**
     * Returns Vertical Oscillation form band thresholds strictly inside `(dataMin, dataMax)`.
     */
    fun calculateVerticalOscillationThresholdDashes(
        unit: MyUnits,
        dataMin: Double,
        dataMax: Double
    ): List<Double> = verticalOscillationThresholds(unit).filter { it > dataMin && it < dataMax }

    /**
     * Returns Ground Contact Time form band thresholds strictly inside `(dataMin, dataMax)`.
     */
    fun calculateGroundContactTimeThresholdDashes(
        dataMin: Double,
        dataMax: Double
    ): List<Double> = groundContactTimeThresholds().filter { it > dataMin && it < dataMax }

    private fun determineBandIndex(value: Double, thresholds: List<Double>): Int = when {
        value < thresholds[0] -> BAND_1
        value < thresholds[1] -> BAND_2
        value < thresholds[2] -> BAND_3
        value < thresholds[THRESHOLD_IDX_4] -> BAND_4
        else -> BAND_5
    }

    private fun buildFiveTierBands(
        thresholds: List<Double>,
        dataMin: Double,
        dataMax: Double,
        isDarkTheme: Boolean
    ): List<TelemetryZoneBand> {
        if (!dataMin.isFinite() || !dataMax.isFinite() || dataMax <= dataMin) return emptyList()
        val rawBands = listOf(
            Triple(BAND_1, dataMin, thresholds[0]),
            Triple(BAND_2, thresholds[0], thresholds[1]),
            Triple(BAND_3, thresholds[1], thresholds[2]),
            Triple(BAND_4, thresholds[2], thresholds[THRESHOLD_IDX_4]),
            Triple(BAND_5, thresholds[THRESHOLD_IDX_4], dataMax)
        )
        return rawBands.mapNotNull { (bandIndex, rawMin, rawMax) ->
            val clampedMin = maxOf(dataMin, rawMin)
            val clampedMax = minOf(dataMax, rawMax)
            if (clampedMin < clampedMax) {
                TelemetryZoneBand(
                    zoneIndex = bandIndex,
                    minVal = clampedMin,
                    maxVal = clampedMax,
                    color = TTColor.runningFormBandFillColor(bandIndex, isDarkTheme),
                    label = ""
                )
            } else {
                null
            }
        }
    }

    private fun computeRobustExtrema(finiteValues: List<Double>): Pair<Double, Double> {
        val sorted = finiteValues.sorted()
        val rawMin = sorted.first()
        val rawMax = sorted.last()
        if (sorted.size < OUTLIER_MIN_SAMPLE_COUNT) return rawMin to rawMax

        val q1 = sorted[quantileIndex(sorted.size, P25_FRACTION)]
        val q3 = sorted[quantileIndex(sorted.size, P75_FRACTION)]
        val iqr = (q3 - q1).coerceAtLeast(0.0)
        val lowerFence = q1 - IQR_FENCE_MULTIPLIER * iqr
        val upperFence = q3 + IQR_FENCE_MULTIPLIER * iqr

        val p02 = sorted[quantileIndex(sorted.size, P02_FRACTION)]
        val p98 = sorted[quantileIndex(sorted.size, P98_FRACTION)]
        val effMin = if (rawMin < lowerFence) maxOf(rawMin, p02) else rawMin
        val effMax = if (rawMax > upperFence) minOf(rawMax, p98) else rawMax
        return if (effMax >= effMin) effMin to effMax else rawMin to rawMax
    }

    private fun quantileIndex(size: Int, fraction: Double): Int =
        floor(fraction * (size - 1)).toInt().coerceIn(0, size - 1)

    private fun snapPaddedBounds(
        lo: Double,
        hi: Double,
        minPad: Double,
        minSpan: Double,
        step: Double,
        hardFloor: Double
    ): Pair<Double, Double> {
        val rawSpan = (hi - lo).coerceAtLeast(0.0)
        val pad = maxOf(minPad, rawSpan * RELATIVE_PADDING_FRACTION)
        var boundMin = (lo - pad).coerceAtLeast(hardFloor)
        var boundMax = hi + pad
        if (boundMax - boundMin < minSpan) {
            val mid = (boundMin + boundMax) / HALF_DIVISOR
            boundMin = (mid - minSpan / HALF_DIVISOR).coerceAtLeast(hardFloor)
            boundMax = boundMin + minSpan
        }
        val snappedMin = (floor(boundMin / step) * step).coerceAtLeast(hardFloor)
        var snappedMax = ceil(boundMax / step) * step
        while (snappedMax - snappedMin < minSpan) {
            snappedMax += step
        }
        return if (snappedMax > snappedMin) snappedMin to snappedMax else snappedMin to (snappedMin + step)
    }
}
