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

import kotlin.math.abs
import kotlin.math.exp

/**
 * Pure mathematical engine providing distance-weighted Gaussian kernel elevation smoothing
 * and continuous slope grade evaluation for [ElevationProfile]. (REQ-UI-297 / ATT-2512)
 */
object ElevationSmoothingMath {

    const val DEFAULT_SIGMA: Double = 21.0 // Spatial kernel radius in meters (ATT-2746)
    const val DEFAULT_CUTOFF: Double = 63.0 // 3 * sigma cutoff radius in meters (ATT-2746)

    private const val DEFAULT_CUTOFF_SIGMA_MULTIPLIER: Double = 3.0
    private const val SEA_LEVEL_OUTLIER_MEDIAN_METERS: Double = 50.0
    private const val ZERO_ALTITUDE_EPSILON: Double = 1e-4
    private const val MIN_INTERP_DISTANCE_SPAN: Double = 1e-6
    private const val MIN_REGRESSION_DET_EPSILON: Double = 1e-9
    private const val PERCENT_MULTIPLIER: Double = 100.0

    /**
     * Smooths an elevation series using local linear regression with a distance-weighted Gaussian kernel.
     */
    fun smoothAltitudes(
        pathPoints: List<PathPoint>,
        sigma: Double = DEFAULT_SIGMA,
        cutoff: Double = DEFAULT_CUTOFF_SIGMA_MULTIPLIER * sigma
    ): DoubleArray {
        val n = pathPoints.size
        if (n <= 1) {
            return if (n == 0) {
                DoubleArray(0)
            } else {
                doubleArrayOf(pathPoints[0].altitude?.takeIf { it.isFinite() } ?: 0.0)
            }
        }

        val validAlts = pathPoints.mapNotNull { it.altitude }.filter { it.isFinite() }
        return if (validAlts.isEmpty()) {
            DoubleArray(n) { 0.0 }
        } else {
            val sortedAlts = validAlts.sorted()
            val medianAlt = sortedAlts[sortedAlts.size / 2]
            val (distances, altitudes) = buildSanitizedAltitudeArrays(pathPoints, medianAlt)
            val invTwoSigmaSq = resolveInverseTwoSigmaSq(sigma, cutoff)
            if (invTwoSigmaSq == null) {
                altitudes
            } else {
                applyGaussianLoessKernel(distances, altitudes, cutoff, invTwoSigmaSq)
            }
        }
    }

    private fun resolveInverseTwoSigmaSq(sigma: Double, cutoff: Double): Double? {
        val validParams = sigma.isFinite() && sigma > 0.0 && cutoff.isFinite() && cutoff > 0.0
        if (!validParams) return null
        val inv = 1.0 / (2.0 * sigma * sigma)
        return inv.takeIf { it.isFinite() && it > 0.0 }
    }

    private fun buildSanitizedAltitudeArrays(
        pathPoints: List<PathPoint>,
        medianAlt: Double
    ): Pair<DoubleArray, DoubleArray> {
        val n = pathPoints.size
        val isZeroAnOutlier = medianAlt > SEA_LEVEL_OUTLIER_MEDIAN_METERS
        val distances = DoubleArray(n)
        val altitudes = DoubleArray(n)

        var lastValidIdx = -1
        for (idx in 0 until n) {
            val rawDist = pathPoints[idx].distance
            distances[idx] = if (rawDist.isFinite()) rawDist else if (idx > 0) distances[idx - 1] else 0.0
            val finiteAlt = pathPoints[idx].altitude?.takeIf { it.isFinite() }
            val isOutlierZero = finiteAlt != null && isZeroAnOutlier && abs(finiteAlt) < ZERO_ALTITUDE_EPSILON
            if (finiteAlt != null && !isOutlierZero) {
                altitudes[idx] = finiteAlt
                fillInterpolatedGap(distances, altitudes, lastValidIdx, idx, finiteAlt)
                lastValidIdx = idx
            }
        }

        if (lastValidIdx in 0 until (n - 1)) {
            val lastAlt = altitudes[lastValidIdx]
            for (k in (lastValidIdx + 1) until n) altitudes[k] = lastAlt
        } else if (lastValidIdx == -1) {
            for (k in 0 until n) altitudes[k] = medianAlt
        }
        return distances to altitudes
    }

    private fun fillInterpolatedGap(
        distances: DoubleArray,
        altitudes: DoubleArray,
        lastValidIdx: Int,
        currentIdx: Int,
        currentAlt: Double
    ) {
        if (lastValidIdx == -1) {
            for (k in 0 until currentIdx) altitudes[k] = currentAlt
            return
        }
        if (currentIdx <= lastValidIdx + 1) return

        val d0 = distances[lastValidIdx]
        val a0 = altitudes[lastValidIdx]
        val dSpan = distances[currentIdx] - d0
        for (k in (lastValidIdx + 1) until currentIdx) {
            val interp = if (dSpan.isFinite() && dSpan > MIN_INTERP_DISTANCE_SPAN) {
                a0 + (currentAlt - a0) * ((distances[k] - d0) / dSpan)
            } else {
                a0
            }
            altitudes[k] = if (interp.isFinite()) interp else a0
        }
    }

    private fun applyGaussianLoessKernel(
        distances: DoubleArray,
        altitudes: DoubleArray,
        cutoff: Double,
        invTwoSigmaSq: Double
    ): DoubleArray {
        val n = distances.size
        val result = DoubleArray(n)
        var left = 0
        var right = 0

        for (i in 0 until n) {
            val centerDist = distances[i]
            while (left < n && centerDist - distances[left] > cutoff) left++
            while (right < n && distances[right] - centerDist <= cutoff) right++

            var s0 = 0.0
            var s1 = 0.0
            var s2 = 0.0
            var t0 = 0.0
            var t1 = 0.0
            for (j in left until right) {
                val dx = distances[j] - centerDist
                val w = exp(-(dx * dx) * invTwoSigmaSq)
                val y = altitudes[j]
                s0 += w
                s1 += w * dx
                s2 += w * dx * dx
                t0 += w * y
                t1 += w * y * dx
            }

            val det = s0 * s2 - s1 * s1
            val smoothed = when {
                det.isFinite() && det > MIN_REGRESSION_DET_EPSILON -> (t0 * s2 - t1 * s1) / det
                s0.isFinite() && s0 > 0.0 -> t0 / s0
                else -> altitudes[i]
            }
            result[i] = if (smoothed.isFinite()) smoothed else altitudes[i]
        }
        return result
    }

    /**
     * Calculates the slope grade in percent between two smoothed points.
     * Returns 0.0 if the horizontal distance delta is less than or equal to [minDistDiff].
     */
    fun calculateGrade(
        dist1: Double,
        alt1: Double,
        dist2: Double,
        alt2: Double,
        minDistDiff: Double = 1.0
    ): Double {
        val allFinite = listOf(dist1, alt1, dist2, alt2, minDistDiff).all { it.isFinite() }
        if (!allFinite) return 0.0
        val distDiff = dist2 - dist1
        return if (distDiff.isFinite() && distDiff > 0.0 && distDiff > minDistDiff) {
            val grade = ((alt2 - alt1) / distDiff) * PERCENT_MULTIPLIER
            if (grade.isFinite()) grade else 0.0
        } else {
            0.0
        }
    }
}
