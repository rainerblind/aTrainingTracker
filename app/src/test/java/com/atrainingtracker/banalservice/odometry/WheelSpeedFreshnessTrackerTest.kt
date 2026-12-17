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

import com.atrainingtracker.banalservice.odometry.WheelSpeedFreshnessTracker.ErtsWheelSeries
import com.atrainingtracker.banalservice.odometry.WheelSpeedFreshnessTracker.SpeedAction
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM verification suite for [WheelSpeedFreshnessTracker] and [ErtsWheelSpeedSanitizer]
 * (`REQ-FIL-070.1`, `REQ-FIL-070.3`, `TST-FIL-070.1`, `ATT-9955`).
 */
class WheelSpeedFreshnessTrackerTest {

    @Test
    @Tst("TST-FIL-070.1")
    fun testStaleThresholdClamping_antDualFeedIsolation_bleChangedSpeed_andNegativeSkew_tstFil070_1() {
        // Clamped [1.15, 5.0] s threshold + non-finite / <= 0.05 guard
        assertEquals(1.15, WheelSpeedFreshnessTracker.staleThresholdSec(Double.NaN), 1e-9)
        assertEquals(1.15, WheelSpeedFreshnessTracker.staleThresholdSec(0.0), 1e-9)
        assertEquals(1.15, WheelSpeedFreshnessTracker.staleThresholdSec(0.05), 1e-9)
        assertEquals(5.0, WheelSpeedFreshnessTracker.staleThresholdSec(0.06, 2.105), 1e-9)
        assertEquals(1.5 * 2.105 / 0.8, WheelSpeedFreshnessTracker.staleThresholdSec(0.8, 2.105), 1e-6)
        assertEquals(1.5 * 2.105 / 1.5, WheelSpeedFreshnessTracker.staleThresholdSec(1.5, 2.105), 1e-6)
        assertEquals(1.15, WheelSpeedFreshnessTracker.staleThresholdSec(3.3, 2.105), 1e-9)

        val tracker = WheelSpeedFreshnessTracker()
        // Non-finite & negative inputs ignored safely
        assertEquals(SpeedAction.IGNORE, tracker.recordSpeed(1L, Double.NaN, 1_000L).action)
        assertEquals(SpeedAction.IGNORE, tracker.recordSpeed(1L, -2.0, 1_000L).action)
        tracker.recordDistance(1L, Double.NaN, 1_000L)
        tracker.recordDistance(1L, -5.0, 1_000L)

        // ANT+ dual-feed separation: distance & revolutions tracked independently without cross-ping-pong
        tracker.recordDistance(1L, 100.0, 10_000L)
        tracker.recordRevolutions(1L, 0.0, 48.0, 10_000L)
        assertEquals(SpeedAction.ACCEPT, tracker.recordSpeed(1L, 3.3, 10_000L).action)
        // Repeated ANT+ 4-Hz flat distance + flat revolutions + identical held 3.3 m/s -> rejected after 1.15 s!
        for (dt in listOf(250L, 500L, 750L, 1_000L)) {
            tracker.recordDistance(1L, 100.0, 10_000L + dt)
            tracker.recordRevolutions(1L, 0.0, 48.0, 10_000L + dt)
            assertEquals(SpeedAction.ACCEPT, tracker.recordSpeed(1L, 3.3, 10_000L + dt).action)
        }
        tracker.recordDistance(1L, 100.0, 11_500L)
        tracker.recordRevolutions(1L, 0.0, 48.0, 11_500L)
        val staleDec = tracker.recordSpeed(1L, 3.3, 11_500L)
        assertEquals(SpeedAction.STALE_UPPER_BOUND, staleDec.action)
        assertEquals(2.105 / 1.5, staleDec.effectiveSpeedMps, 1e-6)
        assertTrue("First stale transition must emit one-shot classifier zero", staleDec.notifyClassifierZero)

        // Repeated flat-distance ANT+ packet keeps slot alive (lastPacketTimestampMs updated) and decays to 0.0 <= 0.50 m/s
        tracker.recordDistance(1L, 100.0, 14_500L)
        val zeroDec = tracker.recordSpeed(1L, 3.3, 14_500L)
        assertEquals(SpeedAction.STALE_UPPER_BOUND, zeroDec.action)
        assertEquals(0.0, zeroDec.effectiveSpeedMps, 1e-9)
        assertFalse("One-shot classifier zero must not spam", zeroDec.notifyClassifierZero)

        // BLE speed-before-distance ordering: genuine speed change during sharp braking treated fresh
        val changedDec = tracker.recordSpeed(1L, 1.8, 15_000L)
        assertEquals(SpeedAction.ACCEPT, changedDec.action)
        assertEquals(1.8, changedDec.effectiveSpeedMps, 1e-9)

        // Negative HAL clock skew (-1.5 s within 5.0 s) preserves fresh moving state (TST-FIL-023.1)
        val skewedState = tracker.evaluateAt(13_500L)
        assertTrue(skewedState.isAnyWheelFreshlyMoving)
        assertFalse(skewedState.hasStaleHeldWheel)

        // Steep climb 0.8 m/s stays 100% fresh up to 3.94 s between revolutions
        tracker.reset()
        tracker.recordDistance(1L, 200.0, 20_000L)
        assertEquals(SpeedAction.ACCEPT, tracker.recordSpeed(1L, 0.8, 20_000L).action)
        val climbState = tracker.evaluateAt(23_500L)
        assertTrue("0.8 m/s climb at 3.5 s gap must remain fresh", climbState.isAnyWheelFreshlyMoving)
        assertFalse(climbState.hasStaleHeldWheel)
    }

    @Test
    @Tst("TST-FIL-070.1")
    fun testDualWheelDropoutImmunity_silentDeadSensorExpiry_andIdempotentRemoveSensor_tstFil070_1() {
        val tracker = WheelSpeedFreshnessTracker()
        val frontId = 101L
        val rearId = 202L

        // Both wheels rolling with distinct cumulative distances
        tracker.recordDistance(frontId, 500.0, 10_000L)
        tracker.recordSpeed(frontId, 5.0, 10_000L)
        tracker.recordDistance(rearId, 498.0, 10_000L)
        tracker.recordSpeed(rearId, 5.0, 10_000L)

        // Front sensor dies / goes silent while Rear continues rolling smoothly at 5.0 m/s
        tracker.recordDistance(rearId, 505.0, 11_000L)
        tracker.recordSpeed(rearId, 5.0, 11_000L)
        tracker.recordDistance(rearId, 510.0, 12_000L)
        tracker.recordSpeed(rearId, 5.0, 12_000L)

        // Evaluate at t=12_500L: Front is stale (2.5 s) but Rear is fresh (0.5 s) -> Front MUST NOT cap Rear!
        val dualState = tracker.evaluateAt(12_500L)
        assertTrue(dualState.isAnyWheelFreshlyMoving)
        assertFalse(dualState.hasStaleHeldWheel)
        assertFalse(dualState.isWheelConfirmedStationary)
        assertTrue(dualState.physicalUpperBoundSpeedMps.isNaN())
        assertFalse(dualState.shouldNotifyClassifierZero)

        // Late stale held packet then zero packet from dead Front must both be IGNORED while Rear is fresh
        assertEquals(SpeedAction.IGNORE, tracker.recordSpeed(frontId, 5.0, 12_600L).action)
        assertEquals(SpeedAction.IGNORE, tracker.recordSpeed(frontId, 0.0, 12_700L).action)

        // Now remove Rear idempotently (calling twice mirrors SPEED_mps + DISTANCE_m unregisterSensor sequence)
        tracker.removeSensor(rearId)
        tracker.removeSensor(rearId)
        // Front was explicitly zeroed at 12_600L, silent past 5 s at 18_000L -> slot expires cleanly!
        val expiredState = tracker.evaluateAt(18_000L)
        assertFalse(expiredState.isAnyWheelFreshlyMoving)
        assertFalse(expiredState.hasStaleHeldWheel)
        assertFalse("Silent dead sensor past 5 s must expire so GNSS takes over", expiredState.isWheelConfirmedStationary)
        assertTrue(expiredState.physicalUpperBoundSpeedMps.isNaN())
    }

    @Test
    @Tst("TST-FIL-070.3")
    fun testErtsSanitizer_stopTailZeroed_movingSegmentEndPreserved_andDualWheelAggregation_tstFil070_3() {
        // 0..2 moving, 3..5 flat-distance held 3.3 m/s ending in 0.0 at 6; 7..9 moving segment ending while rolling
        val ts = LongArray(10) { it * 1_000L }
        val pause = BooleanArray(10) { it == 7 }
        val wSpeed = doubleArrayOf(4.0, 3.5, 3.3, 3.3, 3.3, 3.3, 0.0, 2.0, 1.8, 1.8)
        val wDist = doubleArrayOf(10.0, 14.0, 17.5, 17.5, 17.5, 17.5, 17.5, 20.0, 22.1, 22.1)
        val gnss = doubleArrayOf(4.0, 3.5, 0.3, 0.06, 0.05, 0.04, 0.0, 2.0, 1.8, 1.8)

        val res = WheelSpeedFreshnessTracker.sanitizeErtsWheelSpeeds(ts, wSpeed, wDist, gnss, pause)
        assertEquals(3.3, res.sanitizedSpeeds[2], 1e-9)
        for (k in 3..5) {
            assertEquals("Flat-distance stop tail must be zeroed at idx=$k", 0.0, res.sanitizedSpeeds[k], 1e-9)
            assertTrue("Flat-distance stop tail must confirm stopped at idx=$k", res.confirmedStoppedMask[k])
        }
        // Final moving sample at idx=9 (1 s flat < 1.75 s threshold AND gnss=1.8 > 0.60) MUST NOT be falsely zeroed
        assertEquals(1.8, res.sanitizedSpeeds[9], 1e-9)
        assertFalse(res.confirmedStoppedMask[9])

        // Multi-wheel aggregation: healthy Rear overrides stopped/dead Front
        val frontSeries = ErtsWheelSeries(doubleArrayOf(4.0, 0.0, 0.0), doubleArrayOf(10.0, 10.0, 10.0))
        val rearSeries = ErtsWheelSeries(doubleArrayOf(4.2, 4.0, 0.0), doubleArrayOf(10.0, 14.0, 14.0))
        val agg = WheelSpeedFreshnessTracker.aggregateErtsWheelSeries(
            longArrayOf(0L, 1_000L, 2_000L), listOf(frontSeries, rearSeries), doubleArrayOf(4.1, 4.0, 0.0)
        )
        assertEquals(4.1, agg.sanitizedSpeeds[0], 1e-9)
        assertEquals(4.0, agg.sanitizedSpeeds[1], 1e-9)
        assertFalse(agg.confirmedStoppedMask[1])
        assertEquals(0.0, agg.sanitizedSpeeds[2], 1e-9)
        assertTrue(agg.confirmedStoppedMask[2])
    }

    @Test
    @Tst("TST-STB-050.3")
    fun evaluateAt_reportsMaxFreshWheelSpeedAcrossMovingSlotsAndZeroWhenStationary() {
        val tracker = WheelSpeedFreshnessTracker()
        assertEquals(0.0, tracker.evaluateAt(1_000L).maxFreshWheelSpeedMps, 1e-9)

        // Two active wheels: front at 1.76 m/s, rear at 1.81 m/s -> reports max 1.81 m/s
        tracker.recordSpeed(101L, 1.76, 2_000L)
        tracker.recordSpeed(202L, 1.81, 2_100L)
        val moving = tracker.evaluateAt(2_500L)
        assertTrue(moving.isAnyWheelFreshlyMoving)
        assertEquals(1.81, moving.maxFreshWheelSpeedMps, 1e-9)

        // Both wheels stop -> maxFreshWheelSpeedMps drops to 0.0
        tracker.recordSpeed(101L, 0.0, 3_000L)
        tracker.recordSpeed(202L, 0.0, 3_000L)
        val stopped = tracker.evaluateAt(3_100L)
        assertFalse(stopped.isAnyWheelFreshlyMoving)
        assertEquals(0.0, stopped.maxFreshWheelSpeedMps, 1e-9)
    }

    @Test
    @Tst("TST-FIL-091.1")
    fun testBrakingUpperBound_gnssCorroboratedFreeze_staggeredDualWheel_andDropoutClimbPreservation_tstFil091_1() {
        val cM = 2.136
        // 1. computeBrakingUpperBoundSpeed formula: min(C/t, max(0, 2C/t - v_held)) snapped at <= 0.50 m/s
        assertEquals(0.0, WheelSpeedFreshnessTracker.computeBrakingUpperBoundSpeed(Double.NaN, 3.0, cM), 1e-9)
        assertEquals(0.0, WheelSpeedFreshnessTracker.computeBrakingUpperBoundSpeed(0.0, 3.0, cM), 1e-9)
        assertEquals(0.0, WheelSpeedFreshnessTracker.computeBrakingUpperBoundSpeed(-1.0, 3.0, cM), 1e-9)
        assertEquals(0.0, WheelSpeedFreshnessTracker.computeBrakingUpperBoundSpeed(1.0, 3.0, 0.0), 1e-9)
        assertEquals(0.0, WheelSpeedFreshnessTracker.computeBrakingUpperBoundSpeed(1.0, 3.0, Double.NaN), 1e-9)
        assertEquals(
            "Hard braking from 4.0 m/s over 1.0 s (2C/t - v = 0.272 <= 0.50) must snap to 0.0",
            0.0,
            WheelSpeedFreshnessTracker.computeBrakingUpperBoundSpeed(1.0, 4.0, cM),
            1e-9
        )
        assertEquals(
            "Moderate braking from 2.5 m/s over 1.0 s must match 2C/t - v",
            2.0 * cM / 1.0 - 2.5,
            WheelSpeedFreshnessTracker.computeBrakingUpperBoundSpeed(1.0, 2.5, cM),
            1e-9
        )
        assertEquals(
            "Low held speed 0.5 m/s over 1.0 s must cap at C/t",
            cM / 1.0,
            WheelSpeedFreshnessTracker.computeBrakingUpperBoundSpeed(1.0, 0.5, cM),
            1e-9
        )
        assertEquals(
            "Non-finite held speed falls back to 0.0 held -> C/t",
            cM / 1.0,
            WheelSpeedFreshnessTracker.computeBrakingUpperBoundSpeed(1.0, Double.NaN, cM),
            1e-9
        )

        // 2. Live GNSS-corroborated braking freeze at elapsed = 1.0 s (below 1.15 s GNSS-blind floor!)
        val tracker = WheelSpeedFreshnessTracker()
        tracker.recordDistance(101L, 935.57, 10_000L)
        assertEquals(SpeedAction.ACCEPT, tracker.recordSpeed(101L, 2.53, 10_000L, cM, 2.50).action)

        // Without GNSS (tunnel / Double.NaN): 1.0 s stays fresh per TST-FIL-070.1
        val tunnel1s = tracker.evaluateAt(11_000L, cM, Double.NaN)
        assertTrue(tunnel1s.isAnyWheelFreshlyMoving)
        assertFalse(tunnel1s.hasStaleHeldWheel)
        assertFalse(tunnel1s.hasAnyBrakingFrozenWheel)

        // With corroborating GNSS drop (1.29 m/s < 2.53 - 0.25 && <= 0.82 * 2.53): braking-frozen at 1.0 s!
        val brake1s = tracker.evaluateAt(11_000L, cM, 1.29)
        assertFalse(brake1s.isAnyWheelFreshlyMoving)
        assertTrue(brake1s.hasStaleHeldWheel)
        assertTrue(brake1s.hasAnyBrakingFrozenWheel)
        assertTrue(brake1s.isWheelConfirmedStationary)
        val expectedBound = minOf(WheelSpeedFreshnessTracker.computeBrakingUpperBoundSpeed(1.0, 2.53, cM), 1.29)
        assertEquals(expectedBound, brake1s.physicalUpperBoundSpeedMps, 1e-9)

        // recordSpeed with flat distance and corroborating GNSS returns STALE_UPPER_BOUND immediately
        tracker.recordDistance(101L, 935.57, 11_000L)
        val brakeDec = tracker.recordSpeed(101L, 2.53, 11_000L, cM, 1.29)
        assertEquals(SpeedAction.STALE_UPPER_BOUND, brakeDec.action)
        assertEquals(expectedBound, brakeDec.effectiveSpeedMps, 1e-9)

        // 3. Staggered dual-wheel freeze (rows 166 / 218): Rear frozen >= 1.0 s while Front fresh < 1.0 s
        tracker.reset()
        tracker.recordDistance(101L, 933.43, 20_000L)
        tracker.recordSpeed(101L, 3.79, 20_000L, cM, 2.14)
        tracker.recordDistance(202L, 937.70, 20_000L)
        tracker.recordSpeed(202L, 3.64, 20_000L, cM, 2.14)
        // 1 s later: Front advances to 935.57 (2.53 m/s), Rear stays frozen at 937.70 (3.64 m/s), GNSS = 2.14 m/s
        tracker.recordDistance(101L, 935.57, 21_000L)
        tracker.recordSpeed(101L, 2.53, 21_000L, cM, 2.14)
        tracker.recordDistance(202L, 937.70, 21_000L)
        val staggered = tracker.evaluateAt(21_000L, cM, 2.14)
        assertTrue("Front wheel is still fresh at 21_000L", staggered.isAnyWheelFreshlyMoving)
        assertEquals(2.53, staggered.maxFreshWheelSpeedMps, 1e-9)
        assertTrue("Rear braking-freeze must be visible via hasAnyBrakingFrozenWheel", staggered.hasAnyBrakingFrozenWheel)

        // 4. Single-wheel dropout preservation: Front dies (5.0 m/s flat), Rear healthy (5.0 m/s), GNSS = 5.0 m/s
        tracker.reset()
        tracker.recordDistance(101L, 500.0, 30_000L)
        tracker.recordSpeed(101L, 5.0, 30_000L, cM, 5.0)
        tracker.recordDistance(202L, 500.0, 30_000L)
        tracker.recordSpeed(202L, 5.0, 30_000L, cM, 5.0)
        tracker.recordDistance(202L, 505.0, 31_000L)
        tracker.recordSpeed(202L, 5.0, 31_000L, cM, 5.0)
        val dropout = tracker.evaluateAt(31_500L, cM, 5.0)
        assertTrue(dropout.isAnyWheelFreshlyMoving)
        assertFalse(dropout.hasStaleHeldWheel)
        assertFalse("Healthy GNSS matching sibling wheel must not flag braking freeze", dropout.hasAnyBrakingFrozenWheel)

        // 5. Slow 0.8 m/s climb with matching GNSS = 0.8 m/s remains fresh at 3.5 s
        tracker.reset()
        tracker.recordDistance(101L, 200.0, 40_000L)
        tracker.recordSpeed(101L, 0.8, 40_000L, cM, 0.8)
        val climb = tracker.evaluateAt(43_500L, cM, 0.8)
        assertTrue("0.8 m/s climb at 3.5 s with matching GNSS must stay fresh", climb.isAnyWheelFreshlyMoving)
        assertFalse(climb.hasStaleHeldWheel)
        assertFalse(climb.hasAnyBrakingFrozenWheel)
    }

    @Test
    @Tst("TST-FIL-091.3")
    fun testErtsSanitizer_wholeRunAtEndZeroing_andGnssIndependentPreStopBrakingRampConservation_tstFil091_3() {
        val cM = 2.136
        // Part A: Whole-run atEnd zeroing (Stop 2 pattern: flat run [3..6] ending at segment end; k=3 elapsed=1.0 s)
        val ts = LongArray(7) { it * 1_000L }
        val wSpd = doubleArrayOf(5.0, 4.0, 3.27, 3.27, 3.27, 3.27, 3.27)
        val wDist = doubleArrayOf(100.0, 102.136, 104.272, 104.272, 104.272, 104.272, 104.272)
        val gnss = doubleArrayOf(5.0, 3.5, 2.52, 1.02, 1.02, 0.45, 0.55)
        val res = WheelSpeedFreshnessTracker.sanitizeErtsWheelSpeeds(ts, wSpd, wDist, gnss, null, cM)
        for (k in 3..6) {
            assertEquals("Whole-run atEnd flat plateau must zero k=$k (incl. k=3)", 0.0, res.sanitizedSpeeds[k], 1e-9)
            assertTrue("Whole-run atEnd flat plateau must set stopped[$k]", res.confirmedStoppedMask[k])
        }
        // Pass 2 pre-stop braking ramp [1..2]: actual dd = 104.272 - 100.0 = 4.272 vs integ = 4.0 + 3.27 = 7.27
        val rampInteg = res.sanitizedSpeeds[1] + res.sanitizedSpeeds[2]
        assertEquals("Pass 2 must conserve exact wheel distance 4.272 m over braking ramp", 4.272, rampInteg, 1e-6)

        // Part B: 100% GNSS-independent Pass 2 braking-ramp conservation (tunnel gnssSpeeds = null)
        val tsTunnel = LongArray(8) { it * 1_000L }
        val wSpdTunnel = doubleArrayOf(6.0, 5.2, 4.3, 3.3, 2.4, 2.4, 2.4, 0.0)
        val wDistTunnel = doubleArrayOf(10.0, 14.272, 16.408, 18.544, 20.680, 20.680, 20.680, 20.680)
        val resTunnel = WheelSpeedFreshnessTracker.sanitizeErtsWheelSpeeds(tsTunnel, wSpdTunnel, wDistTunnel, null, null, cM)
        assertEquals(0.0, resTunnel.sanitizedSpeeds[5], 1e-9)
        assertEquals(0.0, resTunnel.sanitizedSpeeds[6], 1e-9)
        val tunnelRampInteg = (1..4).sumOf { resTunnel.sanitizedSpeeds[it] }
        assertEquals("GNSS-less tunnel braking ramp must conserve exact 10.680 m wheel distance", 10.680, tunnelRampInteg, 1e-6)

        // Part C: Steady pedaling without stop has 0.00% drift (Pass 2 does not trigger)
        val nSteady = 60
        val tsSteady = LongArray(nSteady) { it * 1_000L }
        val wSpdSteady = DoubleArray(nSteady) { 5.0 }
        val wDistSteady = DoubleArray(nSteady) { it * 5.0 }
        val resSteady = WheelSpeedFreshnessTracker.sanitizeErtsWheelSpeeds(tsSteady, wSpdSteady, wDistSteady, null, null, cM)
        for (i in 0 until nSteady) {
            assertEquals("Steady pedaling must remain bit-exact at i=$i", 5.0, resSteady.sanitizedSpeeds[i], 1e-9)
            assertFalse(resSteady.confirmedStoppedMask[i])
        }
    }
}
