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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.banalservice.odometry

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [FootPodSpeedFreshnessTracker] (`REQ-FIL-086.1`, `REQ-FIL-086.4`,
 * `TST-FIL-086.1`, `TST-FIL-086.4`, `ATT-10478`).
 */
class FootPodSpeedFreshnessTrackerTest {

    @Tst("TST-FIL-086.1")
    @Test
    fun testGradeVarianceSpikeGuardAndStandstillConfirmation() {
        // C^0 continuous grade-scaled variance: 0.08 flat (0..4%), 0.24 at 12%, 0.36 at >= 15%, 0.08 NaN
        assertEquals(0.08, FootPodSpeedFreshnessTracker.computeGradeAdjustedVariance(0.0), 1e-9)
        assertEquals(0.08, FootPodSpeedFreshnessTracker.computeGradeAdjustedVariance(0.04), 1e-9)
        assertEquals(0.08, FootPodSpeedFreshnessTracker.computeGradeAdjustedVariance(-0.04), 1e-9)
        assertEquals(0.24, FootPodSpeedFreshnessTracker.computeGradeAdjustedVariance(0.12), 1e-9)
        assertEquals(0.24, FootPodSpeedFreshnessTracker.computeGradeAdjustedVariance(-0.12), 1e-9)
        assertEquals(0.36, FootPodSpeedFreshnessTracker.computeGradeAdjustedVariance(0.15), 1e-9)
        assertEquals(0.36, FootPodSpeedFreshnessTracker.computeGradeAdjustedVariance(0.25), 1e-9)
        assertEquals(0.08, FootPodSpeedFreshnessTracker.computeGradeAdjustedVariance(Double.NaN), 1e-9)

        val tracker = FootPodSpeedFreshnessTracker()
        // Reject non-finite, negative, and > 12.0 m/s
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.IGNORE, tracker.recordSpeed(1L, Double.NaN, 1_000L).action)
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.IGNORE, tracker.recordSpeed(1L, -0.5, 1_000L).action)
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.IGNORE, tracker.recordSpeed(1L, 12.5, 1_000L).action)

        // Accept steady 3.0 m/s, reject isolated 1-tick spike (7.5 m/s), accept corroborated 2nd tick
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.ACCEPT, tracker.recordSpeed(1L, 3.0, 1_000L).action)
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.IGNORE, tracker.recordSpeed(1L, 7.5, 2_000L).action)
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.ACCEPT, tracker.recordSpeed(1L, 7.2, 3_000L).action)

        // Immediate standstill confirmation when speed <= 0.05 & cadence <= 0 (or absent)
        tracker.recordCadence(1L, 170.0, 3_500L)
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.ACCEPT, tracker.recordSpeed(1L, 0.0, 4_000L).action)
        tracker.recordCadence(1L, 0.0, 4_500L)
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.CONFIRMED_STOP, tracker.recordSpeed(1L, 0.0, 5_000L).action)
        val stopState = tracker.evaluateAt(5_500L)
        assertFalse(stopState.isAnyFootPodFreshlyMoving)
        assertTrue(stopState.isFootPodConfirmedStationary)
    }

    @Tst("TST-FIL-086.4")
    @Test
    fun testDisconnectTimeoutDistanceArmedFlatStallAndGnssImuZeroVeto() {
        val tracker = FootPodSpeedFreshnessTracker()

        // R5: BLE pod WITHOUT distance telemetry must NEVER false-stall even after 10 s at constant speed
        for (sec in 0..10) {
            val dec = tracker.recordSpeed(10L, 3.0, 1_000L + sec * 1_000L)
            assertEquals("Speed-only BLE pod must stay ACCEPT at t=${sec}s", FootPodSpeedFreshnessTracker.SpeedAction.ACCEPT, dec.action)
        }
        assertTrue(tracker.evaluateAt(11_500L).isAnyFootPodFreshlyMoving)

        // Silent > 5,000 ms timeout expires slot cleanly
        assertFalse(tracker.evaluateAt(17_000L).hasActiveFreshFootPod)

        // Pod WITH distance telemetry arms > 3,500 ms flat-distance stall guard
        tracker.recordDistance(20L, 100.0, 20_000L)
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.ACCEPT, tracker.recordSpeed(20L, 3.0, 20_000L).action)
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.ACCEPT, tracker.recordSpeed(20L, 3.0, 23_000L).action)
        // At 24,000 ms (> 3,500 ms flat distance), under GNSS+IMU running -> STALE_FLAT_DISTANCE + isZeroVetoed
        val staleRunning = tracker.recordSpeed(20L, 3.0, 24_000L, gnssImuCorroboratedMoving = true)
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.STALE_FLAT_DISTANCE, staleRunning.action)
        val vetoedState = tracker.evaluateAt(24_100L, gnssImuCorroboratedMoving = true)
        assertFalse(vetoedState.isAnyFootPodFreshlyMoving)
        assertTrue(vetoedState.isZeroVetoed)

        // Faulty 0.0 speed immediately after valid 3.0 m/s while GNSS+IMU corroborate running -> FAULT_VETO
        tracker.reset()
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.ACCEPT, tracker.recordSpeed(30L, 3.0, 30_000L).action)
        val zeroFault = tracker.recordSpeed(30L, 0.0, 31_000L, gnssImuCorroboratedMoving = true)
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.FAULT_VETO, zeroFault.action)
        val afterFault = tracker.evaluateAt(31_500L, gnssImuCorroboratedMoving = true)
        assertFalse("Faulted pod must no longer report moving", afterFault.isAnyFootPodFreshlyMoving)
        assertFalse("Faulted pod must not confirm stationary while GNSS+IMU running", afterFault.isFootPodConfirmedStationary)
        assertTrue("Faulted pod must report isZeroVetoed=true", afterFault.isZeroVetoed)

        // Immediate disconnect clears slot
        tracker.removeSensor(30L)
        assertFalse(tracker.evaluateAt(31_600L).hasActiveFreshFootPod)

        // Non-causal ERTS sanitizer: gates 1-tick spike, flat-distance stall, and zero-while-moving fault
        val ts = LongArray(10) { 1_000L + it * 1_000L }
        val spds = doubleArrayOf(3.0, 3.0, 9.5, 3.0, 0.0, 3.0, 3.0, 3.0, 3.0, 3.0)
        val dists = doubleArrayOf(0.0, 3.0, 6.0, 9.0, 12.0, 12.0, 12.0, 12.0, 12.0, 12.0)
        val gnss = doubleArrayOf(3.0, 3.0, 3.0, 3.0, 3.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        val san = FootPodSpeedFreshnessTracker.sanitizeErtsFootPodSeries(ts, spds, dists, null, gnss)
        assertTrue("Isolated 1-tick spike at idx 2 must be NaN", san.sanitizedSpeeds[2].isNaN())
        assertTrue("Zero while GNSS=3.0 m/s at idx 4 must be vetoed to NaN", san.sanitizedSpeeds[4].isNaN())
        assertFalse("Vetoed zero at idx 4 must not confirm stopped", san.confirmedStoppedMask[4])
        assertEquals("Flat-distance stall > 3.5s while GNSS=0 at idx 8 must clamp to 0.0", 0.0, san.sanitizedSpeeds[8], 1e-9)
        assertTrue("Flat-distance stall at idx 8 must confirm stopped", san.confirmedStoppedMask[8])
    }
}
