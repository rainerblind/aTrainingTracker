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

package com.atrainingtracker.trainingtracker.ui.aftermath

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pure-JVM unit verification suite for [RadarTrafficSummaryCalculator] (`REQ-RAD-005.2.1`–`.2.3`, `TST-RAD-005.2`).
 */
class RadarTrafficSummaryCalculatorTest {

    private fun sample(
        sec: Long,
        riderSpd: Double = 8.0,
        threats: Int = 0,
        appSpd: Double? = 0.0,
        vehCount: Int = 0,
        passDist: Double? = null,
        largeCount: Int = 0
    ): WorkoutSampleRecord = WorkoutSampleRecord(
        time = "2026-12-15 10:00:%02d".format(sec % 60),
        speedMps = riderSpd,
        radarThreatCount = threats,
        radarApproachSpeedMps = appSpd,
        radarVehicleCount = vehCount,
        radarPassingDistanceM = passDist,
        radarLargeVehicleCount = largeCount
    )

    @Test
    @Tst("TST-RAD-005.2")
    fun testHighThreatPassCountAndPassingClearanceBounds_matchesCriterion5() {
        val calc = RadarTrafficSummaryCalculator(closePassThresholdM = 1.5f)
        var t = 1L

        // (a) 2 slow cars (8 m/s) visible simultaneously for 10 seconds -> 0 high-threat passes
        repeat(10) {
            calc.accept(sample(t++, threats = 2, appSpd = 8.0, vehCount = 0))
        }
        calc.accept(sample(t++, threats = 1, appSpd = 8.0, vehCount = 1))
        calc.accept(sample(t++, threats = 0, appSpd = 8.0, vehCount = 2))

        // (b) 1 fast car (18 m/s) overtaking with 2 clear grace ticks before vehicleCount increments -> 1 high-threat pass
        calc.accept(sample(t++, threats = 1, appSpd = 18.0, vehCount = 2))
        calc.accept(sample(t++, threats = 0, appSpd = 0.0, vehCount = 2))
        calc.accept(sample(t++, threats = 0, appSpd = 0.0, vehCount = 2))
        calc.accept(sample(t++, threats = 0, appSpd = 0.0, vehCount = 3, passDist = 1.4))

        // (c) Stray target at 7.0 m lateral offset (> 4.0 m) -> ignored
        calc.accept(sample(t++, threats = 1, appSpd = 6.0, vehCount = 3, passDist = 7.0))

        val summary = calc.finish(totalDistanceM = 3_000.0, activeTimeSec = 600L)
        assertNotNull(summary)
        summary!!
        assertEquals(3, summary.totalVehicles)
        assertEquals("Two 8 m/s cars + one 18 m/s pass must yield exactly 1 high-threat pass", 1, summary.highThreatPassCount)
        assertEquals("Stray 7.0 m lateral must be ignored in favor of real 1.4 m pass", 1.4, summary.minPassingDistanceM!!, 0.001)
        assertEquals(1, summary.closePassCount)
        assertEquals(18.0, summary.maxApproachSpeedMps, 0.001)
        assertEquals(26.0, summary.maxVehicleSpeedMps, 0.001)
    }

    @Test
    @Tst("TST-RAD-005.2")
    fun testIsolatedSpeedSpikesAtStartMiddleAndEnd_rejectedForBothMaxSpeedAndHighThreatCount() {
        val calc = RadarTrafficSummaryCalculator(closePassThresholdM = 1.5f)
        // Start boundary isolated 40.5 m/s glitch (missing prev neighbor treated as 0.0)
        calc.accept(sample(1L, riderSpd = 8.0, threats = 1, appSpd = 40.5, vehCount = 1))
        calc.accept(sample(2L, riderSpd = 8.0, threats = 1, appSpd = 10.0, vehCount = 1))
        calc.accept(sample(3L, riderSpd = 8.0, threats = 1, appSpd = 10.0, vehCount = 2))
        // Mid-stream isolated 40.5 m/s glitch flanked by < 15.0 m/s
        calc.accept(sample(4L, riderSpd = 8.0, threats = 1, appSpd = 40.5, vehCount = 3))
        calc.accept(sample(5L, riderSpd = 8.0, threats = 0, appSpd = 0.0, vehCount = 3))
        // Implausible > 55 m/s value (64.0 m/s sentinel)
        calc.accept(sample(6L, riderSpd = 8.0, threats = 1, appSpd = 64.0, vehCount = 4))
        // End boundary isolated 40.5 m/s glitch (missing trailing neighbor treated as 0.0)
        calc.accept(sample(7L, riderSpd = 8.0, threats = 1, appSpd = 40.5, vehCount = 5))

        val summary = calc.finish(totalDistanceM = 2_000.0, activeTimeSec = 300L)!!
        assertEquals(10.0, summary.maxApproachSpeedMps, 0.001)
        assertEquals(18.0, summary.maxVehicleSpeedMps, 0.001)
        assertEquals("Isolated boundary/mid-stream spikes must not inflate highThreatPassCount", 0, summary.highThreatPassCount)
        assertNull("No plausible passing distances recorded", summary.minPassingDistanceM)
    }

    @Test
    @Tst("TST-RAD-005.2")
    fun testSustainedFastSupercarAndClearGapReset_handledAccurately() {
        val calc = RadarTrafficSummaryCalculator(closePassThresholdM = 1.5f)
        // Fast car (18 m/s) aborts and road stays clear for 6 seconds (> 4 carry ticks)
        calc.accept(sample(1L, threats = 1, appSpd = 18.0, vehCount = 0))
        for (sec in 2L..7L) calc.accept(sample(sec, threats = 0, appSpd = 0.0, vehCount = 0))
        // Slow car (8 m/s) passes later -> must NOT inherit stale 18 m/s as high-threat
        calc.accept(sample(8L, threats = 1, appSpd = 8.0, vehCount = 1))

        // Genuine sustained 38 m/s supercar across 2 consecutive ticks -> accepted!
        calc.accept(sample(9L, riderSpd = 9.0, threats = 1, appSpd = 38.0, vehCount = 1))
        calc.accept(sample(10L, riderSpd = 9.0, threats = 1, appSpd = 38.0, vehCount = 2))

        val summary = calc.finish(totalDistanceM = 1_000.0, activeTimeSec = 100L)!!
        assertEquals(38.0, summary.maxApproachSpeedMps, 0.001)
        assertEquals(47.0, summary.maxVehicleSpeedMps, 0.001)
        assertEquals(1, summary.highThreatPassCount)
    }

    @Test
    @Tst("TST-RAD-005.2")
    fun testNonRadarWorkoutWithZeroRadarFields_returnsNull() {
        val calc = RadarTrafficSummaryCalculator(closePassThresholdM = 1.5f)
        repeat(5) { idx ->
            calc.accept(
                WorkoutSampleRecord(
                    time = "2026-12-18 17:20:%02d".format(idx),
                    speedMps = 3.2
                )
            )
        }
        assertNull("Workouts without any radar samples must return null", calc.finish(1_500.0, 450L))
    }

    @Test
    @Tst("TST-RAD-005.2")
    fun testZeroOvertakingVehiclesWithTrailingApproachSpeed_returnsFullFiniteSummary() {
        // Mirrors real ride 2026-12-18_172026 ("Zur Post #3"): radar active, 0 overtakes, 6.0 m/s trailing speed
        val calc = RadarTrafficSummaryCalculator(closePassThresholdM = 1.5f)
        calc.accept(sample(1L, riderSpd = 7.0, threats = 0, appSpd = 0.0, vehCount = 0))
        calc.accept(sample(2L, riderSpd = 7.0, threats = 5, appSpd = 6.0, vehCount = 0))
        calc.accept(sample(3L, riderSpd = 7.0, threats = 0, appSpd = 0.0, vehCount = 0))

        val summary = calc.finish(totalDistanceM = 1_680.0, activeTimeSec = 340L)
        assertNotNull("Radar workout with 0 overtaking vehicles must return a summary", summary)
        summary!!
        assertEquals(0, summary.totalVehicles)
        assertEquals(0.0, summary.vehiclesPerKm, 0.0001)
        assertEquals(0.0, summary.vehiclesPerHour, 0.0001)
        assertEquals(6.0, summary.maxApproachSpeedMps, 0.001)
        assertEquals(13.0, summary.maxVehicleSpeedMps, 0.001)
        assertEquals(0, summary.highThreatPassCount)
        assertEquals(0, summary.closePassCount)
        assertNull(summary.minPassingDistanceM)
        assertEquals(0, summary.heavyVehicleCount)
    }

    @Test
    @Tst("TST-RAD-005.2")
    fun testZeroOvertakingVehiclesWithZeroSpeedAndZeroDistance_returnsFiniteZeros() {
        val calc = RadarTrafficSummaryCalculator(closePassThresholdM = 1.5f)
        calc.accept(
            WorkoutSampleRecord(
                time = "2026-12-18 17:20:01",
                speedMps = 6.0,
                radarClosestDistanceM = 45.0
            )
        )
        val summary = calc.finish(totalDistanceM = 0.0, activeTimeSec = 0L)
        assertNotNull("Closest-distance-only radar sample must mark hasRadar=true", summary)
        summary!!
        assertEquals(0, summary.totalVehicles)
        assertEquals(0.0, summary.vehiclesPerKm, 0.0001)
        assertEquals(0.0, summary.vehiclesPerHour, 0.0001)
        assertEquals(0.0, summary.maxApproachSpeedMps, 0.0001)
        assertEquals(0.0, summary.maxVehicleSpeedMps, 0.0001)
        assertNull(summary.minPassingDistanceM)
    }
}
