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

import com.atrainingtracker.trainingtracker.testing.Tst

import com.atrainingtracker.trainingtracker.database.AthleteMmpBenchmark
import com.atrainingtracker.trainingtracker.database.MmpTimeWindow
import com.atrainingtracker.trainingtracker.physiology.MmpDensityCalculator
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes
import com.atrainingtracker.trainingtracker.ui.tracking.MmpXAxisBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/**
 * Pure-JVM unit tests for [AthleteMmpMath] and [NavRoutes.workouts] direct workoutId encoding
 * (`REQ-SET-138.2`, `REQ-SET-138.3`, `REQ-SET-138.4`, `TST-SET-138.2`, `TST-SET-140.2`, `ATT-9721`, `ATT-9821`).
 */
class AthleteMmpMathTest {

    @Test
    @Tst("TST-SET-138.2")
    fun computeCpHyperbolaWatts_usesKilojoulesToJoulesConversion_TST_SET_138_2() {
        // P(t) = CP + (W'_kJ * 1000) / t with CP = 280 W, W' = 20.0 kJ (= 20,000 J)
        assertEquals(4280.0, AthleteMmpMath.computeCpHyperbolaWatts(5.0, 280.0, 20.0)!!, 1e-6)
        assertEquals(280.0 + 20_000.0 / 60.0, AthleteMmpMath.computeCpHyperbolaWatts(60.0, 280.0, 20.0)!!, 1e-6)
        assertEquals(280.0 + 20_000.0 / 300.0, AthleteMmpMath.computeCpHyperbolaWatts(300.0, 280.0, 20.0)!!, 1e-6)
        assertEquals(280.0 + 20_000.0 / 1200.0, AthleteMmpMath.computeCpHyperbolaWatts(1200.0, 280.0, 20.0)!!, 1e-6)

        // Finite & positive guards
        assertNull(AthleteMmpMath.computeCpHyperbolaWatts(0.0, 280.0, 20.0))
        assertNull(AthleteMmpMath.computeCpHyperbolaWatts(-5.0, 280.0, 20.0))
        assertNull(AthleteMmpMath.computeCpHyperbolaWatts(60.0, 0.0, 20.0))
        assertNull(AthleteMmpMath.computeCpHyperbolaWatts(60.0, 280.0, 0.0))
        assertNull(AthleteMmpMath.computeCpHyperbolaWatts(60.0, Double.NaN, 20.0))
        assertNull(AthleteMmpMath.computeCpHyperbolaWatts(60.0, 280.0, Double.POSITIVE_INFINITY))
    }

    @Test
    @Tst("TST-SET-138.2")
    fun sampleCpHyperbolaCurve_omitsWhenDisabledOrUnset_andSamplesMonotonicallyWhenValid_TST_SET_138_2() {
        val bounds = MmpXAxisBounds(minDurationSec = 5, maxDurationSec = 1200)

        assertTrue(AthleteMmpMath.sampleCpHyperbolaCurve(bounds, 280.0, 20.0, enableCriticalPowerModel = false).isEmpty())
        assertTrue(AthleteMmpMath.sampleCpHyperbolaCurve(bounds, null, 20.0, enableCriticalPowerModel = true).isEmpty())
        assertTrue(AthleteMmpMath.sampleCpHyperbolaCurve(bounds, 280.0, null, enableCriticalPowerModel = true).isEmpty())
        assertTrue(AthleteMmpMath.sampleCpHyperbolaCurve(bounds, 0.0, 20.0, enableCriticalPowerModel = true).isEmpty())
        assertTrue(AthleteMmpMath.sampleCpHyperbolaCurve(bounds, 280.0, -5.0, enableCriticalPowerModel = true).isEmpty())

        val samples = AthleteMmpMath.sampleCpHyperbolaCurve(bounds, 280.0, 20.0, enableCriticalPowerModel = true)
        assertEquals(AthleteMmpMath.DEFAULT_HYPERBOLA_SAMPLES, samples.size)
        assertEquals(0f, samples.first().first, 1e-5f)
        assertEquals(1f, samples.last().first, 1e-5f)
        assertEquals(4280.0, samples.first().second, 1e-3)
        assertEquals(280.0 + 20_000.0 / 1200.0, samples.last().second, 1e-3)

        // Strictly monotonic decreasing power across increasing logarithmic duration
        for (i in 1 until samples.size) {
            assertTrue("normX must increase strictly", samples[i].first > samples[i - 1].first)
            assertTrue("hyperbola watts must decrease strictly", samples[i].second < samples[i - 1].second)
        }
    }

    @Test
    @Tst("TST-SET-138.2")
    fun computeBenchmarkWPerKg_andAllTimeOverlayGuard_TST_SET_138_2() {
        assertEquals(288.0 / 72.0, AthleteMmpMath.computeBenchmarkWPerKg(288.0, 72.0)!!, 1e-6)
        assertNull(AthleteMmpMath.computeBenchmarkWPerKg(288.0, null))
        assertNull(AthleteMmpMath.computeBenchmarkWPerKg(288.0, 0.0))
        assertNull(AthleteMmpMath.computeBenchmarkWPerKg(288.0, -70.0))
        assertNull(AthleteMmpMath.computeBenchmarkWPerKg(Double.NaN, 72.0))

        val sampleAllTime = listOf(AthleteMmpBenchmark(5, 750.0, 1L, "Ride", 1_780_000_000_000L))
        assertTrue(AthleteMmpMath.shouldShowAllTimeReferenceOverlay(MmpTimeWindow.LAST_42_DAYS, sampleAllTime))
        assertTrue(AthleteMmpMath.shouldShowAllTimeReferenceOverlay(MmpTimeWindow.YEAR_TO_DATE, sampleAllTime))
        assertTrue(AthleteMmpMath.shouldShowAllTimeReferenceOverlay(MmpTimeWindow.LAST_12_MONTHS, sampleAllTime))
        assertFalse(AthleteMmpMath.shouldShowAllTimeReferenceOverlay(MmpTimeWindow.ALL_TIME, sampleAllTime))
        assertFalse(AthleteMmpMath.shouldShowAllTimeReferenceOverlay(MmpTimeWindow.LAST_42_DAYS, emptyList()))
    }

    @Test
    @Tst("TST-SET-138.2")
    fun navRoutesWorkouts_preservesBackwardsCompatibilityAndEncodesWorkoutId_TST_SET_138_4() {
        assertEquals("workouts", NavRoutes.workouts(pushed = false))
        assertEquals("workouts?pushed=true", NavRoutes.workouts(pushed = true))
        assertEquals("workouts?pushed=true&workoutId=42", NavRoutes.workouts(pushed = true, workoutId = 42L))
        assertEquals("workouts?workoutId=42", NavRoutes.workouts(pushed = false, workoutId = 42L))
        assertEquals("workouts?pushed=true", NavRoutes.workouts(pushed = true, workoutId = -1L))
        assertEquals("workouts?pushed=true", NavRoutes.workouts(pushed = true, workoutId = 0L))
    }

    @Test
    @Tst("TST-SET-138.2")
    fun resolveScrubReadout_anchorSnapZoneReturnsExactAnchorMaxMedianAndSampleCount_TST_SET_140_2() {
        val benchmarks = listOf(
            AthleteMmpBenchmark(5, 892.0, 1L, "Sprint", 1_790_000_000_000L),
            AthleteMmpBenchmark(60, 485.0, 2L, "1m Peak", 1_790_000_000_000L),
            AthleteMmpBenchmark(300, 352.0, 3L, "5m Peak", 1_790_000_000_000L),
            AthleteMmpBenchmark(1200, 308.0, 4L, "20m Peak", 1_790_000_000_000L)
        )
        val grid = MmpDensityCalculator.computeGridFromDurationSamples(
            samplesByDurationSec = mapOf(
                5 to listOf(540.0, 560.0, 580.0, 620.0, 892.0),
                60 to listOf(320.0, 335.0, 340.0, 355.0, 380.0, 410.0, 485.0),
                300 to listOf(235.0, 238.0, 240.0, 242.0, 245.0, 250.0, 260.0, 280.0, 352.0),
                1200 to listOf(205.0, 215.0, 220.0, 230.0, 308.0)
            ),
            minSamplesPerColumn = 3
        )

        // Tap inside upper 3% snap zone approaching 1m from left (t = 0.985 between 5s and 60s -> ~57.8s)
        val approaching1m = 5.0 * (60.0 / 5.0).pow(0.985)
        val snappedLeft1m = requireNotNull(
            AthleteMmpMath.resolveScrubReadout(
                durationSec = approaching1m,
                selectedBenchmarks = benchmarks,
                densityGrid = grid,
                athleteWeightKg = 72.0,
                includeMedian = true
            )
        )
        assertEquals(60, snappedLeft1m.durationSeconds)
        assertEquals(485.0, snappedLeft1m.maxWatts, 1e-6)
        assertEquals(485, snappedLeft1m.maxRoundedWatts)
        assertEquals(355.0, requireNotNull(snappedLeft1m.medianWatts), 1e-6)
        assertEquals(7, snappedLeft1m.sampleCount)

        // Tap inside lower 3% snap zone leaving 1m toward 5m (t = 0.02 between 60s and 300s -> ~61.96s)
        val leaving1m = 60.0 * (300.0 / 60.0).pow(0.02)
        val snappedRight1m = requireNotNull(
            AthleteMmpMath.resolveScrubReadout(
                durationSec = leaving1m,
                selectedBenchmarks = benchmarks,
                densityGrid = grid,
                athleteWeightKg = 72.0,
                includeMedian = true
            )
        )
        assertEquals(60, snappedRight1m.durationSeconds)
        assertEquals(485.0, snappedRight1m.maxWatts, 1e-6)
        assertEquals(485, snappedRight1m.maxRoundedWatts)
        assertEquals(355.0, requireNotNull(snappedRight1m.medianWatts), 1e-6)
        assertEquals(7, snappedRight1m.sampleCount)
    }

    @Test
    @Tst("TST-SET-138.2")
    fun resolveNextTapDuration_selectsNewDurationAndTogglesOffOnRepeatTap_TST_SET_140_2() {
        val bounds = MmpXAxisBounds(minDurationSec = 5, maxDurationSec = 1200)

        // Fresh tap selects tapped duration
        assertEquals(60.0, AthleteMmpMath.resolveNextTapDuration(null, 60.0, bounds)!!, 1e-6)

        // Re-tapping at or very near currently inspected duration toggles off (null)
        assertNull(AthleteMmpMath.resolveNextTapDuration(60, 60.0, bounds))
        assertNull(AthleteMmpMath.resolveNextTapDuration(60, 63.0, bounds))

        // Tapping a different duration moves inspection to the new duration
        assertEquals(300.0, AthleteMmpMath.resolveNextTapDuration(60, 300.0, bounds)!!, 1e-6)

        // Non-positive or non-finite inputs safely return null
        assertNull(AthleteMmpMath.resolveNextTapDuration(60, 0.0, bounds))
        assertNull(AthleteMmpMath.resolveNextTapDuration(null, Double.NaN, bounds))
    }
}
