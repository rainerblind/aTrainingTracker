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

package com.atrainingtracker.banalservice.devices.bluetooth_le

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM verification suite for [CscRevolutionTracker] (REQ-SET-124, TST-SET-126.1).
 */
class CscRevolutionTrackerTest {

    @Test
    fun testWheel_uint16EventTimeRollover_csc1024AndCps2048_computesWithoutDrop() {
        val cscTracker = CscRevolutionTracker(wheelTimeResolution = 1024)
        assertEquals(
            CscRevolutionTracker.WheelStatus.INITIAL_BASELINE,
            cscTracker.processWheel(cumulativeWheelRevolutions = 100L, wheelEventTime = 65000L, calibrationFactor = 2.0).status
        )

        // Rollover 65000 -> 500 yields modular timeDiff = (500 - 65000) & 0xFFFF = 1036 ticks
        val cscRollover = cscTracker.processWheel(cumulativeWheelRevolutions = 102L, wheelEventTime = 500L, calibrationFactor = 2.0)
        val expectedCscSpeed = 2.0 * 2L * 1024 / 1036.0
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, cscRollover.status)
        assertEquals(expectedCscSpeed, cscRollover.speedMps, 1e-6)
        assertEquals(1.0 / expectedCscSpeed, cscRollover.paceSpm!!, 1e-6)
        assertEquals(4.0, cscRollover.distanceMeters, 1e-6)
        assertEquals(2L, cscRollover.revDiff)

        // CPS 2048 Hz rollover 0xFF00 -> 0x0100 yields timeDiff = 512 ticks (= 0.25 s)
        val cpsTracker = CscRevolutionTracker(wheelTimeResolution = 2048)
        assertEquals(
            CscRevolutionTracker.WheelStatus.INITIAL_BASELINE,
            cpsTracker.processWheel(cumulativeWheelRevolutions = 10L, wheelEventTime = 0xFF00L, calibrationFactor = 2.1).status
        )
        val cpsRollover = cpsTracker.processWheel(cumulativeWheelRevolutions = 11L, wheelEventTime = 0x0100L, calibrationFactor = 2.1)
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, cpsRollover.status)
        assertEquals(8.4, cpsRollover.speedMps, 1e-6)
        assertEquals(1.0 / 8.4, cpsRollover.paceSpm!!, 1e-6)
        assertEquals(2.1, cpsRollover.distanceMeters, 1e-6)
        assertEquals(1L, cpsRollover.revDiff)
    }

    @Test
    fun testCrank_uint16EventTimeRollover_computesWithoutDrop() {
        val tracker = CscRevolutionTracker(wheelTimeResolution = 1024)
        assertEquals(
            CscRevolutionTracker.CrankStatus.INITIAL_BASELINE,
            tracker.processCrank(cumulativeCrankRevolutions = 10L, crankEventTime = 65000L).status
        )

        val rollover1 = tracker.processCrank(cumulativeCrankRevolutions = 12L, crankEventTime = 500L)
        assertEquals(CscRevolutionTracker.CrankStatus.COMPUTED, rollover1.status)
        assertEquals((60.0 * 2L * 1024.0) / 1036.0, rollover1.cadenceRpm, 1e-6)
        assertEquals(1036L, rollover1.timeDiff)
        assertEquals(2L, rollover1.revDiff)

        // Second rollover across 0xFF00 -> 0x0100 (512 ticks = 0.5 s at 1024 Hz), +1 rev => 120.0 rpm
        tracker.processCrank(cumulativeCrankRevolutions = 20L, crankEventTime = 0xFF00L)
        val rollover2 = tracker.processCrank(cumulativeCrankRevolutions = 21L, crankEventTime = 0x0100L)
        assertEquals(CscRevolutionTracker.CrankStatus.COMPUTED, rollover2.status)
        assertEquals(120.0, rollover2.cadenceRpm, 1e-6)
        assertEquals(512L, rollover2.timeDiff)
    }

    @Test
    fun testWheel_uint32RevolutionWrap_andCumulativeDistance_preservesUnsignedDelta() {
        val tracker = CscRevolutionTracker(wheelTimeResolution = 1024)
        tracker.processWheel(cumulativeWheelRevolutions = 0xFFFFFFFEL, wheelEventTime = 1000L, calibrationFactor = 2.0)

        // 0xFFFFFFFE -> 2 wraps across UINT32 boundary (+4 revs) in 1024 ticks
        val wrapped = tracker.processWheel(cumulativeWheelRevolutions = 2L, wheelEventTime = 2024L, calibrationFactor = 2.0)
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, wrapped.status)
        assertEquals(4L, wrapped.revDiff)
        assertEquals(8.0, wrapped.speedMps, 1e-6)
        assertEquals(8.0, wrapped.distanceMeters, 1e-6)

        val next = tracker.processWheel(cumulativeWheelRevolutions = 5L, wheelEventTime = 3048L, calibrationFactor = 2.0)
        assertEquals(3L, next.revDiff)
        assertEquals(14.0, next.distanceMeters, 1e-6)
    }

    @Test
    fun testCrank_uint16RevolutionWrap_calculates120Rpm() {
        val tracker = CscRevolutionTracker(wheelTimeResolution = 1024)
        tracker.processCrank(cumulativeCrankRevolutions = 65535L, crankEventTime = 1000L)

        val wrapped = tracker.processCrank(cumulativeCrankRevolutions = 1L, crankEventTime = 2024L)
        assertEquals(CscRevolutionTracker.CrankStatus.COMPUTED, wrapped.status)
        assertEquals(2L, wrapped.revDiff)
        assertEquals(120.0, wrapped.cadenceRpm, 1e-6)
    }

    @Test
    fun testWheel_identicalTimestamps_zeroesSpeedAndNullsPaceOnFourthPacket_thenRecovers() {
        val tracker = CscRevolutionTracker(wheelTimeResolution = 1024)
        tracker.processWheel(cumulativeWheelRevolutions = 50L, wheelEventTime = 65000L, calibrationFactor = 2.0)

        repeat(3) {
            val noUpdate = tracker.processWheel(cumulativeWheelRevolutions = 50L, wheelEventTime = 65000L, calibrationFactor = 2.0)
            assertEquals(CscRevolutionTracker.WheelStatus.NO_UPDATE, noUpdate.status)
        }

        val zeroed = tracker.processWheel(cumulativeWheelRevolutions = 50L, wheelEventTime = 65000L, calibrationFactor = 2.0)
        assertEquals(CscRevolutionTracker.WheelStatus.IDENTICAL_TICK_ZEROED, zeroed.status)
        assertEquals(0.0, zeroed.speedMps, 0.0)
        assertNull(zeroed.paceSpm)

        // Rollover progress resets identical counter and resumes computing
        val recovered = tracker.processWheel(cumulativeWheelRevolutions = 52L, wheelEventTime = 500L, calibrationFactor = 2.0)
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, recovered.status)
        assertEquals(CscRevolutionTracker.WheelStatus.NO_UPDATE,
            tracker.processWheel(cumulativeWheelRevolutions = 52L, wheelEventTime = 500L, calibrationFactor = 2.0).status
        )
    }

    @Test
    fun testCrank_identicalTimestamps_zeroesCadenceOnFourthPacket_thenRecovers() {
        val tracker = CscRevolutionTracker(wheelTimeResolution = 1024)
        tracker.processCrank(cumulativeCrankRevolutions = 10L, crankEventTime = 65000L)

        repeat(3) {
            val noUpdate = tracker.processCrank(cumulativeCrankRevolutions = 10L, crankEventTime = 65000L)
            assertEquals(CscRevolutionTracker.CrankStatus.NO_UPDATE, noUpdate.status)
        }

        val zeroed = tracker.processCrank(cumulativeCrankRevolutions = 10L, crankEventTime = 65000L)
        assertEquals(CscRevolutionTracker.CrankStatus.IDENTICAL_TICK_ZEROED, zeroed.status)
        assertEquals(0.0, zeroed.cadenceRpm, 0.0)

        val recovered = tracker.processCrank(cumulativeCrankRevolutions = 12L, crankEventTime = 500L)
        assertEquals(CscRevolutionTracker.CrankStatus.COMPUTED, recovered.status)
    }

    @Test
    fun testWheel_advancingTimeWithZeroRevolutions_omitsPaceUpdate() {
        val tracker = CscRevolutionTracker(wheelTimeResolution = 1024)
        tracker.processWheel(cumulativeWheelRevolutions = 100L, wheelEventTime = 1000L, calibrationFactor = 2.0)

        val update = tracker.processWheel(cumulativeWheelRevolutions = 100L, wheelEventTime = 2024L, calibrationFactor = 2.0)
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, update.status)
        assertEquals(0.0, update.speedMps, 0.0)
        assertNull("Pace MUST remain null when revDiff == 0 to avoid Infinity", update.paceSpm)
        assertEquals(0L, update.revDiff)
    }

    @Test
    fun testCrank_implausibleCadenceOver250Rpm_isIgnoredAndUpdatesBaseline() {
        val tracker = CscRevolutionTracker(wheelTimeResolution = 1024)
        tracker.processCrank(cumulativeCrankRevolutions = 100L, crankEventTime = 1000L)

        // +50 revs in 1024 ticks = 3000 rpm > 250.0 rpm
        val rejected = tracker.processCrank(cumulativeCrankRevolutions = 150L, crankEventTime = 2024L)
        assertEquals(CscRevolutionTracker.CrankStatus.IGNORED_OUT_OF_RANGE, rejected.status)
        assertEquals(3000.0, rejected.cadenceRpm, 1e-6)

        // Baseline must have updated unconditionally to (150, 2024), so +2 revs in 1024 ticks = 120 rpm
        val subsequent = tracker.processCrank(cumulativeCrankRevolutions = 152L, crankEventTime = 3048L)
        assertEquals(CscRevolutionTracker.CrankStatus.COMPUTED, subsequent.status)
        assertEquals(120.0, subsequent.cadenceRpm, 1e-6)
    }

    @Test
    fun testReset_clearsAllBaselinesAndIdenticalCounters() {
        val tracker = CscRevolutionTracker(wheelTimeResolution = 2048)
        tracker.processWheel(cumulativeWheelRevolutions = 10L, wheelEventTime = 1000L, calibrationFactor = 2.0)
        tracker.processCrank(cumulativeCrankRevolutions = 20L, crankEventTime = 1000L)
        repeat(3) {
            tracker.processWheel(cumulativeWheelRevolutions = 10L, wheelEventTime = 1000L, calibrationFactor = 2.0)
            tracker.processCrank(cumulativeCrankRevolutions = 20L, crankEventTime = 1000L)
        }

        tracker.reset()

        assertEquals(
            CscRevolutionTracker.WheelStatus.INITIAL_BASELINE,
            tracker.processWheel(cumulativeWheelRevolutions = 15L, wheelEventTime = 1000L, calibrationFactor = 2.0).status
        )
        assertEquals(
            CscRevolutionTracker.CrankStatus.INITIAL_BASELINE,
            tracker.processCrank(cumulativeCrankRevolutions = 25L, crankEventTime = 1000L).status
        )
        // Fresh baseline needs a full 4 identical packets before zeroing
        assertEquals(
            CscRevolutionTracker.WheelStatus.NO_UPDATE,
            tracker.processWheel(cumulativeWheelRevolutions = 15L, wheelEventTime = 1000L, calibrationFactor = 2.0).status
        )
        assertEquals(
            CscRevolutionTracker.CrankStatus.NO_UPDATE,
            tracker.processCrank(cumulativeCrankRevolutions = 25L, crankEventTime = 1000L).status
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun testConstructorValidation_rejectsNonPositiveWheelResolution() {
        CscRevolutionTracker(wheelTimeResolution = 0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun testConstructorValidation_rejectsNonPositiveMaxIdenticalTicks() {
        CscRevolutionTracker(wheelTimeResolution = 1024, maxIdenticalTicks = 0)
    }

    @Tst("TST-SEN-042.2")
    @Test
    fun testWheel_deltaDistanceMeters_andUint32Wrap_computedPerPacket_tstSen042_2() {
        val tracker = CscRevolutionTracker(wheelTimeResolution = 1024)
        tracker.processWheel(cumulativeWheelRevolutions = 0xFFFFFFFEL, wheelEventTime = 65000L, calibrationFactor = 2.0)

        // Wrap both UINT32 wheel revs (0xFFFFFFFE -> 2, +4 revs) and UINT16 event time (65000 -> 500, +1036 ticks)
        val wrapped = tracker.processWheel(cumulativeWheelRevolutions = 2L, wheelEventTime = 500L, calibrationFactor = 2.0)
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, wrapped.status)
        assertEquals(4L, wrapped.revDiff)
        assertEquals(1036L, wrapped.timeDiff)
        assertEquals(8.0, wrapped.deltaDistanceMeters, 1e-6)
        assertEquals(8.0, wrapped.distanceMeters, 1e-6)

        val next = tracker.processWheel(cumulativeWheelRevolutions = 5L, wheelEventTime = 1524L, calibrationFactor = 2.0)
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, next.status)
        assertEquals(3L, next.revDiff)
        assertEquals(1024L, next.timeDiff)
        assertEquals(6.0, next.deltaDistanceMeters, 1e-6)
        assertEquals(14.0, next.distanceMeters, 1e-6)
    }

    @Tst("TST-SEN-042.2")
    @Test
    fun testWheel_batteryPullRollbackToZero_returnsIgnoredOutOfRangeAndReanchorsCleanly_tstSen042_2() {
        val tracker = CscRevolutionTracker(wheelTimeResolution = 1024)
        tracker.processWheel(cumulativeWheelRevolutions = 440L, wheelEventTime = 1000L, calibrationFactor = 2.136)
        val normal = tracker.processWheel(cumulativeWheelRevolutions = 444L, wheelEventTime = 2024L, calibrationFactor = 2.136)
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, normal.status)
        assertEquals(4L * 2.136, normal.deltaDistanceMeters, 1e-6)

        // Mid-connection hardware battery-pull reset 444 -> 0 wraps UINT32 to 4_294_966_852 revs
        val rollback = tracker.processWheel(cumulativeWheelRevolutions = 0L, wheelEventTime = 3048L, calibrationFactor = 2.136)
        assertEquals(CscRevolutionTracker.WheelStatus.IGNORED_OUT_OF_RANGE, rollback.status)
        assertEquals(0.0, rollback.deltaDistanceMeters, 0.0)
        assertEquals(1024L, rollback.timeDiff)

        // Baseline and initWheelRevolutions re-anchored to 0; next packet rev=1 recovers immediately
        val recovered = tracker.processWheel(cumulativeWheelRevolutions = 1L, wheelEventTime = 4072L, calibrationFactor = 2.136)
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, recovered.status)
        assertEquals(1L, recovered.revDiff)
        assertEquals(2.136, recovered.deltaDistanceMeters, 1e-6)
        assertEquals(2.136, recovered.distanceMeters, 1e-6)
        assertEquals(2.136, recovered.speedMps, 1e-6)

        // Rollback 1 -> 0 even with calibrationFactor == 0.0 must still be caught by MAX_PLAUSIBLE_WHEEL_REV_DIFF
        val zeroCalRollback = tracker.processWheel(cumulativeWheelRevolutions = 0L, wheelEventTime = 5096L, calibrationFactor = 0.0)
        assertEquals(CscRevolutionTracker.WheelStatus.IGNORED_OUT_OF_RANGE, zeroCalRollback.status)
        assertEquals(0.0, zeroCalRollback.deltaDistanceMeters, 0.0)
    }

    @Tst("TST-SEN-042.2")
    @Test
    fun testWheel_implausibleSpeedOver70Mps_ignoredWhileExactBoundaryAccepted_tstSen042_2() {
        val tracker = CscRevolutionTracker(wheelTimeResolution = 1024)
        tracker.processWheel(cumulativeWheelRevolutions = 100L, wheelEventTime = 1000L, calibrationFactor = 2.0)

        // Exact inclusive upper boundary: 35 revs * 2.0 m / 1.0 s = 70.0 m/s -> COMPUTED
        val boundary = tracker.processWheel(cumulativeWheelRevolutions = 135L, wheelEventTime = 2024L, calibrationFactor = 2.0)
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, boundary.status)
        assertEquals(70.0, boundary.speedMps, 1e-6)
        assertEquals(70.0, boundary.deltaDistanceMeters, 1e-6)

        // Above boundary: 36 revs * 2.0 m / 1.0 s = 72.0 m/s > 70.0 m/s -> IGNORED_OUT_OF_RANGE
        val spike = tracker.processWheel(cumulativeWheelRevolutions = 171L, wheelEventTime = 3048L, calibrationFactor = 2.0)
        assertEquals(CscRevolutionTracker.WheelStatus.IGNORED_OUT_OF_RANGE, spike.status)
        assertEquals(0.0, spike.deltaDistanceMeters, 0.0)

        // Baseline updated unconditionally to (171, 3048) -> next packet (+2 revs in 1 s = 4.0 m/s) computes normally
        val subsequent = tracker.processWheel(cumulativeWheelRevolutions = 173L, wheelEventTime = 4072L, calibrationFactor = 2.0)
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, subsequent.status)
        assertEquals(4.0, subsequent.speedMps, 1e-6)
        assertEquals(4.0, subsequent.deltaDistanceMeters, 1e-6)
    }

    @Tst("TST-SEN-042.2")
    @Test
    fun testWheel_invalidCalibrationFactor_includingNegativeWithZeroRevDiff_returnsIgnoredOutOfRange_tstSen042_2() {
        val tracker = CscRevolutionTracker(wheelTimeResolution = 1024)
        tracker.processWheel(cumulativeWheelRevolutions = 100L, wheelEventTime = 1000L, calibrationFactor = 2.0)

        // Negative calibrationFactor with revDiff == 0L must NOT produce IEEE-754 -0.0 and slip through as COMPUTED
        val negZeroRev = tracker.processWheel(cumulativeWheelRevolutions = 100L, wheelEventTime = 2024L, calibrationFactor = -2.0)
        assertEquals(CscRevolutionTracker.WheelStatus.IGNORED_OUT_OF_RANGE, negZeroRev.status)
        assertEquals(0.0, negZeroRev.deltaDistanceMeters, 0.0)

        val negMoving = tracker.processWheel(cumulativeWheelRevolutions = 101L, wheelEventTime = 3048L, calibrationFactor = -2.0)
        assertEquals(CscRevolutionTracker.WheelStatus.IGNORED_OUT_OF_RANGE, negMoving.status)
        assertEquals(0.0, negMoving.deltaDistanceMeters, 0.0)

        val nanCal = tracker.processWheel(cumulativeWheelRevolutions = 101L, wheelEventTime = 4072L, calibrationFactor = Double.NaN)
        assertEquals(CscRevolutionTracker.WheelStatus.IGNORED_OUT_OF_RANGE, nanCal.status)
        assertEquals(0.0, nanCal.deltaDistanceMeters, 0.0)

        val infCal = tracker.processWheel(
            cumulativeWheelRevolutions = 101L,
            wheelEventTime = 5096L,
            calibrationFactor = Double.POSITIVE_INFINITY
        )
        assertEquals(CscRevolutionTracker.WheelStatus.IGNORED_OUT_OF_RANGE, infCal.status)
        assertEquals(0.0, infCal.deltaDistanceMeters, 0.0)
    }

    @Tst("TST-SEN-042.2")
    @Test
    fun testWheel_duplicateTimestampWithAdvancingRevolutions_returnsNoUpdateWithoutDivisionByZero_tstSen042_2() {
        val tracker = CscRevolutionTracker(wheelTimeResolution = 1024)
        tracker.processWheel(cumulativeWheelRevolutions = 50L, wheelEventTime = 2000L, calibrationFactor = 2.136)

        // Duplicate timestamp (timeDiff == 0L) with advancing revDiff > 0L -> NO_UPDATE, no NaN/Infinity/div-by-zero
        val burst = tracker.processWheel(cumulativeWheelRevolutions = 52L, wheelEventTime = 2000L, calibrationFactor = 2.136)
        assertEquals(CscRevolutionTracker.WheelStatus.NO_UPDATE, burst.status)
        assertEquals(0.0, burst.deltaDistanceMeters, 0.0)
        assertEquals(0.0, burst.speedMps, 0.0)

        // Subsequent packet with advancing timestamp uses updated baseline (52, 2000) -> +1 rev in 1.0 s
        val next = tracker.processWheel(cumulativeWheelRevolutions = 53L, wheelEventTime = 3024L, calibrationFactor = 2.136)
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, next.status)
        assertEquals(1L, next.revDiff)
        assertEquals(2.136, next.deltaDistanceMeters, 1e-6)
        assertEquals(2.136, next.speedMps, 1e-6)
    }

    @Tst("TST-SEN-048.1")
    @Test
    fun testWheel_brakingDecayFrom3_8MpsWith2_136mWheel_decaysSmoothlyAndZeroesBy2_5s_tstSen048_1() {
        val tracker = CscRevolutionTracker(wheelTimeResolution = 1024)
        val cal = 2.136
        var nowMs = 10_000L

        // Baseline + moving packet at ~3.80 m/s (+2 revs in 1151 ticks = 1.1240 s -> 3.8006 m/s, prevPeriod = 0.562 s)
        tracker.processWheel(cumulativeWheelRevolutions = 100L, wheelEventTime = 1000L, calibrationFactor = cal, nowMs = nowMs)
        nowMs += 1_124L
        val moving = tracker.processWheel(
            cumulativeWheelRevolutions = 102L,
            wheelEventTime = 2151L,
            calibrationFactor = cal,
            nowMs = nowMs
        )
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, moving.status)
        assertEquals(3.8006, moving.speedMps, 0.01)
        assertEquals(2.0 * cal, moving.deltaDistanceMeters, 1e-6)
        assertTrue("Active motion must schedule a positive decay delay", tracker.nextWheelDecayDelayMs(nowMs) > 0L)

        // +500 ms (<= prevPeriod * 1.25 = 702.5 ms): still inside normal period -> NO_UPDATE
        val beforeDecay = tracker.processWheel(
            cumulativeWheelRevolutions = 102L,
            wheelEventTime = 2151L,
            calibrationFactor = cal,
            nowMs = nowMs + 500L
        )
        assertEquals(CscRevolutionTracker.WheelStatus.NO_UPDATE, beforeDecay.status)
        assertEquals(0.0, beforeDecay.deltaDistanceMeters, 0.0)

        // +1.0 s without new rev: decays smoothly to <= 2.1 m/s (Criterion 1)
        val at1s = tracker.processWheel(
            cumulativeWheelRevolutions = 102L,
            wheelEventTime = 2151L,
            calibrationFactor = cal,
            nowMs = nowMs + 1_000L
        )
        assertEquals(CscRevolutionTracker.WheelStatus.DECAYED, at1s.status)
        assertTrue("Speed at 1.0 s (${at1s.speedMps}) must be <= 2.1 m/s", at1s.speedMps <= 2.1)
        assertTrue("Speed at 1.0 s (${at1s.speedMps}) must decay smoothly > 1.5 m/s", at1s.speedMps > 1.5)
        assertEquals(1.0 / at1s.speedMps, at1s.paceSpm!!, 1e-6)
        assertEquals(0.0, at1s.deltaDistanceMeters, 0.0)
        assertEquals(0L, at1s.revDiff)

        // +2.0 s without new rev: decays smoothly to <= 1.1 m/s (Criterion 1)
        val at2s = tracker.processWheel(
            cumulativeWheelRevolutions = 102L,
            wheelEventTime = 2151L,
            calibrationFactor = cal,
            nowMs = nowMs + 2_000L
        )
        assertEquals(CscRevolutionTracker.WheelStatus.DECAYED, at2s.status)
        assertTrue("Speed at 2.0 s (${at2s.speedMps}) must be <= 1.1 m/s", at2s.speedMps <= 1.1)
        assertTrue("Speed at 2.0 s must be strictly less than at 1.0 s", at2s.speedMps < at1s.speedMps)
        assertTrue("Speed at 2.0 s must remain >= 0.5 m/s before cutoff", at2s.speedMps >= 0.5)
        assertEquals(1.0 / at2s.speedMps, at2s.paceSpm!!, 1e-6)
        assertEquals(0.0, at2s.deltaDistanceMeters, 0.0)

        // +2.5 s without new rev: snaps cleanly to 0.0 m/s (Criterion 1)
        val at2_5s = tracker.processWheel(
            cumulativeWheelRevolutions = 102L,
            wheelEventTime = 2151L,
            calibrationFactor = cal,
            nowMs = nowMs + 2_500L
        )
        assertEquals(CscRevolutionTracker.WheelStatus.IDENTICAL_TICK_ZEROED, at2_5s.status)
        assertEquals(0.0, at2_5s.speedMps, 0.0)
        assertNull(at2_5s.paceSpm)
        assertEquals(0.0, at2_5s.deltaDistanceMeters, 0.0)
        assertEquals(CscRevolutionTracker.NO_DECAY_TIMER_MS, tracker.nextWheelDecayDelayMs(nowMs + 2_500L))

        // Subsequent arriving deltaRevs == 0 packets while parked continue reporting explicit 0.0 m/s
        val parked = tracker.processWheel(
            cumulativeWheelRevolutions = 102L,
            wheelEventTime = 2151L,
            calibrationFactor = cal,
            nowMs = nowMs + 3_500L
        )
        assertEquals(CscRevolutionTracker.WheelStatus.IDENTICAL_TICK_ZEROED, parked.status)
        assertEquals(0.0, parked.speedMps, 0.0)
        assertNull(parked.paceSpm)

        // Restarting wheel recovers immediately with exact speed and distance
        val restarted = tracker.processWheel(
            cumulativeWheelRevolutions = 103L,
            wheelEventTime = 3175L,
            calibrationFactor = cal,
            nowMs = nowMs + 4_500L
        )
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, restarted.status)
        assertEquals(cal, restarted.speedMps, 1e-6)
        assertEquals(cal, restarted.deltaDistanceMeters, 1e-6)
    }

    @Tst("TST-SEN-048.2")
    @Test
    fun testWheel_steadyLowSpeedClimbing1_5Mps_noSawtoothNoPrematureZeroAndDistanceIntact_tstSen048_2() {
        val tracker = CscRevolutionTracker(wheelTimeResolution = 1024)
        val cal = 2.136
        val revTicks = 1458L // 1458 / 1024 = 1.4238 s => 2.136 / 1.4238 = 1.5002 m/s
        val revMs = 1_424L
        var eventTime = 1_000L
        var revs = 50L
        var nowMs = 20_000L
        var accumulatedDistance = 0.0

        // Initial baseline + first moving rev at 1.50 m/s
        tracker.processWheel(revs, eventTime, cal, nowMs)
        revs++
        eventTime = (eventTime + revTicks) and 0xFFFFL
        nowMs += revMs
        val first = tracker.processWheel(revs, eventTime, cal, nowMs)
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, first.status)
        assertEquals(1.50, first.speedMps, 0.01)
        accumulatedDistance += first.deltaDistanceMeters

        // Case A: 1 Hz interleaved deltaRevs == 0 notifications over 6 steady climbing revolutions
        repeat(6) {
            // Interleaved deltaRevs == 0 packet at +1.0 s (well below 1.25 * 1.424 = 1.780 s)
            val midPacket = tracker.processWheel(revs, eventTime, cal, nowMs + 1_000L)
            assertEquals("Steady 1.5 m/s climb must not decay or zero at +1.0 s", CscRevolutionTracker.WheelStatus.NO_UPDATE, midPacket.status)
            assertEquals(0.0, midPacket.deltaDistanceMeters, 0.0)

            // Next on-schedule revolution at +1.424 s
            revs++
            eventTime = (eventTime + revTicks) and 0xFFFFL
            nowMs += revMs
            val revPacket = tracker.processWheel(revs, eventTime, cal, nowMs)
            assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, revPacket.status)
            assertEquals(1.50, revPacket.speedMps, 0.01)
            assertEquals(cal, revPacket.deltaDistanceMeters, 1e-6)
            accumulatedDistance += revPacket.deltaDistanceMeters
        }

        // Case B: High-rate 4 Hz sensor sending 5 consecutive deltaRevs == 0 packets within 1.25 s
        for (step in 1..5) {
            val highRateIdle = tracker.processWheel(revs, eventTime, cal, nowMs + step * 250L)
            assertEquals(
                "4 Hz steady 1.5 m/s climb must NOT prematurely zero on packet #$step at ${step * 250} ms",
                CscRevolutionTracker.WheelStatus.NO_UPDATE,
                highRateIdle.status
            )
            assertEquals(0.0, highRateIdle.deltaDistanceMeters, 0.0)
        }
        revs++
        eventTime = (eventTime + revTicks) and 0xFFFFL
        nowMs += revMs
        val postHighRate = tracker.processWheel(revs, eventTime, cal, nowMs)
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, postHighRate.status)
        assertEquals(1.50, postHighRate.speedMps, 0.01)
        accumulatedDistance += postHighRate.deltaDistanceMeters

        // Total distance must match exact 8 revolutions with zero drift
        assertEquals(8.0 * cal, accumulatedDistance, 1e-6)
        assertEquals(8.0 * cal, postHighRate.distanceMeters, 1e-6)
    }

    @Tst("TST-SEN-048.3")
    @Test
    fun testWheel_decayEdgeCases_uint16RolloverCircumferenceChangeAndCrankIsolation_tstSen048_3() {
        val cscTracker = CscRevolutionTracker(wheelTimeResolution = 1024)
        var nowMs = 50_000L

        // 1. UINT16 event-time rollover (65000 -> 500, timeDiff = 1036 ticks = 1.0117 s, +2 revs = 4.222 m/s) into braking decay
        cscTracker.processWheel(100L, 65000L, 2.136, nowMs)
        nowMs += 1_012L
        val wrapped = cscTracker.processWheel(102L, 500L, 2.136, nowMs)
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, wrapped.status)
        assertEquals(4.2225, wrapped.speedMps, 0.01)

        val decayAt1s = cscTracker.processWheel(102L, 500L, 2.136, nowMs + 1_000L)
        assertEquals(CscRevolutionTracker.WheelStatus.DECAYED, decayAt1s.status)
        assertTrue(decayAt1s.speedMps <= 2.1)

        // 2. Dynamic circumference increase mid-stop (2.136 -> 2.35 m) MUST remain monotonically non-increasing
        val afterLargerCal = cscTracker.processWheel(102L, 500L, 2.35, nowMs + 1_100L)
        assertEquals(CscRevolutionTracker.WheelStatus.DECAYED, afterLargerCal.status)
        assertTrue(
            "Larger circumference mid-stop must never raise decayed speed (${afterLargerCal.speedMps} vs ${decayAt1s.speedMps})",
            afterLargerCal.speedMps <= decayAt1s.speedMps
        )

        // Dynamic circumference decrease mid-stop (2.35 -> 1.80 m) and invalid circumference (0.0 / NaN)
        val afterSmallerCal = cscTracker.processWheel(102L, 500L, 1.80, nowMs + 1_500L)
        assertEquals(CscRevolutionTracker.WheelStatus.DECAYED, afterSmallerCal.status)
        assertTrue(afterSmallerCal.speedMps < afterLargerCal.speedMps)

        assertEquals(
            CscRevolutionTracker.WheelStatus.NO_UPDATE,
            cscTracker.processWheel(102L, 500L, 0.0, nowMs + 1_800L).status
        )
        assertEquals(
            CscRevolutionTracker.WheelStatus.NO_UPDATE,
            cscTracker.processWheel(102L, 500L, Double.NaN, nowMs + 1_900L).status
        )
        // At >= 2.5 s, zeroing still triggers cleanly even with invalid calibrationFactor
        val zeroedAt2_5s = cscTracker.processWheel(102L, 500L, 0.0, nowMs + 2_500L)
        assertEquals(CscRevolutionTracker.WheelStatus.IDENTICAL_TICK_ZEROED, zeroedAt2_5s.status)
        assertEquals(0.0, zeroedAt2_5s.speedMps, 0.0)

        // 3. Crank channel (processCrank) remains completely unaffected by wheel decay
        cscTracker.processCrank(10L, 1000L)
        val crankMoving = cscTracker.processCrank(13L, 3048L) // 3 revs in 2 s = 90 rpm
        assertEquals(CscRevolutionTracker.CrankStatus.COMPUTED, crankMoving.status)
        assertEquals(90.0, crankMoving.cadenceRpm, 1e-6)
        repeat(3) {
            assertEquals(CscRevolutionTracker.CrankStatus.NO_UPDATE, cscTracker.processCrank(13L, 3048L).status)
        }
        val crankZero = cscTracker.processCrank(13L, 3048L)
        assertEquals(CscRevolutionTracker.CrankStatus.IDENTICAL_TICK_ZEROED, crankZero.status)
        assertEquals(0.0, crankZero.cadenceRpm, 0.0)

        // 4. Stalled-notification evaluateWheelDecay on CPS 2048 Hz tracker respects 1.60 s cadence grace & cliff-free taper
        val cpsTracker = CscRevolutionTracker(wheelTimeResolution = 2048)
        var cpsNowMs = 80_000L
        cpsTracker.processWheel(20L, 1000L, 2.136, cpsNowMs)
        cpsNowMs += 1_124L
        val cpsMoving = cpsTracker.processWheel(22L, 3302L, 2.136, cpsNowMs) // 2 revs / (2302/2048 s) ~= 3.8006 m/s
        assertEquals(
            "Stalled evaluation at +1.0 s (no packet) must stay NO_UPDATE inside 1.60 s cadence grace",
            CscRevolutionTracker.WheelStatus.NO_UPDATE,
            cpsTracker.evaluateWheelDecay(2.136, cpsNowMs + 1_000L).status
        )
        assertEquals(
            "Stalled evaluation at +1.45 s (no packet) must stay NO_UPDATE inside 1.60 s cadence grace",
            CscRevolutionTracker.WheelStatus.NO_UPDATE,
            cpsTracker.evaluateWheelDecay(2.136, cpsNowMs + 1_450L).status
        )
        val firstWakeDelayMs = cpsTracker.nextWheelDecayDelayMs(cpsNowMs)
        assertTrue("First stalled wakeup delay ($firstWakeDelayMs ms) must be >= 1601 ms", firstWakeDelayMs >= 1_601L)
        val stalledFirstWake = cpsTracker.evaluateWheelDecay(2.136, cpsNowMs + firstWakeDelayMs)
        assertEquals(CscRevolutionTracker.WheelStatus.DECAYED, stalledFirstWake.status)
        assertTrue(
            "First post-grace wakeup (${stalledFirstWake.speedMps}) must decay smoothly below ${cpsMoving.speedMps} m/s",
            stalledFirstWake.speedMps < cpsMoving.speedMps
        )
        assertTrue("First post-grace wakeup must not cliff to C/dt (~1.33 m/s)", stalledFirstWake.speedMps > 3.50)
        val stalled2s = cpsTracker.evaluateWheelDecay(2.136, cpsNowMs + 2_000L)
        assertEquals(CscRevolutionTracker.WheelStatus.DECAYED, stalled2s.status)
        assertTrue("Stalled speed at 2.0 s (${stalled2s.speedMps}) must decay monotonically below first wake", stalled2s.speedMps < stalledFirstWake.speedMps)
        assertTrue("Stalled speed at 2.0 s must remain >= 0.5 m/s before zero timeout", stalled2s.speedMps >= 0.5)
        val stalled2_5s = cpsTracker.evaluateWheelDecay(2.136, cpsNowMs + 2_500L)
        assertEquals(CscRevolutionTracker.WheelStatus.IDENTICAL_TICK_ZEROED, stalled2_5s.status)
        assertEquals(0.0, stalled2_5s.speedMps, 0.0)
        assertEquals(CscRevolutionTracker.NO_DECAY_TIMER_MS, cpsTracker.nextWheelDecayDelayMs(cpsNowMs + 2_500L))
    }

    @Tst("TST-SEN-048.4")
    @Test
    fun testWheel_steady1HzHighSpeedWithJitter_noMidIntervalDecayAndCadenceGraceAdapts_tstSen048_4() {
        val cal = 2.136
        val jitterPatternMs = longArrayOf(-150L, 150L, -120L, 140L, -90L, 150L, 0L, -150L, 130L, -100L)

        // 1. Steady 60 s at 5.7 m/s (~20.5 km/h) and 10.0 m/s (36 km/h) on 1 Hz with +/-150 ms jitter (gaps up to 1300 ms)
        for (targetSpeedMps in listOf(5.7, 10.0)) {
            val tracker = CscRevolutionTracker(wheelTimeResolution = 1024)
            var revs = 100L
            var hwTime = 1_000L
            var exactRevs = 0.0
            var prevArrivalMs = 10_000L
            var lastComputedSpeed = targetSpeedMps
            tracker.processWheel(revs, hwTime, cal, prevArrivalMs)

            for (sec in 1..60) {
                val arrivalMs = 10_000L + sec * 1_000L + jitterPatternMs[(sec - 1) % jitterPatternMs.size]
                val gapMs = arrivalMs - prevArrivalMs
                if (sec > 1) {
                    val delayMs = tracker.nextWheelDecayDelayMs(prevArrivalMs)
                    assertTrue(
                        "Scheduled decay delay ($delayMs ms) at $targetSpeedMps m/s must exceed 1 Hz jitter gap ($gapMs ms)",
                        delayMs > gapMs
                    )
                    assertEquals(
                        "Mid-interval +500 ms timer check at $targetSpeedMps m/s must be NO_UPDATE",
                        CscRevolutionTracker.WheelStatus.NO_UPDATE,
                        tracker.evaluateWheelDecay(cal, prevArrivalMs + 500L).status
                    )
                    assertEquals(
                        "Pre-packet check at ${gapMs - 1} ms at $targetSpeedMps m/s must be NO_UPDATE",
                        CscRevolutionTracker.WheelStatus.NO_UPDATE,
                        tracker.evaluateWheelDecay(cal, arrivalMs - 1L).status
                    )
                }

                exactRevs += targetSpeedMps / cal
                val nextRevs = 100L + exactRevs.toLong()
                val revDiff = nextRevs - revs
                val hwDeltaTicks = kotlin.math.round((revDiff * cal / targetSpeedMps) * 1024.0).toLong()
                revs = nextRevs
                hwTime = (hwTime + hwDeltaTicks) and 0xFFFFL
                val update = tracker.processWheel(revs, hwTime, cal, arrivalMs)
                assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, update.status)
                assertEquals(
                    "Reported speed at $targetSpeedMps m/s (sec=$sec) must stay within +/-0.1 m/s",
                    targetSpeedMps,
                    update.speedMps,
                    0.1
                )
                lastComputedSpeed = update.speedMps
                prevArrivalMs = arrivalMs
            }

            // Braking from steady high speed: NO_UPDATE at +1.0 s/+1.45 s, cliff-free smooth DECAYED after >= 1.60 s, 0.0 by 2.5 s
            assertEquals(CscRevolutionTracker.WheelStatus.NO_UPDATE, tracker.evaluateWheelDecay(cal, prevArrivalMs + 1_000L).status)
            assertEquals(CscRevolutionTracker.WheelStatus.NO_UPDATE, tracker.evaluateWheelDecay(cal, prevArrivalMs + 1_450L).status)
            val wakeDelayMs = tracker.nextWheelDecayDelayMs(prevArrivalMs)
            assertTrue("Post-cruise wakeup delay ($wakeDelayMs ms) must be >= 1601 ms", wakeDelayMs >= 1_601L)
            val firstDecay = tracker.evaluateWheelDecay(cal, prevArrivalMs + wakeDelayMs)
            assertEquals(CscRevolutionTracker.WheelStatus.DECAYED, firstDecay.status)
            assertTrue("First post-grace wakeup (${firstDecay.speedMps}) must decay below last computed ($lastComputedSpeed)", firstDecay.speedMps < lastComputedSpeed)
            assertTrue("First post-grace wakeup must taper smoothly from $targetSpeedMps m/s without C/dt cliff", firstDecay.speedMps > targetSpeedMps * 0.90)
            val at2s = tracker.evaluateWheelDecay(cal, prevArrivalMs + 2_000L)
            assertEquals(CscRevolutionTracker.WheelStatus.DECAYED, at2s.status)
            assertTrue("Stalled speed at 2.0 s (${at2s.speedMps}) must decay monotonically below first wakeup", at2s.speedMps < firstDecay.speedMps)
            assertTrue("Stalled speed at 2.0 s must remain >= 0.5 m/s before zero timeout", at2s.speedMps >= 0.5)
            val at2_5s = tracker.evaluateWheelDecay(cal, prevArrivalMs + 2_500L)
            assertEquals(CscRevolutionTracker.WheelStatus.IDENTICAL_TICK_ZEROED, at2_5s.status)
            assertEquals(0.0, at2_5s.speedMps, 0.0)
        }

        // 2. EWMA cadence adaptation (1.25 s nominal -> delay > 1800 ms, capped <= 2001 ms), pause resume, & IGNORED/reset cleanup
        val slowCadence = CscRevolutionTracker(wheelTimeResolution = 1024)
        var tMs = 50_000L
        var r = 10L
        var hw = 1_000L
        slowCadence.processWheel(r, hw, cal, tMs)
        repeat(10) {
            tMs += 1_250L
            r += 3L
            hw = (hw + 1_280L) and 0xFFFFL
            assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, slowCadence.processWheel(r, hw, cal, tMs).status)
        }
        val adaptedDelay = slowCadence.nextWheelDecayDelayMs(tMs)
        assertTrue("1.25 s cadence EWMA must adapt delay in 1801..2001 ms (got $adaptedDelay ms)", adaptedDelay in 1_801L..2_001L)

        // Long 20 s pause gap ignored by EWMA, but lastWheelPacketTimestampMs advances so subsequent 1.25 s packets track cleanly
        tMs += 20_000L
        r += 3L
        hw = (hw + 1_280L) and 0xFFFFL
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, slowCadence.processWheel(r, hw, cal, tMs).status)
        assertEquals("Long pause must not distort EWMA delay", adaptedDelay, slowCadence.nextWheelDecayDelayMs(tMs))

        // IGNORED_OUT_OF_RANGE resets cadence without mutating EWMA first
        tMs += 1_450L
        assertEquals(
            CscRevolutionTracker.WheelStatus.IGNORED_OUT_OF_RANGE,
            slowCadence.processWheel(r + 15_000L, (hw + 1_024L) and 0xFFFFL, cal, tMs).status
        )
        tMs += 1_000L
        val recovered = slowCadence.processWheel(r + 15_003L, (hw + 2_048L) and 0xFFFFL, cal, tMs)
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, recovered.status)
        assertEquals(
            "IGNORED_OUT_OF_RANGE must restore default 1601 ms grace",
            1_601L,
            slowCadence.nextWheelDecayDelayMs(tMs)
        )

        // reset() restores default cadence cleanly
        slowCadence.reset()
        slowCadence.processWheel(10L, 1_000L, cal, 90_000L)
        slowCadence.processWheel(13L, 2_024L, cal, 91_000L)
        assertEquals(1_601L, slowCadence.nextWheelDecayDelayMs(91_000L))
    }

    @Tst("TST-SEN-048.4")
    @Test
    fun testWheel_40Kmh1_45sBleGapAndSmoothStalledTaper_noCliffAndZeroesAt2_5s_tstSen048_4() {
        val tracker = CscRevolutionTracker(wheelTimeResolution = 1024)
        val cal = 2.136
        val speed40KmhMps = 40.0 / 3.6 // 11.1111 m/s
        var revs = 1_000L
        var hwTime = 2_000L
        var nowMs = 50_000L
        var exactRevs = 0.0
        tracker.processWheel(revs, hwTime, cal, nowMs)

        // 1. Reproduce 2026-12-23_144346 CYCPLUS ~989 ms cadence with periodic 1.45-1.482 s BLE beat gaps at 40 km/h
        for (pkt in 1..102) {
            val gapMs = if (pkt % 50 == 0) 1_482L else 989L
            if (pkt > 1) {
                val scheduledDelayMs = tracker.nextWheelDecayDelayMs(nowMs)
                if (pkt < 50) {
                    assertEquals("Steady 989 ms cadence must enforce 1601 ms floor", 1_601L, scheduledDelayMs)
                } else {
                    assertTrue("Cadence-adapted delay ($scheduledDelayMs ms) must stay in 1601..2001 ms", scheduledDelayMs in 1_601L..2_001L)
                }
                assertEquals(
                    "40 km/h 1.45 s BLE gap (pkt=$pkt) must stay NO_UPDATE without 5.67 km/h cliff",
                    CscRevolutionTracker.WheelStatus.NO_UPDATE,
                    tracker.evaluateWheelDecay(cal, nowMs + 1_450L).status
                )
                if (gapMs > 1_450L) {
                    assertEquals(
                        "40 km/h 1.482 s BLE gap (pkt=$pkt) must stay NO_UPDATE inside 1.60 s grace",
                        CscRevolutionTracker.WheelStatus.NO_UPDATE,
                        tracker.evaluateWheelDecay(cal, nowMs + gapMs - 1L).status
                    )
                }
            }
            nowMs += gapMs
            exactRevs += (speed40KmhMps * (gapMs / 1000.0)) / cal
            val nextRevs = 1_000L + exactRevs.toLong()
            val revDiff = nextRevs - revs
            val hwDeltaTicks = kotlin.math.round((revDiff * cal / speed40KmhMps) * 1024.0).toLong()
            revs = nextRevs
            hwTime = (hwTime + hwDeltaTicks) and 0xFFFFL
            val upd = tracker.processWheel(revs, hwTime, cal, nowMs)
            assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, upd.status)
            assertEquals(speed40KmhMps, upd.speedMps, 0.1)
        }

        // 2. Past cadence grace without arriving packets: pure stalled-timer tapers smoothly from ~11.11 m/s (NO C/dt cliff!) and zeroes at 2.5 s
        val postCruiseWakeMs = tracker.nextWheelDecayDelayMs(nowMs)
        assertTrue("Post-cruise wake ($postCruiseWakeMs ms) must be >= 1601 ms", postCruiseWakeMs in 1_601L..2_001L)
        val atFirstWake = tracker.evaluateWheelDecay(cal, nowMs + postCruiseWakeMs)
        assertEquals(CscRevolutionTracker.WheelStatus.DECAYED, atFirstWake.status)
        assertTrue("First post-grace decay (${atFirstWake.speedMps}) must not cliff to C/dt (~1.33 m/s)", atFirstWake.speedMps > 11.0)
        assertTrue(atFirstWake.speedMps < speed40KmhMps + 0.1)
        val at2_00s = tracker.evaluateWheelDecay(cal, nowMs + 2_000L)
        assertEquals(CscRevolutionTracker.WheelStatus.DECAYED, at2_00s.status)
        assertTrue("2.00 s stalled decay (${at2_00s.speedMps}) must taper quadratically (~8.5..10.0 m/s)", at2_00s.speedMps in 8.0..10.2)
        assertTrue(at2_00s.speedMps < atFirstWake.speedMps)
        val at2_50s = tracker.evaluateWheelDecay(cal, nowMs + 2_500L)
        assertEquals(CscRevolutionTracker.WheelStatus.IDENTICAL_TICK_ZEROED, at2_50s.status)
        assertEquals(0.0, at2_50s.speedMps, 0.0)
        assertNull(at2_50s.paceSpm)
        assertEquals(CscRevolutionTracker.NO_DECAY_TIMER_MS, tracker.nextWheelDecayDelayMs(nowMs + 2_500L))

        // 3. Mixed arriving revDiff==0 -> stalled timer preserves zero-rev C/dt monotonicity without upward jump
        val mixed = CscRevolutionTracker(wheelTimeResolution = 1024)
        var tMixed = 200_000L
        mixed.processWheel(10L, 1_000L, cal, tMixed)
        tMixed += 1_000L
        val moving = mixed.processWheel(15L, 2_024L, cal, tMixed) // ~10.68 m/s
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, moving.status)
        val arriving1s = mixed.processWheel(15L, 2_024L, cal, tMixed + 1_000L)
        assertEquals(CscRevolutionTracker.WheelStatus.DECAYED, arriving1s.status)
        assertTrue("Arriving revDiff==0 at 1.0 s must enforce C/dt <= 2.1 m/s", arriving1s.speedMps <= 2.1)
        val stalledFollowUp1_6s = mixed.evaluateWheelDecay(cal, tMixed + 1_600L)
        assertEquals(CscRevolutionTracker.WheelStatus.DECAYED, stalledFollowUp1_6s.status)
        assertTrue(
            "Stalled follow-up after arriving zero-rev proof must stay monotonic <= 1.1 m/s (got ${stalledFollowUp1_6s.speedMps})",
            stalledFollowUp1_6s.speedMps <= 1.1 && stalledFollowUp1_6s.speedMps < arriving1s.speedMps
        )
        val stalledFollowUp2_5s = mixed.evaluateWheelDecay(cal, tMixed + 2_500L)
        assertEquals(CscRevolutionTracker.WheelStatus.IDENTICAL_TICK_ZEROED, stalledFollowUp2_5s.status)
        assertEquals(0.0, stalledFollowUp2_5s.speedMps, 0.0)
    }

    // REQ-SEN-040.2 / TST-SEN-040.2: Lower-envelope hardware wheelEventTime alignment, rollover re-anchor & post-out-of-range recovery
    @Tst("TST-SEN-040.2")
    @Test
    fun testWheelEventClockAlignment_eliminatesBleDeliveryJitterAndReanchorsAfterStopRollover_tstSen040_2() {
        val csc = CscRevolutionTracker(wheelTimeResolution = 1024)
        val cal = 2.136

        // 1. Baseline at hw=1000 ticks, now=10_000 ms
        val init = csc.processWheel(100L, 1000L, cal, nowMs = 10_000L)
        assertEquals(CscRevolutionTracker.WheelStatus.INITIAL_BASELINE, init.status)
        assertEquals(CscRevolutionTracker.NO_EVENT_TIMESTAMP, init.eventTimestampMonoMs)

        // 2. Prompt packet: +1.0 s hw (+1024 ticks), arrives at 11_000 ms -> aligned == 11_000 ms
        val p1 = csc.processWheel(103L, 2024L, cal, nowMs = 11_000L)
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, p1.status)
        assertEquals(11_000L, p1.eventTimestampMonoMs)

        // 3. Delayed CYCPLUS burst: +1.0 s hw (+1024 ticks), delayed by 2.4 s (arrives at 14_400 ms)
        // Lower-envelope offset rejects the 2.4 s arrival delay -> aligned stays near 12_000 ms (<= nowMs)!
        val p2 = csc.processWheel(106L, 3048L, cal, nowMs = 14_400L)
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, p2.status)
        assertTrue(
            "Delayed BLE burst must align to hardware event time (~12_000 ms), got ${p2.eventTimestampMonoMs}",
            p2.eventTimestampMonoMs in 11_999L..12_005L
        )
        assertTrue("Aligned timestamp must remain causal (<= nowMs)", p2.eventTimestampMonoMs <= 14_400L)

        // 4. Prompt catch-up packet: +1.0 s hw (+1024 ticks), arrives at 14_420 ms -> aligned ~13_000 ms, strictly monotonic
        val p3 = csc.processWheel(109L, 4072L, cal, nowMs = 14_420L)
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, p3.status)
        assertTrue(p3.eventTimestampMonoMs in 12_999L..13_005L)
        assertTrue(p3.eventTimestampMonoMs >= p2.eventTimestampMonoMs)

        // 5. Lower-latency arrival snaps offset down while preserving monotonicity (aligned == nowMs)
        val p4 = csc.processWheel(112L, 5096L, cal, nowMs = 13_950L)
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, p4.status)
        assertEquals(13_950L, p4.eventTimestampMonoMs)
        assertTrue(p4.eventTimestampMonoMs >= p3.eventTimestampMonoMs)

        // 6. Stop > 64 s (UINT16 rollover: 70 s elapsed in wall monotonic clock, +6 s mod 64 s in hw ticks)
        val postStop = csc.processWheel(114L, (5096L + 6144L) and 0xFFFFL, cal, nowMs = 83_950L)
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, postStop.status)
        assertEquals("Offset jump > 5 s must re-anchor cleanly after > 64 s stop", 83_950L, postStop.eventTimestampMonoMs)

        // 7. IGNORED_OUT_OF_RANGE clears aligner (while keeping lastWheelRevolutionsValid=true),
        // and the very next valid packet MUST re-initialize inside computeWheelDelta() instead of staying -1L!
        val bad = csc.processWheel(114L + 15_000L, (11240L + 1024L) and 0xFFFFL, cal, nowMs = 85_000L)
        assertEquals(CscRevolutionTracker.WheelStatus.IGNORED_OUT_OF_RANGE, bad.status)
        assertEquals(CscRevolutionTracker.NO_EVENT_TIMESTAMP, bad.eventTimestampMonoMs)

        val recovered = csc.processWheel(114L + 15_003L, (12264L + 1024L) and 0xFFFFL, cal, nowMs = 86_000L)
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, recovered.status)
        assertEquals("First valid packet after IGNORED_OUT_OF_RANGE must re-init aligner", 86_000L, recovered.eventTimestampMonoMs)

        val afterRecovered = csc.processWheel(114L + 15_006L, (13288L + 1024L) and 0xFFFFL, cal, nowMs = 89_000L)
        assertEquals(CscRevolutionTracker.WheelStatus.COMPUTED, afterRecovered.status)
        assertTrue(
            "Subsequent delayed packet after recovery must track hardware clock (~87_000 ms), got ${afterRecovered.eventTimestampMonoMs}",
            afterRecovered.eventTimestampMonoMs in 86_999L..87_005L
        )

        // 8. CPS 2048 Hz resolution alignment & reset() parity
        val cps = CscRevolutionTracker(wheelTimeResolution = 2048)
        cps.processWheel(50L, 1000L, cal, nowMs = 50_000L)
        val cpsP1 = cps.processWheel(53L, 3048L, cal, nowMs = 51_000L) // +1.0 s @ 2048 Hz
        assertEquals(51_000L, cpsP1.eventTimestampMonoMs)
        val cpsDelayed = cps.processWheel(56L, 5096L, cal, nowMs = 54_500L) // +1.0 s hw, +2.5 s BLE delay
        assertTrue(cpsDelayed.eventTimestampMonoMs in 51_999L..52_005L)
        cps.reset()
        assertEquals(CscRevolutionTracker.WheelStatus.INITIAL_BASELINE, cps.processWheel(56L, 5096L, cal, 60_000L).status)
        assertEquals(61_000L, cps.processWheel(59L, 7144L, cal, 61_000L).eventTimestampMonoMs)
    }
}
