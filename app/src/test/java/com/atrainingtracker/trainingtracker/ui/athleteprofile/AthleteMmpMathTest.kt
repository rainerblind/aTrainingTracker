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

import com.atrainingtracker.trainingtracker.database.AthleteMmpBenchmark
import com.atrainingtracker.trainingtracker.database.MmpTimeWindow
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes
import com.atrainingtracker.trainingtracker.ui.tracking.MmpXAxisBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [AthleteMmpMath] and [NavRoutes.workouts] direct workoutId encoding
 * (`REQ-SET-138.2`, `REQ-SET-138.3`, `REQ-SET-138.4`, `TST-SET-138.2`, `ATT-9721`).
 */
class AthleteMmpMathTest {

    @Test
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
    fun navRoutesWorkouts_preservesBackwardsCompatibilityAndEncodesWorkoutId_TST_SET_138_4() {
        assertEquals("workouts", NavRoutes.workouts(pushed = false))
        assertEquals("workouts?pushed=true", NavRoutes.workouts(pushed = true))
        assertEquals("workouts?pushed=true&workoutId=42", NavRoutes.workouts(pushed = true, workoutId = 42L))
        assertEquals("workouts?workoutId=42", NavRoutes.workouts(pushed = false, workoutId = 42L))
        assertEquals("workouts?pushed=true", NavRoutes.workouts(pushed = true, workoutId = -1L))
        assertEquals("workouts?pushed=true", NavRoutes.workouts(pushed = true, workoutId = 0L))
    }
}
