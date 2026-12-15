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

    @Tst("TST-FIL-088.1")
    @Test
    fun testStepLengthGnssInnovationPostBurstTailAndSprintImmunity_tstFil088_1() {
        // 1. C^0 step-length ceiling, cadence unit normalization (> 140 steps/min), and >= 45 strides/min arming
        assertEquals(85.0, FootPodSpeedFreshnessTracker.normalizeCadenceStridesPerMin(85.0), 1e-9)
        assertEquals(85.0, FootPodSpeedFreshnessTracker.normalizeCadenceStridesPerMin(170.0), 1e-9)
        assertTrue(FootPodSpeedFreshnessTracker.normalizeCadenceStridesPerMin(0.0).isNaN())
        assertEquals(2.20, FootPodSpeedFreshnessTracker.maxPlausibleStepLengthM(83.0), 1e-9)
        assertEquals(2.20, FootPodSpeedFreshnessTracker.maxPlausibleStepLengthM(105.0), 1e-9)
        assertEquals(2.375, FootPodSpeedFreshnessTracker.maxPlausibleStepLengthM(115.0), 1e-9)
        assertEquals(2.55, FootPodSpeedFreshnessTracker.maxPlausibleStepLengthM(125.0), 1e-9)
        assertEquals(2.55, FootPodSpeedFreshnessTracker.maxPlausibleStepLengthM(135.0), 1e-9)

        // Implausible forest-run burst speeds at 83 strides/min vs elite/sprint runs (zero false rejection)
        assertTrue(FootPodSpeedFreshnessTracker.isStepLengthImplausible(6.79, 83.0))
        assertTrue(FootPodSpeedFreshnessTracker.isStepLengthImplausible(9.03, 83.0))
        assertTrue(FootPodSpeedFreshnessTracker.isStepLengthImplausible(9.03, 166.0))
        assertFalse("Below 45 strides/min arming floor must not falsely gate", FootPodSpeedFreshnessTracker.isStepLengthImplausible(4.0, 40.0))
        assertFalse("5.8 m/s @ 95 spm (1.83 m/step) must pass", FootPodSpeedFreshnessTracker.isStepLengthImplausible(5.8, 95.0))
        assertFalse("8.5 m/s @ 112 spm (2.28 <= 2.32 m/step) must pass", FootPodSpeedFreshnessTracker.isStepLengthImplausible(8.5, 112.0))
        assertFalse("10.0 m/s @ 122 spm (2.46 <= 2.50 m/step) must pass", FootPodSpeedFreshnessTracker.isStepLengthImplausible(10.0, 122.0))

        // GNSS innovation gate: catches 6.79/9.03 vs 2.1 while preserving -30% canopy (3.0 vs 2.1) & sprint start (5.0 vs 2.2)
        assertTrue(FootPodSpeedFreshnessTracker.isGnssInnovationImplausible(6.79, 2.1))
        assertTrue(FootPodSpeedFreshnessTracker.isGnssInnovationImplausible(9.03, 2.1))
        assertFalse("-30% canopy under-read (3.0 vs 2.1) must pass", FootPodSpeedFreshnessTracker.isGnssInnovationImplausible(3.0, 2.1))
        assertFalse("Sprint start (5.0 vs 2.2) must pass", FootPodSpeedFreshnessTracker.isGnssInnovationImplausible(5.0, 2.2))

        // 2. Full 2026-12-14 Spike 1 live sequence + G2 immediate recovery + stale pod cadence IMU fallback
        val tracker = FootPodSpeedFreshnessTracker()
        tracker.recordCadence(1L, 83.0, 1_000L)
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.ACCEPT, tracker.recordSpeed(1L, 2.05, 1_000L, gnssSpeedMps = 2.0).action)
        assertTrue(tracker.evaluateAt(1_500L).isAnyFootPodFreshlyMoving)

        val spike1 = doubleArrayOf(6.79, 8.99, 9.03, 9.00, 9.00, 9.00, 8.99, 8.99, 8.96, 8.67, 4.40)
        spike1.forEachIndexed { idx, v ->
            val tMs = 2_000L + idx * 1_000L
            // Pod cadence intentionally goes stale (> 5 s) halfway through; fallbackCadenceSpm (83.0) keeps gating active (G2)
            if (idx < 3) tracker.recordCadence(1L, 83.0, tMs)
            val dec = tracker.recordSpeed(1L, v, tMs, gnssSpeedMps = 2.1, fallbackCadenceSpm = 83.0)
            assertEquals("Spike 1 tick $idx ($v m/s) must be IGNORE", FootPodSpeedFreshnessTracker.SpeedAction.IGNORE, dec.action)
            val st = tracker.evaluateAt(tMs + 100L)
            assertFalse("Slot must report idle/not-moving during burst tick $idx", st.isAnyFootPodFreshlyMoving)
        }
        // Immediate recovery at 2.20 m/s MUST restore ACCEPT and SLOT_MOVING immediately (G2)
        val recMs = 2_000L + spike1.size * 1_000L
        assertEquals(
            FootPodSpeedFreshnessTracker.SpeedAction.ACCEPT,
            tracker.recordSpeed(1L, 2.20, recMs, gnssSpeedMps = 2.1, fallbackCadenceSpm = 83.0).action
        )
        assertTrue("G2: immediate recovery at 2.20 m/s must restore SLOT_MOVING", tracker.evaluateAt(recMs + 100L).isAnyFootPodFreshlyMoving)

        // 3. G2: > 12 m/s hard-reject records lastHardRejectedTsMs (blocking 4.40 tail) & clears pendingSpikeSpd
        tracker.reset()
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.ACCEPT, tracker.recordSpeed(2L, 2.0, 1_000L, gnssSpeedMps = 2.0).action)
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.IGNORE, tracker.recordSpeed(2L, 13.5, 2_000L, gnssSpeedMps = 2.0).action)
        assertFalse("G2: > 12 m/s must mark slot burst-idle", tracker.evaluateAt(2_500L).isAnyFootPodFreshlyMoving)
        assertEquals("G2: > 12 m/s must arm post-burst tail guard against 4.40 m/s", FootPodSpeedFreshnessTracker.SpeedAction.IGNORE, tracker.recordSpeed(2L, 4.40, 3_000L, gnssSpeedMps = 2.0).action)
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.ACCEPT, tracker.recordSpeed(2L, 2.1, 4_000L, gnssSpeedMps = 2.0).action)
        assertTrue("G2: recovery after > 12 m/s burst restores moving immediately", tracker.evaluateAt(4_200L).isAnyFootPodFreshlyMoving)

        // 4. G2: soft 1-tick spike rejection must NOT trigger burst-idle (preserves TST-FIL-086.1)
        tracker.reset()
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.ACCEPT, tracker.recordSpeed(3L, 3.0, 1_000L).action)
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.IGNORE, tracker.recordSpeed(3L, 7.5, 2_000L).action)
        assertTrue("G2: soft 1-tick spike must keep slot moving (no burst-idle)", tracker.evaluateAt(2_100L).isAnyFootPodFreshlyMoving)
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.ACCEPT, tracker.recordSpeed(3L, 7.2, 3_000L).action)

        // 5. G3: Indoor distance spike suppression advances lastDistanceM/lastDistAdvanceMs with zero catch-up & zero false stall
        tracker.reset()
        tracker.recordCadence(4L, 83.0, 1_000L)
        assertEquals(0.0, tracker.recordDistance(4L, 100.0, 1_000L), 1e-9)
        assertEquals(2.0, tracker.recordDistance(4L, 102.0, 2_000L), 1e-9)
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.ACCEPT, tracker.recordSpeed(4L, 2.0, 2_000L).action)
        // 5-second burst (+9 m/s = +45 m cumulative jump) -> suppressed to 0.0 per tick, yet lastDistanceM advances cleanly
        var cumDist = 102.0
        for (sec in 3..7) {
            val tMs = sec * 1_000L
            cumDist += 9.0
            tracker.recordCadence(4L, 83.0, tMs)
            assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.IGNORE, tracker.recordSpeed(4L, 9.0, tMs).action)
            assertEquals("G3: burst distance delta at t=${sec}s must be suppressed to 0.0", 0.0, tracker.recordDistance(4L, cumDist, tMs), 1e-9)
        }
        // Recovery at t=8s (+2.1 m): must accept speed, emit exact 2.1 m (no 45 m catch-up!), and NOT false-stall
        tracker.recordCadence(4L, 83.0, 8_000L)
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.ACCEPT, tracker.recordSpeed(4L, 2.1, 8_000L).action)
        cumDist += 2.1
        assertEquals("G3: post-burst distance recovery must emit exact 2.1 m without catch-up", 2.1, tracker.recordDistance(4L, cumDist, 8_000L), 1e-6)
        assertTrue("G3: post-burst recovery must not false-stall", tracker.evaluateAt(8_100L).isAnyFootPodFreshlyMoving)

        // 6. Missing cadence indoor mode with NaN GNSS passes normal speed cleanly
        tracker.reset()
        assertEquals(FootPodSpeedFreshnessTracker.SpeedAction.ACCEPT, tracker.recordSpeed(5L, 3.4, 1_000L, gnssSpeedMps = Double.NaN, fallbackCadenceSpm = Double.NaN).action)
    }

    @Tst("TST-FIL-088.2")
    @Test
    fun testErtsMultiSecondBurstTailSanitizationAndSprintPreservation_tstFil088_2() {
        val ts = LongArray(25) { 1_000L + it * 1_000L }
        val spds = doubleArrayOf(
            2.1, 2.0, 2.1, 2.0, 2.1,
            6.79, 8.99, 9.03, 9.00, 9.00, 9.00, 8.99, 8.99, 8.96, 8.67, 4.40,
            2.20, 2.15, 2.10, 2.10, 2.05, 2.10, 2.10, 2.05, 2.10
        )
        val cads = DoubleArray(25) { 83.0 }
        val gnss = DoubleArray(25) { 2.1 }

        // A. Cadence-only (GNSS null)
        val cadOnly = FootPodSpeedFreshnessTracker.sanitizeErtsFootPodSeries(ts, spds, null, cads, null)
        for (i in 5..15) assertTrue("Cadence-only must mask burst/tail idx $i (was ${cadOnly.sanitizedSpeeds[i]})", cadOnly.sanitizedSpeeds[i].isNaN())
        assertEquals("Cadence-only must preserve anchor idx 4", 2.1, cadOnly.sanitizedSpeeds[4], 1e-9)
        assertEquals("Cadence-only must preserve recovery idx 16", 2.20, cadOnly.sanitizedSpeeds[16], 1e-9)

        // B. GNSS-only (cadence null)
        val gnssOnly = FootPodSpeedFreshnessTracker.sanitizeErtsFootPodSeries(ts, spds, null, null, gnss)
        for (i in 5..15) assertTrue("GNSS-only must mask burst/tail idx $i", gnssOnly.sanitizedSpeeds[i].isNaN())
        assertEquals(2.20, gnssOnly.sanitizedSpeeds[16], 1e-9)

        // C. Standalone discontinuous burst (both cadence & GNSS null)
        val standalone = FootPodSpeedFreshnessTracker.sanitizeErtsFootPodSeries(ts, spds, null, null, null)
        for (i in 5..15) assertTrue("Standalone plateau gate must mask idx $i (was ${standalone.sanitizedSpeeds[i]})", standalone.sanitizedSpeeds[i].isNaN())
        assertEquals(2.1, standalone.sanitizedSpeeds[4], 1e-9)
        assertEquals(2.20, standalone.sanitizedSpeeds[16], 1e-9)

        // D. G5: Dual-call idempotence (sanitize(sanitize(x)) == sanitize(x)) & pre-existing NaN gap must NOT erode valid anchors
        val secondPass = FootPodSpeedFreshnessTracker.sanitizeErtsFootPodSeries(ts, cadOnly.sanitizedSpeeds, null, cads, gnss)
        for (i in ts.indices) {
            if (cadOnly.sanitizedSpeeds[i].isNaN()) {
                assertTrue("G5: NaN at idx $i must stay NaN", secondPass.sanitizedSpeeds[i].isNaN())
            } else {
                assertEquals("G5: valid anchor idx $i must not be eroded on second call", cadOnly.sanitizedSpeeds[i], secondPass.sanitizedSpeeds[i], 1e-9)
            }
        }
        val preGapSpds = doubleArrayOf(2.0, 2.0, 4.2, Double.NaN, Double.NaN, 4.2, 2.0, 2.0)
        val preGapTs = LongArray(8) { 1_000L + it * 1_000L }
        val preGapRes = FootPodSpeedFreshnessTracker.sanitizeErtsFootPodSeries(preGapTs, preGapSpds, null, null, null)
        assertEquals("G5: valid sample bordering pre-existing NaN gap must stay intact", 4.2, preGapRes.sanitizedSpeeds[2], 1e-9)
        assertEquals("G5: valid sample bordering pre-existing NaN gap must stay intact", 4.2, preGapRes.sanitizedSpeeds[5], 1e-9)

        // E. Gradual genuine sprint ramp (2.5 -> 6.5 -> 2.5 m/s over 16 s) must NOT be masked
        val sprintSpds = doubleArrayOf(2.5, 3.0, 3.8, 4.6, 5.4, 6.2, 6.5, 6.5, 6.4, 6.2, 5.5, 4.7, 3.9, 3.2, 2.7, 2.5)
        val sprintCads = doubleArrayOf(82.0, 86.0, 92.0, 96.0, 100.0, 104.0, 106.0, 106.0, 105.0, 104.0, 100.0, 95.0, 90.0, 86.0, 83.0, 82.0)
        val sprintTs = LongArray(sprintSpds.size) { 1_000L + it * 1_000L }
        val sprintSan = FootPodSpeedFreshnessTracker.sanitizeErtsFootPodSeries(sprintTs, sprintSpds, null, sprintCads, sprintSpds)
        for (i in sprintSpds.indices) {
            assertEquals("Gradual sprint ramp idx $i must be preserved", sprintSpds[i], sprintSan.sanitizedSpeeds[i], 1e-9)
        }
        val sprintStandalone = FootPodSpeedFreshnessTracker.sanitizeErtsFootPodSeries(sprintTs, sprintSpds, null, null, null)
        for (i in sprintSpds.indices) {
            assertEquals("Gradual sprint ramp standalone idx $i must be preserved", sprintSpds[i], sprintStandalone.sanitizedSpeeds[i], 1e-9)
        }
    }
}
