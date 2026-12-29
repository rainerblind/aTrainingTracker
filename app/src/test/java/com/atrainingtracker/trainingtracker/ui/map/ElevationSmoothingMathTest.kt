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

import com.atrainingtracker.trainingtracker.testing.Tst
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * Pure mathematical unit tests for [ElevationSmoothingMath] verifying quantization staircase
 * elimination, dynamic boundary weight renormalization, crest preservation, and linear-time complexity.
 * (TST-UI-257 / REQ-UI-297)
 */
class ElevationSmoothingMathTest {

    private fun createDummyPoint(distance: Double, altitude: Double): PathPoint {
        return PathPoint(
            distance = distance,
            latLng = LatLng(48.7, 9.1),
            altitude = altitude,
            timeSec = (distance / 3.0).toLong()
        )
    }

    @Test
    fun testStaircaseElimination_onQuantizedSteps() {
        // Construct a synthetic 500m track sampled every 2m
        // Raw altitude steps up by 0.4m every 20m (average grade: 0.4 / 20 * 100 = 2.0%)
        val points = mutableListOf<PathPoint>()
        var d = 0.0
        while (d <= 500.0) {
            val stepIndex = (d / 20.0).toInt()
            val rawAlt = 100.0 + stepIndex * 0.4
            points.add(createDummyPoint(d, rawAlt))
            d += 2.0
        }

        val smoothed = ElevationSmoothingMath.smoothAltitudes(points)
        assertEquals(points.size, smoothed.size)

        // 1. Strictly monotonic progression in the interior (eliminating 0% plateaus)
        for (i in 0 until smoothed.size - 1) {
            assertTrue(
                "Smoothed altitude at index $i (${smoothed[i]}) must be <= next (${smoothed[i + 1]})",
                smoothed[i + 1] > smoothed[i]
            )
        }

        // 2. Continuous grade evaluation in the interior (away from boundary cutoffs)
        // With raw data, grade oscillated between 0.0% on plateaus and 20.0% at step boundaries!
        // With distance-weighted Gaussian smoothing, grade should stay tightly around ~2.0%
        val interiorStart = points.indexOfFirst { it.distance >= 63.0 }
        val interiorEnd = points.indexOfLast { it.distance <= 437.0 }

        for (i in interiorStart until interiorEnd) {
            val p1 = points[i]
            val p2 = points[i + 1]
            val grade = ElevationSmoothingMath.calculateGrade(p1.distance, smoothed[i], p2.distance, smoothed[i + 1])
            assertTrue(
                "Grade at distance ${p1.distance}m was $grade%, expected smooth climb between 1.5% and 2.5%",
                grade in 1.5..2.5
            )
        }
    }

    @Test
    fun testDefaultConstantsAndDynamicCutoffScaling() {
        assertEquals("DEFAULT_SIGMA must be 21.0 meters (ATT-2746)", 21.0, ElevationSmoothingMath.DEFAULT_SIGMA, 0.001)
        assertEquals("DEFAULT_CUTOFF must be 63.0 meters (ATT-2746)", 63.0, ElevationSmoothingMath.DEFAULT_CUTOFF, 0.001)

        // Verify custom sigma scales cutoff dynamically
        val points = listOf(
            createDummyPoint(0.0, 100.0),
            createDummyPoint(20.0, 102.0),
            createDummyPoint(40.0, 104.0),
            createDummyPoint(60.0, 106.0)
        )
        val resultCustom = ElevationSmoothingMath.smoothAltitudes(points, sigma = 15.0)
        assertEquals(4, resultCustom.size)
        assertTrue(resultCustom[1] > resultCustom[0])
    }

    @Test
    fun testBoundaryWeightRenormalization_noSaggingOrPeaking() {
        // Track from 0m to 2000m with linear climb from 250m to 400m
        val points = mutableListOf<PathPoint>()
        var d = 0.0
        while (d <= 2000.0) {
            val alt = 250.0 + (d / 2000.0) * 150.0
            points.add(createDummyPoint(d, alt))
            d += 5.0
        }

        val smoothed = ElevationSmoothingMath.smoothAltitudes(points)

        // Start boundary: must not sag towards 0.0
        assertEquals("Start boundary must match initial elevation within 0.1%", 250.0, smoothed[0], 0.25)

        // End boundary: must not sag or peak
        assertEquals("End boundary must match final elevation within 0.1%", 400.0, smoothed.last(), 0.4)
    }

    @Test
    fun testSummitAndSaddlePreservation() {
        // Bell-shaped hill: base at 200m, peak at 300m at distance 500m, base at 200m at distance 1000m
        val points = mutableListOf<PathPoint>()
        var d = 0.0
        while (d <= 1000.0) {
            // Gaussian shaped hill with peak 300m
            val diff = (d - 500.0) / 100.0
            val alt = 200.0 + 100.0 * kotlin.math.exp(-0.5 * diff * diff)
            points.add(createDummyPoint(d, alt))
            d += 5.0
        }

        val smoothed = ElevationSmoothingMath.smoothAltitudes(points)

        // True peak is at 500m (index 100) with altitude 300.0m
        val peakIndex = points.indexOfFirst { it.distance == 500.0 }
        val smoothedPeak = smoothed[peakIndex]

        // Peak must be preserved without severe flattening (sigma=35m over a broad hill should preserve >= 290m)
        assertTrue(
            "Smoothed peak was $smoothedPeak, expected >= 290.0m",
            smoothedPeak >= 290.0
        )

        // Max altitude must still occur within +/- 10m of the true peak
        val maxSmoothedIndex = smoothed.indices.maxByOrNull { smoothed[it] }!!
        val maxSmoothedDist = points[maxSmoothedIndex].distance
        assertEquals(500.0, maxSmoothedDist, 10.0)
    }

    @Test
    fun testDegenerateAndEdgeCaseInputs() {
        // 1. Empty list
        val emptyResult = ElevationSmoothingMath.smoothAltitudes(emptyList())
        assertEquals(0, emptyResult.size)

        // 2. Single point
        val singlePoint = listOf(createDummyPoint(100.0, 345.6))
        val singleResult = ElevationSmoothingMath.smoothAltitudes(singlePoint)
        assertEquals(1, singleResult.size)
        assertEquals(345.6, singleResult[0], 0.001)

        // 3. Duplicate distances
        val duplicatePoints = listOf(
            createDummyPoint(0.0, 100.0),
            createDummyPoint(0.0, 100.0),
            createDummyPoint(0.0, 100.0)
        )
        val duplicateResult = ElevationSmoothingMath.smoothAltitudes(duplicatePoints)
        assertEquals(3, duplicateResult.size)
        assertEquals(100.0, duplicateResult[0], 0.001)
    }

    private fun isBytecodeInstrumentationActive(): Boolean {
        val hasCoverageAgent = try {
            // Android compile SDK jar omits java.lang.management; query RuntimeMXBean reflectively.
            val mgmtClass = Class.forName("java.lang.management.ManagementFactory")
            val runtimeBean = mgmtClass.getMethod("getRuntimeMXBean").invoke(null)
            val runtimeMxClass = Class.forName("java.lang.management.RuntimeMXBean")
            val inputArgs = runtimeMxClass.getMethod("getInputArguments").invoke(runtimeBean) as? List<*>
            inputArgs?.any { rawArg ->
                val arg = rawArg?.toString().orEmpty()
                arg.contains("-javaagent", ignoreCase = true) &&
                    (arg.contains("kover", ignoreCase = true) ||
                        arg.contains("coverage", ignoreCase = true) ||
                        arg.contains("jacoco", ignoreCase = true))
            } == true
        } catch (_: Throwable) {
            false
        }
        val hasInstrumentedFields = ElevationSmoothingMath::class.java.declaredFields.any { field ->
            field.isSynthetic &&
                (field.name.contains("hits", ignoreCase = true) ||
                    field.name.contains("jacoco", ignoreCase = true))
        }
        return hasCoverageAgent || hasInstrumentedFields
    }

    @Test
    fun testHighDensityBenchmark_10000Points() {
        val points = List(10_000) { i ->
            val d = i * 2.5 // 25 km total
            val alt = 200.0 + 50.0 * kotlin.math.sin(d / 1000.0)
            createDummyPoint(d, alt)
        }

        // Warm up JIT across the full dense input so C1 compilation completes before timing.
        repeat(3) {
            val warmup = ElevationSmoothingMath.smoothAltitudes(points)
            assertEquals(10_000, warmup.size)
        }

        // Measure multiple iterations and evaluate the median so isolated GC/scheduler pauses
        // under parallel Gradle test workers do not cause false flakes while O(N^2) regressions still fail.
        val sampleDurationsMs = DoubleArray(5) {
            val startNs = System.nanoTime()
            val result = ElevationSmoothingMath.smoothAltitudes(points)
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
            assertEquals(10_000, result.size)
            elapsedMs
        }
        val medianMs = sampleDurationsMs.sorted()[sampleDurationsMs.size / 2]

        val instrumented = isBytecodeInstrumentationActive()
        val budgetMs = if (instrumented) 250.0 else 50.0
        val samplesFormatted = sampleDurationsMs.joinToString(prefix = "[", postfix = "]") {
            "%.2f".format(Locale.US, it)
        }
        println(
            "ElevationSmoothingMathTest benchmark: median=%.2f ms, samples=%s, instrumented=%s, budget=%.0f ms"
                .format(Locale.US, medianMs, samplesFormatted, instrumented, budgetMs)
        )

        assertTrue(
            "Smoothing 10,000 dense points took median %.2f ms (samples=%s, instrumented=%s), expected < %.0f ms"
                .format(Locale.US, medianMs, samplesFormatted, instrumented, budgetMs),
            medianMs < budgetMs
        )
    }

    /**
     * TST-SEN-025.8: On terrain above sea level (medianAlt > 50m), isolated 0.0m dropouts
     * (e.g. from 2D route cache poisoning or unrecorded points) must be interpolated smoothly
     * across the surrounding terrain, never plunging the profile to 0.0m.
     */
    @Test
    fun testSmoothAltitudes_interpolatesZeroDropoutsWhenMedianAltAbove50m() {
        val points = listOf(
            createDummyPoint(0.0, 0.0), // Isolated 0.0m dropout at start
            createDummyPoint(100.0, 435.0),
            createDummyPoint(200.0, 438.0),
            createDummyPoint(300.0, 0.0), // Isolated 0.0m dropout mid-ride
            createDummyPoint(400.0, 442.0),
            createDummyPoint(500.0, 445.0),
            createDummyPoint(600.0, 0.0) // Isolated 0.0m dropout near finish
        )

        val smoothed = ElevationSmoothingMath.smoothAltitudes(points)
        assertEquals(points.size, smoothed.size)

        // All points must be smoothed cleanly within the 430-450m band
        for (i in smoothed.indices) {
            assertTrue(
                "Smoothed altitude at index $i was ${smoothed[i]}, expected >= 430.0m and <= 450.0m",
                smoothed[i] >= 430.0 && smoothed[i] <= 450.0
            )
        }
    }

    /**
     * TST-SEN-025.8: On authentic coastal workouts near sea level (medianAlt <= 50m),
     * real 0.0m altitudes must NOT be dropped or treated as invalid outliers.
     */
    @Test
    fun testSmoothAltitudes_preservesAuthenticZeroAltitudeWhenMedianAltAtSeaLevel() {
        val points = listOf(
            createDummyPoint(0.0, 0.0),
            createDummyPoint(50.0, 2.0),
            createDummyPoint(100.0, 0.0),
            createDummyPoint(150.0, 1.0),
            createDummyPoint(200.0, 0.0)
        )

        val smoothed = ElevationSmoothingMath.smoothAltitudes(points)
        assertEquals(points.size, smoothed.size)

        // Coastal altitudes stay near 0m and include authentic 0.0m values
        assertTrue(smoothed.minOrNull()!! <= 1.0)
        assertTrue(smoothed.maxOrNull()!! <= 3.0)
    }

    /**
     * TST-SEN-025.8: calculateElevationBounds excludes 0.0m dropouts on inland workouts (median > 50m)
     * and sanitizes corrupt 0.0m minAltitudeOverride values.
     */
    @Test
    fun testCalculateElevationBounds_filtersZeroDropoutsWhenMedianAltAbove50m() {
        val points = listOf(
            createDummyPoint(0.0, 0.0),
            createDummyPoint(100.0, 435.0),
            createDummyPoint(200.0, 440.0),
            createDummyPoint(300.0, 442.0),
            createDummyPoint(400.0, 445.0)
        )

        val bounds = calculateElevationBounds(
            pathPoints = points,
            minAltitudeOverride = 0.0, // Corrupt 0.0m extrema override from database
            maxAltitudeOverride = 446.0
        )

        // Baseline must NOT be 0.0m! It must be clamped around the 430-445m terrain band.
        assertTrue(
            "bounds.min was ${bounds.min}, expected >= 420.0m (sanitized against 0.0m dropout)",
            bounds.min >= 420.0
        )
        assertTrue(
            "bounds.max was ${bounds.max}, expected <= 460.0m",
            bounds.max <= 460.0
        )
    }

    @Tst("TST-STB-052.2")
    @Test
    fun testSmoothAltitudesAndGrade_guardNonFiniteSigmaSubnormalUnderflowAndInfinity_TST_STB_052_2() {
        val points = listOf(
            createDummyPoint(0.0, 500.0),
            createDummyPoint(25.0, Double.POSITIVE_INFINITY),
            createDummyPoint(50.0, 520.0),
            createDummyPoint(75.0, Double.NEGATIVE_INFINITY),
            createDummyPoint(100.0, 540.0)
        )

        // sigma <= 0, subnormal underflow (1e-200), NaN, Infinity, cutoff <= 0 must never yield NaN
        for (badSigma in listOf(0.0, -10.0, 1e-200, Double.NaN, Double.POSITIVE_INFINITY)) {
            val res = ElevationSmoothingMath.smoothAltitudes(points, sigma = badSigma)
            assertEquals(points.size, res.size)
            assertTrue("sigma=$badSigma must yield 100% finite altitudes", res.all { it.isFinite() })
            assertEquals(500.0, res[0], 1e-6)
            assertEquals(510.0, res[1], 1e-6)
            assertEquals(520.0, res[2], 1e-6)
            assertEquals(530.0, res[3], 1e-6)
            assertEquals(540.0, res[4], 1e-6)
        }
        val zeroCutoff = ElevationSmoothingMath.smoothAltitudes(points, sigma = 21.0, cutoff = 0.0)
        assertTrue(zeroCutoff.all { it.isFinite() })

        // Single-point non-finite altitude falls back to 0.0
        assertEquals(0.0, ElevationSmoothingMath.smoothAltitudes(listOf(createDummyPoint(0.0, Double.NaN)))[0], 1e-6)
        assertEquals(0.0, ElevationSmoothingMath.smoothAltitudes(listOf(createDummyPoint(0.0, Double.POSITIVE_INFINITY)))[0], 1e-6)

        // Normal sigma smooths sanitized finite altitudes cleanly without Infinity poisoning
        val normalSmoothed = ElevationSmoothingMath.smoothAltitudes(points, sigma = 21.0)
        assertTrue(normalSmoothed.all { it.isFinite() && it in 495.0..545.0 })

        // calculateGrade guards non-finite arguments and negative minDistDiff / zero distDiff
        assertEquals(0.0, ElevationSmoothingMath.calculateGrade(0.0, 100.0, 0.0, 110.0, minDistDiff = -5.0), 1e-6)
        assertEquals(0.0, ElevationSmoothingMath.calculateGrade(Double.NaN, 100.0, 10.0, 110.0), 1e-6)
        assertEquals(0.0, ElevationSmoothingMath.calculateGrade(0.0, Double.POSITIVE_INFINITY, 10.0, 110.0), 1e-6)
        assertEquals(0.0, ElevationSmoothingMath.calculateGrade(0.0, 100.0, 10.0, 110.0, minDistDiff = Double.NaN), 1e-6)
    }
}
