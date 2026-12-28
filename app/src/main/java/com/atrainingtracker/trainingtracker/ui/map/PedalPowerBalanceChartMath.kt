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

import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.PedalPowerBalanceMath
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Pure-Kotlin symmetric Y-axis bounds, 3-tier symmetry reference bands, and `50/50` center
 * reference line math for Aftermath L/R Pedal Power Balance telemetry charts (`REQ-REV-030.3`,
 * `ATT-10993`).
 */
object PedalPowerBalanceChartMath {

    private const val DEFAULT_MIN_PCT = 45.0
    private const val DEFAULT_MAX_PCT = 55.0
    private const val MIN_HALF_SPREAD_PCT = 5.0
    private const val MIN_PAD_PCT = 1.0
    private const val STEP_PCT = 1.0
    private const val RELATIVE_PAD_FRACTION = 0.15
    private const val OUTLIER_MIN_SAMPLE_COUNT = 10
    private const val P02_FRACTION = 0.02
    private const val P25_FRACTION = 0.25
    private const val P75_FRACTION = 0.75
    private const val P98_FRACTION = 0.98
    private const val IQR_FENCE_MULTIPLIER = 1.5
    private const val BAND_GREEN = 3
    private const val BAND_AMBER = 4
    private const val BAND_RED = 5

    /**
     * Computes outlier-resilient `(dataMin, dataMax)` Y-axis bounds centered symmetrically around
     * `50.0%` (`50% L / 50% R`) and clamped to `[0.0, 100.0]`.
     */
    fun calculateYAxisBounds(values: List<Double>): Pair<Double, Double> {
        val finite = values.filter(PedalPowerBalanceMath::isValidBalancePct)
        if (finite.isEmpty()) return DEFAULT_MIN_PCT to DEFAULT_MAX_PCT
        val (robustMin, robustMax) = computeRobustExtrema(finite)
        val rawHalfSpread = maxOf(
            abs(robustMin - PedalPowerBalanceMath.CENTER_BALANCE_PCT),
            abs(robustMax - PedalPowerBalanceMath.CENTER_BALANCE_PCT)
        )
        val paddedHalfSpread = maxOf(
            MIN_HALF_SPREAD_PCT,
            rawHalfSpread + maxOf(MIN_PAD_PCT, rawHalfSpread * RELATIVE_PAD_FRACTION)
        )
        val snappedHalfSpread = (ceil(paddedHalfSpread / STEP_PCT) * STEP_PCT)
            .coerceAtMost(PedalPowerBalanceMath.CENTER_BALANCE_PCT)
        val boundMin = (PedalPowerBalanceMath.CENTER_BALANCE_PCT - snappedHalfSpread)
            .coerceAtLeast(PedalPowerBalanceMath.MIN_BALANCE_PCT)
        val boundMax = (PedalPowerBalanceMath.CENTER_BALANCE_PCT + snappedHalfSpread)
            .coerceAtMost(PedalPowerBalanceMath.MAX_BALANCE_PCT)
        return boundMin to boundMax
    }

    /**
     * Builds symmetric deviation background bands around `50.0%` matching [PedalPowerBalanceMath]
     * tiers: `48–52%` Optimal (Green), `45–48%` & `52–55%` Mild (Amber), `<45%` & `>55%` Severe (Red).
     */
    fun calculateSymmetryBands(
        dataMin: Double,
        dataMax: Double,
        isDarkTheme: Boolean
    ): List<TelemetryZoneBand> {
        if (!dataMin.isFinite() || !dataMax.isFinite() || dataMax <= dataMin) return emptyList()
        val lowAmber = PedalPowerBalanceMath.CENTER_BALANCE_PCT - PedalPowerBalanceMath.MILD_DEVIATION_PCT
        val lowGreen = PedalPowerBalanceMath.CENTER_BALANCE_PCT - PedalPowerBalanceMath.OPTIMAL_DEVIATION_PCT
        val highGreen = PedalPowerBalanceMath.CENTER_BALANCE_PCT + PedalPowerBalanceMath.OPTIMAL_DEVIATION_PCT
        val highAmber = PedalPowerBalanceMath.CENTER_BALANCE_PCT + PedalPowerBalanceMath.MILD_DEVIATION_PCT
        val rawBands = listOf(
            Triple(BAND_RED, dataMin, lowAmber),
            Triple(BAND_AMBER, lowAmber, lowGreen),
            Triple(BAND_GREEN, lowGreen, highGreen),
            Triple(BAND_AMBER, highGreen, highAmber),
            Triple(BAND_RED, highAmber, dataMax)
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
     * Returns the `50.0%` (`50/50`) center reference line when strictly inside `(dataMin, dataMax)`.
     */
    fun calculateThresholdDashes(dataMin: Double, dataMax: Double): List<Double> =
        if (PedalPowerBalanceMath.CENTER_BALANCE_PCT > dataMin &&
            PedalPowerBalanceMath.CENTER_BALANCE_PCT < dataMax
        ) {
            listOf(PedalPowerBalanceMath.CENTER_BALANCE_PCT)
        } else {
            emptyList()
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
}
