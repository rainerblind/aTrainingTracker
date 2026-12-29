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

    @Test
    @Tst("TST-FIL-095.3")
    fun testErtsWheelSanitizer_stopsFlatNanPrefixAndConservesSegmentEndBrakingRamp_tstFil095_3() {
        val cM = 2.136

        // 1. Late-appearing d=0.0, v=NaN prefix (2026-12-20_095929 pattern: d[0..5]=NaN, d[6..10]=0.0, v[6..10]=NaN)
        val tsPre = LongArray(11) { it * 1_000L }
        val spdPre = DoubleArray(11) { Double.NaN }
        val distPre = DoubleArray(11) { if (it < 6) Double.NaN else 0.0 }
        val resPre = WheelSpeedFreshnessTracker.sanitizeErtsWheelSpeeds(tsPre, spdPre, distPre, null, null, cM)
        for (k in 0..5) {
            assertTrue("Pre-connect NaN distance i=$k must stay NaN", resPre.sanitizedSpeeds[k].isNaN())
            assertFalse("Pre-connect i=$k must not be marked wheel-stopped", resPre.confirmedStoppedMask[k])
        }
        for (k in 6..10) {
            assertEquals("Flat-NaN standstill must mark i=$k (incl. firstFiniteDistIdx=6) to 0.0", 0.0, resPre.sanitizedSpeeds[k], 1e-9)
            assertTrue("Flat-NaN standstill must set confirmedStoppedMask[$k]", resPre.confirmedStoppedMask[k])
        }

        // 2. Post-pause flat-NaN stop where d = 931.5 m > 0 and terminates at v = 0.0 (anchor marked stopped too!)
        val tsPost = LongArray(5) { it * 1_000L }
        val spdPost = doubleArrayOf(Double.NaN, Double.NaN, Double.NaN, 0.0, 0.0)
        val distPost = DoubleArray(5) { 931.5 }
        val resPost = WheelSpeedFreshnessTracker.sanitizeErtsWheelSpeeds(tsPost, spdPost, distPost, null, null, cM)
        for (k in 0..4) {
            assertEquals("Post-pause flat-NaN anchor k=$k must be zeroed", 0.0, resPost.sanitizedSpeeds[k], 1e-9)
            assertTrue("Post-pause flat-NaN anchor k=$k must set stopped", resPost.confirmedStoppedMask[k])
        }

        // 3. Genuine < 3 s accelerating launch with advancing distance must NOT be marked stopped
        val tsLaunch = LongArray(5) { it * 1_000L }
        val spdLaunch = doubleArrayOf(Double.NaN, Double.NaN, 2.2, 3.8, 5.0)
        val distLaunch = doubleArrayOf(0.0, 0.0, 2.136, 6.408, 10.680)
        val resLaunch = WheelSpeedFreshnessTracker.sanitizeErtsWheelSpeeds(tsLaunch, spdLaunch, distLaunch, null, null, cM)
        assertFalse("Short < 3 s launch prefix before advance must remain non-stopped", resLaunch.confirmedStoppedMask[0])
        assertFalse("Short < 3 s launch prefix before advance must remain non-stopped", resLaunch.confirmedStoppedMask[1])
        assertEquals(2.2, resLaunch.sanitizedSpeeds[2], 1e-9)

        // 4. Segment-end decelerating braking ramp cut off before 0.0 m/s (2026-12-20_095929 i=384..387: 6.37 m -> 4.27 m)
        val tsEnd = LongArray(5) { it * 1_000L }
        val spdEnd = doubleArrayOf(4.27, 4.27, 2.5, 2.1, 1.77) // steady cruise [0..1], braking [2..4]: 2.5+2.1+1.77 = 6.37 m
        val distEnd = doubleArrayOf(100.0, 104.27, 106.405, 108.54, 108.54) // ddActual = 108.54 - 104.27 = 4.27 m
        val resEnd = WheelSpeedFreshnessTracker.sanitizeErtsWheelSpeeds(tsEnd, spdEnd, distEnd, null, null, cM)
        val endRampInteg = resEnd.sanitizedSpeeds[2] + resEnd.sanitizedSpeeds[3] + resEnd.sanitizedSpeeds[4]
        assertEquals("Inclusive segment-end braking ramp must conserve exact 4.27 m", 4.27, endRampInteg, 1e-6)

        // 5. Dual-wheel aggregation: pre-connect Double.NaN, staggered stop (0.000 m inflation), 1-tick NaN drop, dead cruise sensor
        val tsDual = LongArray(12) { it * 1_000L }
        val fSpd = doubleArrayOf(Double.NaN, Double.NaN, 5.0, 5.0, 5.0, 2.136, 0.0, 0.0, 5.0, Double.NaN, 5.0, 5.0)
        val fDist = doubleArrayOf(Double.NaN, Double.NaN, 0.0, 5.0, 10.0, 12.136, 12.136, 12.136, 17.136, Double.NaN, 27.136, 32.136)
        val rSpd = doubleArrayOf(Double.NaN, Double.NaN, 5.0, 5.0, 5.0, 2.136, 2.136, 0.0, 5.0, 5.0, 5.0, 5.0)
        val rDist = doubleArrayOf(Double.NaN, Double.NaN, 0.0, 5.0, 10.0, 10.0, 12.136, 12.136, 17.136, 22.136, 27.136, 32.136)
        val dualAgg = WheelSpeedFreshnessTracker.aggregateErtsWheelSeries(
            tsDual,
            listOf(
                WheelSpeedFreshnessTracker.ErtsWheelSeries(fSpd, fDist),
                WheelSpeedFreshnessTracker.ErtsWheelSeries(rSpd, rDist)
            ),
            null, null, cM
        )
        val aggDist = dualAgg.aggregatedDistancesM!!
        assertTrue("Pre-connect aggDist[0] must stay Double.NaN (never 0.0)", aggDist[0].isNaN())
        assertTrue("Pre-connect aggDist[1] must stay Double.NaN (never 0.0)", aggDist[1].isNaN())
        assertEquals("Staggered dual-wheel stop must telescope to exact 12.136 m (zero +0.5 rev inflation)", 12.136, aggDist[6], 1e-6)
        assertEquals("1-tick NaN drop on Wheel F must bridge cleanly without double-counting", 27.136, aggDist[10], 1e-6)
        assertEquals("Final dual-wheel aggregated distance must equal exact 32.136 m", 32.136, aggDist[11], 1e-6)

        // Single-wheel 1-tick NaN drop (100.0, NaN, 112.0) must recover full +12.0 m
        val tsDrop = LongArray(4) { it * 1_000L }
        val dropAgg = WheelSpeedFreshnessTracker.aggregateErtsWheelSeries(
            tsDrop,
            listOf(
                WheelSpeedFreshnessTracker.ErtsWheelSeries(
                    doubleArrayOf(6.0, Double.NaN, 6.0, 6.0),
                    doubleArrayOf(100.0, Double.NaN, 112.0, 118.0)
                )
            ),
            null, null, cM
        )
        val dropDist = dropAgg.aggregatedDistancesM!!
        assertTrue("1-tick NaN drop stays NaN on dropout tick", dropDist[1].isNaN())
        assertEquals("Single-wheel 1-tick NaN drop must recover exact 112.0 m", 112.0, dropDist[2], 1e-6)
        assertEquals("Subsequent tick must equal 118.0 m", 118.0, dropDist[3], 1e-6)

        // Sustained dead wheel during cruise (>= 4 ticks stopped while sibling cruises) is excluded -> full 1.0x sibling delta
        val tsDead = LongArray(10) { it * 1_000L }
        val deadAgg = WheelSpeedFreshnessTracker.aggregateErtsWheelSeries(
            tsDead,
            listOf(
                WheelSpeedFreshnessTracker.ErtsWheelSeries(
                    DoubleArray(10) { if (it < 2) 5.0 else 0.0 },
                    DoubleArray(10) { if (it < 2) it * 5.0 else 5.0 }
                ),
                WheelSpeedFreshnessTracker.ErtsWheelSeries(
                    DoubleArray(10) { 5.0 },
                    DoubleArray(10) { it * 5.0 }
                )
            ),
            null, null, cM
        )
        val deadDist = deadAgg.aggregatedDistancesM!!
        assertEquals("Sustained dead cruise wheel must be excluded so healthy wheel gives full 45.0 m", 45.0, deadDist[9], 1e-6)
    }

    @Test
    @Tst("TST-FIL-095.3")
    fun testErtsWheelSanitizer_rejectsSingleTickFlatDistanceDipOutlierWhilePreservingBrakingAndDistance_tstFil095_3() {
        val cM = 2.136

        // 1. Reproduce 2026-12-23_144346 row 4143 (40 km/h) & 20 km/h single-tick DECAYED dip (Δd == 0) with steady companion & GNSS
        val ts = LongArray(6) { it * 1_000L }
        val frontSpd = doubleArrayOf(11.10, 11.15, 11.22, 11.10, 5.56, 5.56)
        val frontDist = doubleArrayOf(100.0, 111.15, 122.37, 133.47, 139.03, 144.59)
        val rearSpd = doubleArrayOf(11.00, 11.05, 1.575, 11.10, 1.575, 5.56) // 5.67 km/h glitch at idx=2 (40 km/h) and idx=4 (20 km/h)
        val rearDist = doubleArrayOf(100.0, 111.05, 111.05, 133.25, 133.25, 144.37) // Δd==0 on glitch ticks, catch-up on next tick
        val gnss = doubleArrayOf(11.00, 11.00, 11.02, 11.00, 5.56, 5.56)

        val aggOpenSky = WheelSpeedFreshnessTracker.aggregateErtsWheelSeries(
            ts, listOf(ErtsWheelSeries(frontSpd, frontDist), ErtsWheelSeries(rearSpd, rearDist)), gnss, null, cM
        )
        assertEquals("Row-4143 40 km/h single-tick flat-distance dip must be rejected", 11.22, aggOpenSky.sanitizedSpeeds[2], 1e-6)
        assertFalse(aggOpenSky.confirmedStoppedMask[2])
        // idx=4 is preceded by gnss=11.00 -> 5.56 (< 0.75 * 11.00, GNSS decelerated), so verify clean 20 km/h steady case separately:
        val ts20 = LongArray(4) { it * 1_000L }
        val agg20 = WheelSpeedFreshnessTracker.aggregateErtsWheelSeries(
            ts20,
            listOf(
                ErtsWheelSeries(doubleArrayOf(5.56, 5.56, 5.56, 5.56), doubleArrayOf(0.0, 5.56, 11.12, 16.68)),
                ErtsWheelSeries(doubleArrayOf(5.56, 1.575, 5.56, 5.56), doubleArrayOf(0.0, 0.0, 11.12, 16.68))
            ),
            doubleArrayOf(5.56, 5.56, 5.56, 5.56), null, cM
        )
        assertEquals("20 km/h single-tick flat-distance dip must be rejected", 5.56, agg20.sanitizedSpeeds[1], 1e-6)
        assertFalse(agg20.confirmedStoppedMask[1])
        assertEquals("Hardware catch-up distance must telescope exactly", 16.68, agg20.aggregatedDistancesM!![3], 1e-6)

        // 2. Tunnel / GNSS-less (gnssSpeeds = null and NaN) with steady companion wheel still rejects single-tick dip
        val aggTunnel = WheelSpeedFreshnessTracker.aggregateErtsWheelSeries(
            ts20,
            listOf(
                ErtsWheelSeries(doubleArrayOf(11.1, 11.2, 11.1, 11.1), doubleArrayOf(0.0, 11.2, 22.3, 33.4)),
                ErtsWheelSeries(doubleArrayOf(11.0, 1.575, 11.1, 11.1), doubleArrayOf(0.0, 0.0, 22.1, 33.2))
            ),
            doubleArrayOf(Double.NaN, Double.NaN, Double.NaN, Double.NaN), null, cM
        )
        assertEquals("GNSS-less tunnel single-tick dip must be rejected by steady companion", 11.2, aggTunnel.sanitizedSpeeds[1], 1e-6)
        assertEquals("Tunnel hardware distance must telescope to mean 33.3 m", 33.3, aggTunnel.aggregatedDistancesM!![3], 1e-6)

        // 3. Anti-false-positive guards:
        // (a) GNSS-corroborated braking (GNSS also drops > 50%) MUST NOT reject rear dip
        val aggGnssBrake = WheelSpeedFreshnessTracker.aggregateErtsWheelSeries(
            ts20,
            listOf(
                ErtsWheelSeries(doubleArrayOf(11.0, 11.0, 11.0, 11.0), doubleArrayOf(0.0, 11.0, 22.0, 33.0)),
                ErtsWheelSeries(doubleArrayOf(11.0, 2.0, 11.0, 11.0), doubleArrayOf(0.0, 0.0, 22.0, 33.0))
            ),
            doubleArrayOf(11.0, 2.5, 11.0, 11.0), null, cM
        )
        assertEquals("GNSS-corroborated braking must NOT be rejected", 6.5, aggGnssBrake.sanitizedSpeeds[1], 1e-6)

        // (b) Advancing wheel distance (Δd > 0) on dipped tick MUST NOT reject
        val aggAdvDist = WheelSpeedFreshnessTracker.aggregateErtsWheelSeries(
            ts20,
            listOf(
                ErtsWheelSeries(doubleArrayOf(11.0, 11.0, 11.0, 11.0), doubleArrayOf(0.0, 11.0, 22.0, 33.0)),
                ErtsWheelSeries(doubleArrayOf(11.0, 2.0, 11.0, 11.0), doubleArrayOf(0.0, 2.136, 13.136, 24.136))
            ),
            doubleArrayOf(11.0, 11.0, 11.0, 11.0), null, cM
        )
        assertEquals("Advancing-distance speed change must NOT be rejected", 6.5, aggAdvDist.sanitizedSpeeds[1], 1e-6)

        // (c) Multi-tick slowdown (2 consecutive low ticks) MUST NOT reject
        val aggMultiTick = WheelSpeedFreshnessTracker.aggregateErtsWheelSeries(
            ts20,
            listOf(
                ErtsWheelSeries(doubleArrayOf(11.0, 11.0, 11.0, 11.0), doubleArrayOf(0.0, 11.0, 22.0, 33.0)),
                ErtsWheelSeries(doubleArrayOf(11.0, 2.0, 2.0, 11.0), doubleArrayOf(0.0, 0.0, 0.0, 11.0))
            ),
            doubleArrayOf(11.0, 11.0, 11.0, 11.0), null, cM
        )
        assertEquals("Multi-tick slowdown idx=1 must NOT be rejected", 6.5, aggMultiTick.sanitizedSpeeds[1], 1e-6)
        assertTrue("Multi-tick slowdown idx=2 must NOT be rejected as 1-tick dip", aggMultiTick.sanitizedSpeeds[2] < 11.0)

        // (d) Pause boundary tick & simultaneous dual-wheel drop MUST NOT reject
        val aggPause = WheelSpeedFreshnessTracker.aggregateErtsWheelSeries(
            ts20,
            listOf(
                ErtsWheelSeries(doubleArrayOf(11.0, 11.0, 11.0, 11.0), doubleArrayOf(0.0, 11.0, 22.0, 33.0)),
                ErtsWheelSeries(doubleArrayOf(11.0, 2.0, 11.0, 11.0), doubleArrayOf(0.0, 0.0, 22.0, 33.0))
            ),
            doubleArrayOf(11.0, 11.0, 11.0, 11.0), booleanArrayOf(false, true, false, false), cM
        )
        assertEquals("Pause-boundary tick must NOT be rejected", 6.5, aggPause.sanitizedSpeeds[1], 1e-6)

        val aggBothDrop = WheelSpeedFreshnessTracker.aggregateErtsWheelSeries(
            ts20,
            listOf(
                ErtsWheelSeries(doubleArrayOf(11.0, 2.0, 11.0, 11.0), doubleArrayOf(0.0, 0.0, 22.0, 33.0)),
                ErtsWheelSeries(doubleArrayOf(11.0, 2.0, 11.0, 11.0), doubleArrayOf(0.0, 0.0, 22.0, 33.0))
            ),
            doubleArrayOf(11.0, 11.0, 11.0, 11.0), null, cM
        )
        assertEquals("Simultaneous dual-wheel drop must NOT be rejected", 2.0, aggBothDrop.sanitizedSpeeds[1], 1e-6)
    }
}
