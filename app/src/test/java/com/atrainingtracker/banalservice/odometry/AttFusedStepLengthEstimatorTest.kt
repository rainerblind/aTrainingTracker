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

package com.atrainingtracker.banalservice.odometry

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pure-JVM unit tests for [AttFusedStepLengthEstimator] (`REQ-FIL-075.1`, `TST-FIL-075.1`, `ATT-10011`).
 */
class AttFusedStepLengthEstimatorTest {

    @Test
    @Tst("TST-FIL-075.1")
    fun testExactStridesPerMinMathAndCausalThreeSampleSmoothing_tstFil075_1() {
        val estimator = AttFusedStepLengthEstimator()
        // 2.15 m/s at 83.5 strides/min (= 167.0 steps/min = 2.78333 steps/s) -> 0.772455 m
        val e1 = estimator.evaluate(BSportType.RUN, false, 2.15, 83.5, 7.91)
        val sl1 = requireNotNull(e1.stepLengthM)
        assertEquals(0.772455, sl1, 1e-4)
        assertEquals(7.91 / sl1, requireNotNull(e1.verticalRatioPct), 1e-4)

        // Second tick: 2.50 m/s at 85.0 strides/min (= 170 spm) -> raw 0.882353 m; 2-sample mean
        val raw2 = 2.50 / (170.0 / 60.0)
        val e2 = estimator.evaluate(BSportType.RUN, false, 2.50, 85.0, 8.20)
        val expected2 = (0.7724550898203593 + raw2) / 2.0
        assertEquals(expected2, e2.stepLengthM!!, 1e-4)
        assertEquals(8.20 / expected2, e2.verticalRatioPct!!, 1e-4)

        // Third tick: 3.00 m/s at 90.0 strides/min (= 180 spm = 3.0 steps/s) -> raw 1.000 m; 3-sample mean
        val e3 = estimator.evaluate(BSportType.RUN, false, 3.00, 90.0, null)
        val expected3 = (0.7724550898203593 + raw2 + 1.0) / 3.0
        assertEquals(expected3, e3.stepLengthM!!, 1e-4)
        assertNull("VR must be null when VO is absent", e3.verticalRatioPct)

        // Fourth tick: evicts oldest sample from 3-sample ring
        val e4 = estimator.evaluate(BSportType.RUN, false, 3.00, 90.0, 9.0)
        val expected4 = (raw2 + 1.0 + 1.0) / 3.0
        assertEquals(expected4, e4.stepLengthM!!, 1e-4)
        assertEquals(9.0 / expected4, e4.verticalRatioPct!!, 1e-4)
    }

    @Test
    @Tst("TST-FIL-075.1")
    fun testNonRunWalkStopOutOfRangeGuards_emitZeroLeaksAndResetRing_tstFil075_1() {
        val estimator = AttFusedStepLengthEstimator()
        // Prime ring with 2 valid running samples
        assertNotNull(estimator.evaluate(BSportType.RUN, false, 3.0, 90.0, 8.5).stepLengthM)
        assertNotNull(estimator.evaluate(BSportType.RUN, false, 3.0, 90.0, 8.5).stepLengthM)

        // Walking cadence < 65.0 strides/min (129.8 spm) -> immediate null + ring reset
        val walk = estimator.evaluate(BSportType.RUN, false, 2.0, 64.9, 7.0)
        assertNull(walk.stepLengthM)
        assertNull(walk.verticalRatioPct)

        // Next valid sample must start fresh (growing window size = 1, no stale 1.0 m carryover)
        val fresh = estimator.evaluate(BSportType.RUN, false, 2.4, 80.0, 8.0)
        assertEquals(2.4 / (160.0 / 60.0), fresh.stepLengthM!!, 1e-6)

        // Non-RUN sports (BIKE, UNKNOWN), stationary, low speed (< 1.0 m/s), non-finite, out-of-range SL
        assertNull(estimator.evaluate(BSportType.BIKE, false, 8.0, 85.0, 8.0).stepLengthM)
        assertNull(estimator.evaluate(BSportType.UNKNOWN, false, 3.0, 85.0, 8.0).stepLengthM)
        assertNull(estimator.evaluate(BSportType.RUN, true, 3.0, 85.0, 8.0).stepLengthM)
        // 0.99 m/s @ 70.0 rpm -> raw SL = 0.4243 m (>= 0.40 m), isolating MIN_SPEED_MPS from MIN_STEP_LENGTH_M
        assertNull(estimator.evaluate(BSportType.RUN, false, 0.99, 70.0, 8.0).stepLengthM)
        assertNull(estimator.evaluate(BSportType.RUN, false, 0.95, 68.0, 8.0).stepLengthM)
        assertNull(estimator.evaluate(BSportType.RUN, false, Double.NaN, 85.0, 8.0).stepLengthM)
        assertNull(estimator.evaluate(BSportType.RUN, false, 3.0, Double.POSITIVE_INFINITY, 8.0).stepLengthM)
        // Raw SL < 0.40 m (1.2 m/s at 100 rpm = 200 spm = 3.333 steps/s -> 0.36 m)
        assertNull(estimator.evaluate(BSportType.RUN, false, 1.2, 100.0, 8.0).stepLengthM)
        // Raw SL > 2.50 m (6.0 m/s at 65 rpm = 130 spm = 2.167 steps/s -> 2.77 m)
        assertNull(estimator.evaluate(BSportType.RUN, false, 6.0, 65.0, 8.0).stepLengthM)
    }

    @Test
    @Tst("TST-FIL-075.1")
    fun testSteepUphillJoggingBoundary_emitsAt1_0To1_19MpsAndSuppressesBelow1_0Mps_tstFil075_1() {
        val estimator = AttFusedStepLengthEstimator()
        // AC-1: 1.08 m/s at 77.5 strides/min (155 spm) -> raw SL = 1.08 / (155/60) = 0.418065 m
        val uphill = estimator.evaluate(BSportType.RUN, false, 1.08, 77.5, 7.5)
        val expected108 = 1.08 / (155.0 / 60.0)
        assertEquals(expected108, requireNotNull(uphill.stepLengthM), 1e-6)
        assertEquals(7.5 / expected108, requireNotNull(uphill.verticalRatioPct), 1e-4)

        // Exact lower speed boundary: 1.00 m/s at 75.0 strides/min (150 spm) -> exact 0.4000 m (inclusive)
        val freshBound = AttFusedStepLengthEstimator()
        val exactLower = freshBound.evaluate(BSportType.RUN, false, 1.00, 75.0, 7.2)
        assertEquals(0.40, requireNotNull(exactLower.stepLengthM), 1e-6)
        assertEquals(7.2 / 0.40, requireNotNull(exactLower.verticalRatioPct), 1e-4)

        // Sub-0.40 m guard preserved at 1.00 m/s: 77.5 strides/min -> raw SL = 0.3871 m < 0.40 m -> suppressed + reset
        val subRange = estimator.evaluate(BSportType.RUN, false, 1.00, 77.5, 7.5)
        assertNull(subRange.stepLengthM)
        assertNull(subRange.verticalRatioPct)

        // Workout #8473 steep uphill profile (1.19, 1.06, 1.16 m/s) emits continuously, then 0.99 m/s @ 70.0 rpm resets ring
        val speeds = doubleArrayOf(1.19, 1.06, 1.16, 0.99, 1.08)
        val cadences = arrayOf<Double?>(77.5, 77.5, 76.4, 70.0, 77.5)
        val vos = arrayOf<Double?>(7.8, 7.4, 7.6, 7.2, 7.5)
        val batch = AttFusedStepLengthEstimator.recomputeBatch(
            BSportType.RUN, speeds, cadences, vos, BooleanArray(speeds.size), BooleanArray(speeds.size)
        )
        val live = AttFusedStepLengthEstimator()
        for (i in speeds.indices) {
            val step = live.evaluate(BSportType.RUN, false, speeds[i], cadences[i], vos[i])
            if (i == 3) {
                // 0.99 m/s @ 70.0 rpm has raw SL = 0.4243 m >= 0.40 m, strictly isolating MIN_SPEED_MPS = 1.0
                assertNull("0.99 m/s must be suppressed", step.stepLengthM)
                assertNull("0.99 m/s must suppress VR", step.verticalRatioPct)
                assertNull(batch.stepLengthM[i])
                assertNull(batch.verticalRatioPct[i])
            } else {
                assertNotNull("Uphill tick $i (${speeds[i]} m/s) must emit SL", step.stepLengthM)
                assertNotNull("Uphill tick $i (${speeds[i]} m/s) must emit VR", step.verticalRatioPct)
                assertEquals(step.stepLengthM!!, batch.stepLengthM[i]!!, 1e-6)
                assertEquals(step.verticalRatioPct!!, batch.verticalRatioPct[i]!!, 1e-6)
            }
        }
        // Tick 4 after 0.99 m/s suppression must start fresh with 1-sample value (no stale carryover)
        assertEquals(expected108, batch.stepLengthM[4]!!, 1e-6)
    }

    @Test
    @Tst("TST-FIL-075.1")
    fun testBatchRecompute_resetsAcrossPauseBoundariesAndSuppressesNonRun_tstFil075_1() {
        val speeds = doubleArrayOf(3.0, 3.0, 2.4, 2.4)
        val cadences = arrayOf<Double?>(90.0, 90.0, 80.0, 80.0)
        val vos = arrayOf<Double?>(8.5, 8.5, 8.0, 8.0)
        val stat = booleanArrayOf(false, false, false, false)
        val pauses = booleanArrayOf(false, false, true, false)

        val runRes = AttFusedStepLengthEstimator.recomputeBatch(
            BSportType.RUN, speeds, cadences, vos, stat, pauses
        )
        assertEquals(1.0, runRes.stepLengthM[0]!!, 1e-6)
        assertEquals(1.0, runRes.stepLengthM[1]!!, 1e-6)
        // Row 2 is a pause boundary -> ring resets so row 2 equals exact 0.90 m (zero pre-pause 1.0 m smear)
        assertEquals(0.90, runRes.stepLengthM[2]!!, 1e-6)
        assertEquals(8.0 / 0.90, runRes.verticalRatioPct[2]!!, 1e-4)

        val bikeRes = AttFusedStepLengthEstimator.recomputeBatch(
            BSportType.BIKE, speeds, cadences, vos, stat, pauses
        )
        for (i in speeds.indices) {
            assertNull(bikeRes.stepLengthM[i])
            assertNull(bikeRes.verticalRatioPct[i])
        }
    }
}
