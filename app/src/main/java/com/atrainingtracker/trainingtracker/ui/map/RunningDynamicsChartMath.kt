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
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.sensor.RunningDynamicsMath
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import kotlin.math.abs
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

    const val VR_THRESHOLD_1_PCT = 6.1
    const val VR_THRESHOLD_2_PCT = 7.5
    const val VR_THRESHOLD_3_PCT = 8.7
    const val VR_THRESHOLD_4_PCT = 10.1

    const val GCT_BALANCE_CENTER_PCT = 50.0
    const val GCT_BALANCE_GREEN_HALF_BAND_PCT = 0.5
    const val GCT_BALANCE_AMBER_HALF_BAND_PCT = 1.5
    const val GCT_BALANCE_MAX_PCT = 100.0

    const val FREEZING_POINT_C = 0.0
    const val FREEZING_POINT_F = 32.0
    private const val FAHRENHEIT_SCALE = 9.0 / 5.0

    private const val DEFAULT_VO_MIN_CM = 5.0
    private const val DEFAULT_VO_MAX_CM = 12.0
    private const val MIN_VO_SPAN_CM = 2.0
    // TelemetryZoneMath.mapTelemetryValueToY clamps degenerate spans, and Imperial VO stays >= 1.0 in.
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

    private const val DEFAULT_VR_MIN_PCT = 4.5
    private const val DEFAULT_VR_MAX_PCT = 11.5
    private const val MIN_VR_SPAN_PCT = 2.0
    private const val MIN_VR_PAD_PCT = 0.5
    private const val VR_STEP_PCT = 0.5

    private const val DEFAULT_SL_MIN_M = 0.6
    private const val DEFAULT_SL_MAX_M = 1.6
    private const val MIN_SL_SPAN_M = 0.4
    private const val MIN_SL_PAD_M = 0.1
    private const val SL_STEP_M = 0.1
    private const val DEFAULT_SL_MIN_FT = 2.0
    private const val DEFAULT_SL_MAX_FT = 5.2
    private const val MIN_SL_SPAN_FT = 1.0
    private const val MIN_SL_PAD_FT = 0.2
    private const val SL_STEP_FT = 0.2

    private const val DEFAULT_GCTB_MIN_PCT = 48.5
    private const val DEFAULT_GCTB_MAX_PCT = 51.5
    private const val GCTB_MIN_HALF_SPREAD_PCT = 1.5
    private const val GCTB_MIN_PAD_PCT = 0.5
    private const val GCTB_STEP_PCT = 0.5
    private const val GCTB_RELATIVE_PAD_FRACTION = 0.15

    private const val DEFAULT_TEMP_MIN_C = 10.0
    private const val DEFAULT_TEMP_MAX_C = 25.0
    private const val MIN_TEMP_SPAN_C = 4.0
    private const val MIN_TEMP_PAD_C = 1.0
    private const val TEMP_STEP_C = 1.0
    private const val DEFAULT_TEMP_MIN_F = 50.0
    private const val DEFAULT_TEMP_MAX_F = 77.0
    private const val MIN_TEMP_SPAN_F = 6.0
    private const val MIN_TEMP_PAD_F = 2.0
    private const val TEMP_STEP_F = 2.0
    private const val ZERO_DISPLAY_EPSILON = 0.05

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
     * Converts an internal `m` Step Length value into the active display unit
     * (`m` in [MyUnits.METRIC], `ft` in [MyUnits.IMPERIAL]).
     */
    fun stepLengthToDisplayUnit(meters: Double, unit: MyUnits): Double =
        if (unit == MyUnits.IMPERIAL) meters / BANALService.METER_PER_FOOT else meters

    /**
     * Converts an internal `°C` Temperature value into the active display unit
     * (`°C` in [MyUnits.METRIC], `°F` in [MyUnits.IMPERIAL]).
     */
    fun temperatureToDisplayUnit(celsius: Double, unit: MyUnits): Double =
        if (unit == MyUnits.IMPERIAL) celsius * FAHRENHEIT_SCALE + FREEZING_POINT_F else celsius

    /**
     * Returns the freezing reference temperature in [unit] (`0.0 °C` or `32.0 °F`).
     */
    fun freezingPointInDisplayUnit(unit: MyUnits): Double =
        if (unit == MyUnits.IMPERIAL) FREEZING_POINT_F else FREEZING_POINT_C

    /**
     * Formats an internal `°C` temperature with its resolved unit suffix (`"12.5 °C"` / `"-3.5 °C"` / `"25.7 °F"`).
     */
    fun formatTemperatureWithUnits(
        celsius: Double,
        unit: MyUnits,
        locale: java.util.Locale = java.util.Locale.getDefault()
    ): String {
        if (!celsius.isFinite()) return "--"
        val display = temperatureToDisplayUnit(celsius, unit)
        val normalized = if (abs(display) < ZERO_DISPLAY_EPSILON) 0.0 else display
        val suffix = if (unit == MyUnits.IMPERIAL) "°F" else "°C"
        return String.format(locale, "%.1f %s", normalized, suffix)
    }

    /**
     * Returns the 4 Garmin 5-tier physiological form thresholds for Vertical Ratio in `%`
     * (`[6.1, 7.5, 8.7, 10.1]`: `< 6.1` Superior | `6.1–7.4` Good | `7.5–8.6` Average |
     * `8.7–10.1` Fair | `> 10.1%` High).
     */
    fun verticalRatioThresholds(): List<Double> = listOf(
        VR_THRESHOLD_1_PCT,
        VR_THRESHOLD_2_PCT,
        VR_THRESHOLD_3_PCT,
        VR_THRESHOLD_4_PCT
    )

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

    /**
     * Computes outlier-resilient `(dataMin, dataMax)` Y-axis bounds for Vertical Ratio (`%`).
     */
    fun calculateVerticalRatioYAxisBounds(values: List<Double>): Pair<Double, Double> {
        val finite = values.filter { it.isFinite() && it > 0.0 }
        if (finite.isEmpty()) return DEFAULT_VR_MIN_PCT to DEFAULT_VR_MAX_PCT
        val (robustMin, robustMax) = computeRobustExtrema(finite)
        return snapPaddedBounds(
            lo = robustMin,
            hi = robustMax,
            minPad = MIN_VR_PAD_PCT,
            minSpan = MIN_VR_SPAN_PCT,
            step = VR_STEP_PCT,
            hardFloor = 0.0
        )
    }

    /**
     * Maps a Vertical Ratio (`%`) value to its 1-based Garmin 5-tier physiological form band (`1..5`):
     * `< 6.1` -> 1 (Superior), `6.1..7.4` -> 2 (Good), `7.5..8.6` -> 3 (Average),
     * `8.7..10.1` -> 4 (Fair), `> 10.1` -> 5 (High).
     */
    fun determineVerticalRatioBand(ratioPct: Double): Int = when {
        ratioPct < VR_THRESHOLD_1_PCT -> BAND_1
        ratioPct < VR_THRESHOLD_2_PCT -> BAND_2
        ratioPct < VR_THRESHOLD_3_PCT -> BAND_3
        ratioPct <= VR_THRESHOLD_4_PCT -> BAND_4
        else -> BAND_5
    }

    /**
     * Resolves the theme-aware physiological form color for a Vertical Ratio (`%`) value.
     */
    fun resolveVerticalRatioFormColor(
        ratioPct: Double,
        isDarkTheme: Boolean
    ): Color = TTColor.runningFormBandColor(
        bandIndex = determineVerticalRatioBand(ratioPct),
        isDarkTheme = isDarkTheme
    )

    /**
     * Builds clamped 5-tier physiological form reference bands for Vertical Ratio across `[dataMin, dataMax]`.
     */
    fun calculateVerticalRatioFormBands(
        dataMin: Double,
        dataMax: Double,
        isDarkTheme: Boolean
    ): List<TelemetryZoneBand> = buildFiveTierBands(
        thresholds = verticalRatioThresholds(),
        dataMin = dataMin,
        dataMax = dataMax,
        isDarkTheme = isDarkTheme
    )

    /**
     * Returns Vertical Ratio form band thresholds strictly inside `(dataMin, dataMax)`.
     */
    fun calculateVerticalRatioThresholdDashes(
        dataMin: Double,
        dataMax: Double
    ): List<Double> = verticalRatioThresholds().filter { it > dataMin && it < dataMax }

    /**
     * Computes outlier-resilient `(dataMin, dataMax)` Y-axis bounds for Ground Contact Balance (`%` Left share),
     * centered symmetrically around `50.0%` (`50% L / 50% R`) and clamped to `[0.0, 100.0]`.
     */
    fun calculateGroundContactBalanceYAxisBounds(values: List<Double>): Pair<Double, Double> {
        val finite = values.filter { it.isFinite() && it > 0.0 && it <= GCT_BALANCE_MAX_PCT }
        if (finite.isEmpty()) return DEFAULT_GCTB_MIN_PCT to DEFAULT_GCTB_MAX_PCT
        val (robustMin, robustMax) = computeRobustExtrema(finite)
        val rawHalfSpread = maxOf(
            abs(robustMin - GCT_BALANCE_CENTER_PCT),
            abs(robustMax - GCT_BALANCE_CENTER_PCT)
        )
        val paddedHalfSpread = maxOf(
            GCTB_MIN_HALF_SPREAD_PCT,
            rawHalfSpread + maxOf(GCTB_MIN_PAD_PCT, rawHalfSpread * GCTB_RELATIVE_PAD_FRACTION)
        )
        val snappedHalfSpread = (ceil(paddedHalfSpread / GCTB_STEP_PCT) * GCTB_STEP_PCT)
            .coerceAtMost(GCT_BALANCE_CENTER_PCT)
        val boundMin = (GCT_BALANCE_CENTER_PCT - snappedHalfSpread).coerceAtLeast(0.0)
        val boundMax = (GCT_BALANCE_CENTER_PCT + snappedHalfSpread).coerceAtMost(GCT_BALANCE_MAX_PCT)
        return boundMin to boundMax
    }

    /**
     * Builds symmetric deviation reference bands around `50.0%` (`50% L / 50% R`) for Ground Contact Balance:
     * `49.5–50.5%` Balanced (Green / Band 3), `48.5–49.5%` & `50.5–51.5%` Slight Asymmetry (Amber / Band 4),
     * `< 48.5%` & `> 51.5%` Elevated Asymmetry (Red / Band 5).
     */
    fun calculateGroundContactBalanceSymmetryBands(
        dataMin: Double,
        dataMax: Double,
        isDarkTheme: Boolean
    ): List<TelemetryZoneBand> {
        if (!dataMin.isFinite() || !dataMax.isFinite() || dataMax <= dataMin) return emptyList()
        val lowAmber = GCT_BALANCE_CENTER_PCT - GCT_BALANCE_AMBER_HALF_BAND_PCT
        val lowGreen = GCT_BALANCE_CENTER_PCT - GCT_BALANCE_GREEN_HALF_BAND_PCT
        val highGreen = GCT_BALANCE_CENTER_PCT + GCT_BALANCE_GREEN_HALF_BAND_PCT
        val highAmber = GCT_BALANCE_CENTER_PCT + GCT_BALANCE_AMBER_HALF_BAND_PCT
        val rawBands = listOf(
            Triple(BAND_5, dataMin, lowAmber),
            Triple(BAND_4, lowAmber, lowGreen),
            Triple(BAND_3, lowGreen, highGreen),
            Triple(BAND_4, highGreen, highAmber),
            Triple(BAND_5, highAmber, dataMax)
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

    /**
     * Returns the `50.0%` center symmetry reference line when strictly inside `(dataMin, dataMax)`.
     */
    fun calculateGroundContactBalanceThresholdDashes(
        dataMin: Double,
        dataMax: Double
    ): List<Double> = if (GCT_BALANCE_CENTER_PCT > dataMin && GCT_BALANCE_CENTER_PCT < dataMax) {
        listOf(GCT_BALANCE_CENTER_PCT)
    } else {
        emptyList()
    }

    /**
     * Computes outlier-resilient `(dataMin, dataMax)` Y-axis bounds for Step Length in [unit] (`m` or `ft`).
     */
    fun calculateStepLengthYAxisBounds(
        values: List<Double>,
        unit: MyUnits
    ): Pair<Double, Double> {
        val finite = values.filter { it.isFinite() && it > 0.0 }
        if (finite.isEmpty()) {
            return if (unit == MyUnits.IMPERIAL) {
                DEFAULT_SL_MIN_FT to DEFAULT_SL_MAX_FT
            } else {
                DEFAULT_SL_MIN_M to DEFAULT_SL_MAX_M
            }
        }
        val (robustMin, robustMax) = computeRobustExtrema(finite)
        val minPad = if (unit == MyUnits.IMPERIAL) MIN_SL_PAD_FT else MIN_SL_PAD_M
        val minSpan = if (unit == MyUnits.IMPERIAL) MIN_SL_SPAN_FT else MIN_SL_SPAN_M
        val step = if (unit == MyUnits.IMPERIAL) SL_STEP_FT else SL_STEP_M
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
     * Computes outlier-resilient `(dataMin, dataMax)` Y-axis bounds for Temperature in [unit] (`°C` or `°F`),
     * supporting negative sub-zero winter temperatures without clamping at zero.
     */
    fun calculateTemperatureYAxisBounds(
        values: List<Double>,
        unit: MyUnits
    ): Pair<Double, Double> {
        val finite = values.filter { it.isFinite() }
        if (finite.isEmpty()) {
            return if (unit == MyUnits.IMPERIAL) {
                DEFAULT_TEMP_MIN_F to DEFAULT_TEMP_MAX_F
            } else {
                DEFAULT_TEMP_MIN_C to DEFAULT_TEMP_MAX_C
            }
        }
        val (robustMin, robustMax) = computeRobustExtrema(finite)
        val minPad = if (unit == MyUnits.IMPERIAL) MIN_TEMP_PAD_F else MIN_TEMP_PAD_C
        val minSpan = if (unit == MyUnits.IMPERIAL) MIN_TEMP_SPAN_F else MIN_TEMP_SPAN_C
        val step = if (unit == MyUnits.IMPERIAL) TEMP_STEP_F else TEMP_STEP_C
        return snapPaddedBounds(
            lo = robustMin,
            hi = robustMax,
            minPad = minPad,
            minSpan = minSpan,
            step = step,
            hardFloor = Double.NEGATIVE_INFINITY
        )
    }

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

    private const val MAX_SNAP_GUARD_ITERATIONS = 16

    private fun snapPaddedBounds(
        lo: Double, hi: Double, minPad: Double, minSpan: Double, step: Double, hardFloor: Double
    ): Pair<Double, Double> {
        val inputsValid = listOf(lo, hi, minPad, minSpan, step).all { it.isFinite() } && step > 0.0
        if (!inputsValid) {
            val safeFloor = if (hardFloor.isFinite()) hardFloor else 0.0
            return safeFloor to (safeFloor + 1.0)
        }
        val rawSpan = (hi - lo).takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
        val pad = maxOf(minPad, (rawSpan * RELATIVE_PADDING_FRACTION).takeIf { it.isFinite() } ?: minPad)
        var boundMin = ((lo - pad).takeIf { it.isFinite() } ?: lo).coerceAtLeast(hardFloor)
        var boundMax = (hi + pad).takeIf { it.isFinite() } ?: hi
        if (boundMax - boundMin < minSpan) {
            val mid = boundMin + (boundMax - boundMin) / HALF_DIVISOR
            boundMin = (mid - minSpan / HALF_DIVISOR).coerceAtLeast(hardFloor)
            boundMax = (boundMin + minSpan).takeIf { it.isFinite() } ?: boundMax
        }
        val rawMin = (floor(boundMin / step) * step).takeIf { it.isFinite() } ?: boundMin
        val snappedMin = rawMin.coerceAtLeast(hardFloor)
        val initialMax = (ceil(boundMax / step) * step).takeIf { it.isFinite() } ?: boundMax
        return snappedMin to ensureMinSnappedSpan(snappedMin, initialMax, minSpan, step)
    }

    private fun ensureMinSnappedSpan(snappedMin: Double, initialMax: Double, minSpan: Double, step: Double): Double {
        var snappedMax = initialMax
        var guard = 0
        while (snappedMax - snappedMin < minSpan && guard < MAX_SNAP_GUARD_ITERATIONS) {
            val next = snappedMax + step
            if (!next.isFinite() || next <= snappedMax) break
            snappedMax = next
            guard++
        }
        return if (snappedMax.isFinite() && snappedMax > snappedMin) {
            snappedMax
        } else {
            val fallback = snappedMin + maxOf(minSpan, step)
            if (fallback.isFinite() && fallback > snappedMin) fallback else Math.nextUp(snappedMin)
        }
    }
}
