/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.banalservice.odometry

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class KinematicDistanceIntegratorTest {

    @Test
    @Tst("TST-FIL-074.1")
    fun testGyroAndLocationTailOverlapClip_eliminatesDoubleCountingAndSupportsGyroFree_tstFil074_1() {
        val integrator = KinematicDistanceIntegrator()
        // 50-Hz gyro up to t = 1985 ms at 2.0 m/s
        integrator.onKinematicStep(2.0, 0.020, 1_965L, isStationary = false, suppressReservoir = false, isPaused = false)
        integrator.onKinematicStep(2.0, 0.020, 1_985L, isStationary = false, suppressReservoir = false, isPaused = false)
        // GNSS arrives at t = 2000 ms -> tail = 15 ms (0.030 m)
        integrator.advanceToLocationEpoch(2.0, 2_000L, isStationary = false, suppressReservoir = false, isPaused = false)
        val flushedAt2000 = integrator.consumePendingDistance(2_000L)
        assertEquals("20 ms + 20 ms + 15 ms tail at 2.0 m/s = 0.110 m", 0.110, flushedAt2000, 1e-6)

        // Next gyro arrives at t = 2005 ms reporting dtSec = 0.020 s (1985..2005) -> MUST clip to 0.005 s (0.010 m)!
        val gapFlush = integrator.onKinematicStep(
            2.0, 0.020, 2_005L, isStationary = false, suppressReservoir = false, isPaused = false
        )
        assertEquals(0.0, gapFlush, 1e-9)
        assertEquals(
            "Post-tail gyro step must clip overlap to exact 5 ms (0.010 m)",
            0.010,
            integrator.currentPendingDistanceMeters(),
            1e-6
        )

        // Subsequent normal 20 ms gyro step at t = 2025 ms uses full 0.020 s (0.040 m)
        integrator.onKinematicStep(2.0, 0.020, 2_025L, isStationary = false, suppressReservoir = false, isPaused = false)
        assertEquals(0.050, integrator.currentPendingDistanceMeters(), 1e-6)

        // Pure gyro-free 1-Hz GNSS-only integration
        val gyroFree = KinematicDistanceIntegrator()
        gyroFree.advanceToLocationEpoch(3.0, 1_000L, isStationary = false, suppressReservoir = false, isPaused = false)
        assertEquals("First anchor emits 0 m", 0.0, gyroFree.consumePendingDistance(1_000L), 1e-9)
        gyroFree.advanceToLocationEpoch(3.0, 2_000L, isStationary = false, suppressReservoir = false, isPaused = false)
        assertEquals("1-s gyro-free interval at 3.0 m/s = 3.0 m", 3.0, gyroFree.consumePendingDistance(2_000L), 1e-6)
    }

    @Test
    @Tst("TST-FIL-074.1")
    fun testOpenSkyLongitudinalReservoir_clampsBleedsAndBlocks6BWheelAndPostPause_tstFil074_1() {
        val integrator = KinematicDistanceIntegrator()
        // Deposit +10 m North while heading North (PI/2) on clean open-sky acc = 6 m
        integrator.recordLongitudinalInnovation(
            dEastM = 5.0, dNorthM = 10.0, headingRad = PI / 2.0, accuracyMeters = 6.0,
            isStationary = false, suppressReservoir = false, usedDirectedBaseline6B = false,
            allowCatchUp = true, isPaused = false
        )
        assertEquals("Lateral dEast must not enter reservoir; dLong = +10.0 m", 10.0, integrator.currentReservoirMeters(), 1e-6)

        // Clamp upper bound at +25 m and lower bound at -15 m
        integrator.recordLongitudinalInnovation(
            dEastM = 0.0, dNorthM = 50.0, headingRad = PI / 2.0, accuracyMeters = 5.0,
            isStationary = false, suppressReservoir = false, usedDirectedBaseline6B = false,
            allowCatchUp = true, isPaused = false
        )
        assertEquals(25.0, integrator.currentReservoirMeters(), 1e-6)

        // Suppressed when heavy-canopy Part 6B (>= 13 m), uncorroborated acc > 10 m, wheel active/stale-held, or allowCatchUp == false
        integrator.recordLongitudinalInnovation(
            0.0, -40.0, PI / 2.0, 13.0, false, suppressReservoir = false, usedDirectedBaseline6B = true, allowCatchUp = true, isPaused = false
        )
        integrator.recordLongitudinalInnovation(
            0.0, -40.0, PI / 2.0, 12.0, false, suppressReservoir = false, usedDirectedBaseline6B = false, allowCatchUp = true, isPaused = false
        )
        integrator.recordLongitudinalInnovation(
            0.0, -40.0, PI / 2.0, 6.0, false, suppressReservoir = true, usedDirectedBaseline6B = false, allowCatchUp = true, isPaused = false
        )
        integrator.recordLongitudinalInnovation(
            0.0, -40.0, PI / 2.0, 6.0, false, suppressReservoir = false, usedDirectedBaseline6B = false, allowCatchUp = false, isPaused = false
        )
        assertEquals("Suppressed deposits must not alter reservoir", 25.0, integrator.currentReservoirMeters(), 1e-6)

        // Bleed capped at +25% of baseStep (4.0 m -> +1.0 m bleed -> 5.0 m total)
        integrator.onKinematicStep(4.0, 1.0, 1_000L, isStationary = false, suppressReservoir = false, isPaused = false)
        assertEquals(5.0, integrator.consumePendingDistance(1_000L), 1e-6)
        assertEquals(24.0, integrator.currentReservoirMeters(), 1e-6)

        // Wheel-suppressed step does NOT bleed reservoir
        integrator.onKinematicStep(4.0, 1.0, 2_000L, isStationary = false, suppressReservoir = true, isPaused = false)
        assertEquals(4.0, integrator.consumePendingDistance(2_000L), 1e-6)
        assertEquals(24.0, integrator.currentReservoirMeters(), 1e-6)

        // Pause/stationary clears pending & reservoir, resets timestamps (zero cross-pause dtTail), and arms 3-fix skip
        integrator.onKinematicStep(2.0, 1.0, 3_000L, isStationary = false, suppressReservoir = false, isPaused = true)
        assertEquals(0.0, integrator.currentPendingDistanceMeters(), 1e-9)
        assertEquals(0.0, integrator.currentReservoirMeters(), 1e-9)

        // First moving fix after pause (2 s later) must NOT integrate a 2 s cross-pause dtTail!
        integrator.advanceToLocationEpoch(2.0, 5_000L, isStationary = false, suppressReservoir = false, isPaused = false)
        assertEquals("Zero cross-pause dtTail leak on resume", 0.0, integrator.consumePendingDistance(5_000L), 1e-9)

        // Next 3 accepted moving fixes skip reservoir deposit; 4th deposits normally
        repeat(3) {
            integrator.recordLongitudinalInnovation(
                0.0, 8.0, PI / 2.0, 5.0, false, false, false, allowCatchUp = true, isPaused = false
            )
            assertEquals(0.0, integrator.currentReservoirMeters(), 1e-9)
        }
        integrator.recordLongitudinalInnovation(
            0.0, 8.0, PI / 2.0, 5.0, false, false, false, allowCatchUp = true, isPaused = false
        )
        assertEquals(8.0, integrator.currentReservoirMeters(), 1e-6)
    }

    @Test
    @Tst("TST-FIL-074.1")
    fun testGnssGapFlushAndInvalidInputGuards_tstFil074_1() {
        val integrator = KinematicDistanceIntegrator()
        integrator.advanceToLocationEpoch(2.5, 1_000L, isStationary = false, suppressReservoir = false, isPaused = false)
        integrator.consumePendingDistance(1_000L) // sets lastFlushTimestampMs = 1_000L

        // During GNSS silence, gyro ticks accumulate and flush once >= 1_150 ms elapsed
        var totalFlushed = 0.0
        for (k in 1..60) {
            val tMs = 1_000L + k * 20L
            totalFlushed += integrator.onKinematicStep(2.5, 0.02, tMs, false, false, false)
        }
        assertTrue("Expected smooth 1-Hz GNSS-gap flush near 2.9 m (was $totalFlushed)", totalFlushed in 2.7..3.1)

        // Non-finite, negative dt, backward timestamp, and > 5 s outage dt guarded safely
        assertEquals(0.0, integrator.onKinematicStep(Double.NaN, 0.02, 2_220L, false, false, false), 1e-9)
        assertEquals(0.0, integrator.onKinematicStep(2.5, -0.02, 2_240L, false, false, false), 1e-9)
        assertEquals(0.0, integrator.onKinematicStep(2.5, 0.02, 1_500L, false, false, false), 1e-9)
        assertEquals(0.0, integrator.onKinematicStep(2.5, 8.0, 10_240L, false, false, false), 1e-9)
        integrator.reset()
        assertEquals(0.0, integrator.currentPendingDistanceMeters(), 1e-9)
        assertEquals(0.0, integrator.currentReservoirMeters(), 1e-9)
    }

    @Test
    @Tst("TST-FIL-074.1")
    fun testGnssGapFlushAfterResetAndPostPauseWithoutPriorConsume_emitsBoundedIncrementalDistance_tstFil074_1() {
        val integrator = KinematicDistanceIntegrator()

        // 1) Immediately after reset() with NO prior consumePendingDistance(): 3.0 s at 5.0 m/s (15.0 m total)
        integrator.reset()
        var resetFlushCount = 0
        var resetFlushedTotal = 0.0
        var resetMaxFlush = 0.0
        var resetMaxPending = 0.0
        for (k in 0 until 150) {
            val tMs = 10_000L + k * 20L
            val flushed = integrator.onKinematicStep(5.0, 0.020, tMs, false, false, false)
            if (flushed > 0.0) {
                resetFlushCount++
                resetFlushedTotal += flushed
                if (flushed > resetMaxFlush) resetMaxFlush = flushed
            }
            val pending = integrator.currentPendingDistanceMeters()
            if (pending > resetMaxPending) resetMaxPending = pending
        }
        assertEquals("Expected 2 smooth ~1-Hz gap flushes over 3.0 s post-reset", 2, resetFlushCount)
        assertTrue("Each post-reset gap flush must stay bounded <= 6.0 m (was $resetMaxFlush)", resetMaxFlush <= 6.0)
        assertTrue("Pending buffer must stay bounded <= 6.0 m (was $resetMaxPending)", resetMaxPending <= 6.0)
        val resetGnssRemainder = integrator.consumePendingDistance(12_980L)
        assertTrue("Returning GNSS fix must only emit bounded sub-window remainder (was $resetGnssRemainder)", resetGnssRemainder in 3.0..3.6)
        assertEquals("Zero distance lost across initial 1.15 s window post-reset", 15.0, resetFlushedTotal + resetGnssRemainder, 1e-6)

        // 2) Immediately after onStationaryOrPaused() with NO prior consumePendingDistance(): 3.0 s at 4.0 m/s (12.0 m total)
        integrator.onStationaryOrPaused(armPostPauseHold = true)
        var pauseFlushCount = 0
        var pauseFlushedTotal = 0.0
        var pauseMaxFlush = 0.0
        var pauseMaxPending = 0.0
        for (k in 0 until 150) {
            val tMs = 20_000L + k * 20L
            val flushed = integrator.onKinematicStep(4.0, 0.020, tMs, false, false, false)
            if (flushed > 0.0) {
                pauseFlushCount++
                pauseFlushedTotal += flushed
                if (flushed > pauseMaxFlush) pauseMaxFlush = flushed
            }
            val pending = integrator.currentPendingDistanceMeters()
            if (pending > pauseMaxPending) pauseMaxPending = pending
        }
        assertEquals("Expected 2 smooth ~1-Hz gap flushes over 3.0 s post-pause", 2, pauseFlushCount)
        assertTrue("Each post-pause gap flush must stay bounded <= 4.8 m (was $pauseMaxFlush)", pauseMaxFlush <= 4.8)
        assertTrue("Pending buffer must stay bounded <= 4.8 m (was $pauseMaxPending)", pauseMaxPending <= 4.8)
        val pauseGnssRemainder = integrator.consumePendingDistance(22_980L)
        assertTrue("Returning GNSS fix post-pause must emit bounded remainder (was $pauseGnssRemainder)", pauseGnssRemainder in 2.4..2.9)
        assertEquals("Zero distance lost across initial 1.15 s window post-pause", 12.0, pauseFlushedTotal + pauseGnssRemainder, 1e-6)
    }

    @Test
    @Tst("TST-FIL-081.1")
    fun testShouldForceOutageZupt_enforcesStationary4sAndUncorroborated10sWhilePreservingWheelAndLocomotion_tstFil081_1() {
        val lastGnssMs = 10_000L

        // 1. Stationary pinning enforces STATIONARY_OUTAGE_GNSS_TIMEOUT_MS (4 s)
        org.junit.Assert.assertFalse(
            "Fresh moving GNSS within 4 s must not force stationary outage ZUPT",
            KinematicDistanceIntegrator.shouldForceOutageZupt(
                timestampMs = lastGnssMs + KinematicDistanceIntegrator.STATIONARY_OUTAGE_GNSS_TIMEOUT_MS,
                lastFreshMovingGnssTimestampMs = lastGnssMs,
                forceStationaryPinning = true,
                isAnyWheelFreshlyMoving = false,
                hasActiveLocomotionCorroboration = false
            )
        )
        assertTrue(
            "Stale GNSS > 4 s while STATIONARY must force ZUPT even if locomotion flag were stale",
            KinematicDistanceIntegrator.shouldForceOutageZupt(
                timestampMs = lastGnssMs + KinematicDistanceIntegrator.STATIONARY_OUTAGE_GNSS_TIMEOUT_MS + 1L,
                lastFreshMovingGnssTimestampMs = lastGnssMs,
                forceStationaryPinning = true,
                isAnyWheelFreshlyMoving = false,
                hasActiveLocomotionCorroboration = true
            )
        )
        assertTrue(
            "Missing prior moving GNSS (Long.MIN_VALUE) while STATIONARY must force ZUPT",
            KinematicDistanceIntegrator.shouldForceOutageZupt(
                timestampMs = 5_000L,
                lastFreshMovingGnssTimestampMs = Long.MIN_VALUE,
                forceStationaryPinning = true,
                isAnyWheelFreshlyMoving = false,
                hasActiveLocomotionCorroboration = false
            )
        )
        assertTrue(
            "Backward timestamp relative to lastFreshMovingGnssTimestampMs must treat GNSS as not fresh",
            KinematicDistanceIntegrator.shouldForceOutageZupt(
                timestampMs = lastGnssMs - 1L,
                lastFreshMovingGnssTimestampMs = lastGnssMs,
                forceStationaryPinning = true,
                isAnyWheelFreshlyMoving = false,
                hasActiveLocomotionCorroboration = false
            )
        )

        // 2. Active moving wheel sensor overrides outage ZUPT unconditionally (bike tunnel preservation)
        org.junit.Assert.assertFalse(
            "Freshly moving wheel sensor must never trigger outage ZUPT",
            KinematicDistanceIntegrator.shouldForceOutageZupt(
                timestampMs = lastGnssMs + 300_000L,
                lastFreshMovingGnssTimestampMs = lastGnssMs,
                forceStationaryPinning = true,
                isAnyWheelFreshlyMoving = true,
                hasActiveLocomotionCorroboration = false
            )
        )

        // 3. Active non-stationary foot/IMU locomotion preserves underpass carry-through beyond 10 s
        org.junit.Assert.assertFalse(
            "Active walking/running locomotion must preserve underpass carry-through",
            KinematicDistanceIntegrator.shouldForceOutageZupt(
                timestampMs = lastGnssMs + 30_000L,
                lastFreshMovingGnssTimestampMs = lastGnssMs,
                forceStationaryPinning = false,
                isAnyWheelFreshlyMoving = false,
                hasActiveLocomotionCorroboration = true
            )
        )

        // 4. Non-stationary without wheel or locomotion enforces UNCORROBORATED_GNSS_STALENESS_TIMEOUT_MS (10 s)
        org.junit.Assert.assertFalse(
            "Uncorroborated brief <= 10 s GNSS dropout must not prematurely ZUPT",
            KinematicDistanceIntegrator.shouldForceOutageZupt(
                timestampMs = lastGnssMs + KinematicDistanceIntegrator.UNCORROBORATED_GNSS_STALENESS_TIMEOUT_MS,
                lastFreshMovingGnssTimestampMs = lastGnssMs,
                forceStationaryPinning = false,
                isAnyWheelFreshlyMoving = false,
                hasActiveLocomotionCorroboration = false
            )
        )
        assertTrue(
            "Uncorroborated > 10 s GNSS silence must force ZUPT",
            KinematicDistanceIntegrator.shouldForceOutageZupt(
                timestampMs = lastGnssMs + KinematicDistanceIntegrator.UNCORROBORATED_GNSS_STALENESS_TIMEOUT_MS + 1L,
                lastFreshMovingGnssTimestampMs = lastGnssMs,
                forceStationaryPinning = false,
                isAnyWheelFreshlyMoving = false,
                hasActiveLocomotionCorroboration = false
            )
        )

        // 5. Lazy overload must NOT invoke locomotion provider when wheel, stationary, or fresh <= 10 s GNSS decides
        var lazyInvocations = 0
        org.junit.Assert.assertFalse(
            KinematicDistanceIntegrator.shouldForceOutageZupt(
                timestampMs = lastGnssMs + 30_000L, lastFreshMovingGnssTimestampMs = lastGnssMs,
                forceStationaryPinning = false, isAnyWheelFreshlyMoving = true
            ) { lazyInvocations++; true }
        )
        assertTrue(
            KinematicDistanceIntegrator.shouldForceOutageZupt(
                timestampMs = lastGnssMs + 5_000L, lastFreshMovingGnssTimestampMs = lastGnssMs,
                forceStationaryPinning = true, isAnyWheelFreshlyMoving = false
            ) { lazyInvocations++; true }
        )
        org.junit.Assert.assertFalse(
            KinematicDistanceIntegrator.shouldForceOutageZupt(
                timestampMs = lastGnssMs + KinematicDistanceIntegrator.UNCORROBORATED_GNSS_STALENESS_TIMEOUT_MS,
                lastFreshMovingGnssTimestampMs = lastGnssMs,
                forceStationaryPinning = false, isAnyWheelFreshlyMoving = false
            ) { lazyInvocations++; true }
        )
        assertEquals("Locomotion lambda must be short-circuited when wheel/stationary/fresh-GNSS decides", 0, lazyInvocations)
        org.junit.Assert.assertFalse(
            KinematicDistanceIntegrator.shouldForceOutageZupt(
                timestampMs = lastGnssMs + KinematicDistanceIntegrator.UNCORROBORATED_GNSS_STALENESS_TIMEOUT_MS + 1L,
                lastFreshMovingGnssTimestampMs = lastGnssMs,
                forceStationaryPinning = false, isAnyWheelFreshlyMoving = false
            ) { lazyInvocations++; true }
        )
        assertEquals("Locomotion lambda must be invoked strictly on > 10 s non-stationary outage", 1, lazyInvocations)
    }

    @Test
    @Tst("TST-FIL-099.1")
    fun testPart6bOpenSkyAndC0TaperReservoirDepositWeightAndGuards_tstFil099_1() {
        // 1. computeReservoirDepositWeight C^0 boundaries & non-finite / invalid guards
        assertEquals(0.0, KinematicDistanceIntegrator.computeReservoirDepositWeight(Double.NaN, true), 1e-9)
        assertEquals(0.0, KinematicDistanceIntegrator.computeReservoirDepositWeight(Double.POSITIVE_INFINITY, true), 1e-9)
        assertEquals(0.0, KinematicDistanceIntegrator.computeReservoirDepositWeight(0.0, true), 1e-9)
        assertEquals(0.0, KinematicDistanceIntegrator.computeReservoirDepositWeight(-2.0, false), 1e-9)
        assertEquals(1.0, KinematicDistanceIntegrator.computeReservoirDepositWeight(3.2, false), 1e-9)
        assertEquals(1.0, KinematicDistanceIntegrator.computeReservoirDepositWeight(3.2, true), 1e-9)
        assertEquals(1.0, KinematicDistanceIntegrator.computeReservoirDepositWeight(10.0, false), 1e-9)
        assertEquals(1.0, KinematicDistanceIntegrator.computeReservoirDepositWeight(10.0, true), 1e-9)
        // C^0 taper strictly when usedDirectedBaseline6B == true across (10.0, 13.0) m
        assertEquals((13.0 - 10.2) / 3.0, KinematicDistanceIntegrator.computeReservoirDepositWeight(10.2, true), 1e-9)
        assertEquals(0.5, KinematicDistanceIntegrator.computeReservoirDepositWeight(11.5, true), 1e-9)
        assertEquals(0.0, KinematicDistanceIntegrator.computeReservoirDepositWeight(13.0, true), 1e-9)
        assertEquals(0.0, KinematicDistanceIntegrator.computeReservoirDepositWeight(15.0, true), 1e-9)
        // Uncorroborated acc > 10.0 m (usedDirectedBaseline6B == false) stays strictly blocked
        assertEquals(0.0, KinematicDistanceIntegrator.computeReservoirDepositWeight(10.01, false), 1e-9)
        assertEquals(0.0, KinematicDistanceIntegrator.computeReservoirDepositWeight(12.0, false), 1e-9)

        // 2. Open-sky + Part 6B deposits full signed dLong; C^0 taper weights (10, 13) m; negative dLong pulls reservoir down
        val integrator = KinematicDistanceIntegrator()
        integrator.recordLongitudinalInnovation(
            dEastM = 0.0, dNorthM = 4.0, headingRad = PI / 2.0, accuracyMeters = 6.0,
            isStationary = false, suppressReservoir = false, usedDirectedBaseline6B = true,
            allowCatchUp = true, isPaused = false
        )
        assertEquals("Open-sky Part 6B deposit must apply full weight 1.0", 4.0, integrator.currentReservoirMeters(), 1e-6)

        integrator.recordLongitudinalInnovation(
            dEastM = 0.0, dNorthM = 0.12, headingRad = PI / 2.0, accuracyMeters = 11.5,
            isStationary = false, suppressReservoir = false, usedDirectedBaseline6B = true,
            allowCatchUp = true, isPaused = false
        )
        assertEquals("Mid-taper 11.5 m Part 6B deposit must apply weight 0.5 (+0.06 m)", 4.06, integrator.currentReservoirMeters(), 1e-6)

        // Large degraded (10, 13) m multipath spike is symmetrically clamped to +/-MAX_PART6B_DEGRADED_DEPOSIT_M
        integrator.recordLongitudinalInnovation(
            dEastM = 0.0, dNorthM = 6.0, headingRad = PI / 2.0, accuracyMeters = 11.5,
            isStationary = false, suppressReservoir = false, usedDirectedBaseline6B = true,
            allowCatchUp = true, isPaused = false
        )
        assertEquals("Degraded 11.5 m Part 6B spike must clamp to +0.09 m", 4.15, integrator.currentReservoirMeters(), 1e-6)

        // Signed negative innovation pulls reservoir back down (anti-overshoot, symmetrically clamped)
        integrator.recordLongitudinalInnovation(
            dEastM = 0.0, dNorthM = -0.12, headingRad = PI / 2.0, accuracyMeters = 11.5,
            isStationary = false, suppressReservoir = false, usedDirectedBaseline6B = true,
            allowCatchUp = true, isPaused = false
        )
        assertEquals("Negative Part 6B dLong must decrease reservoir (-0.06 m)", 4.09, integrator.currentReservoirMeters(), 1e-6)
        integrator.recordLongitudinalInnovation(
            dEastM = 0.0, dNorthM = -6.0, headingRad = PI / 2.0, accuracyMeters = 11.5,
            isStationary = false, suppressReservoir = false, usedDirectedBaseline6B = true,
            allowCatchUp = true, isPaused = false
        )
        assertEquals("Large negative degraded Part 6B spike must clamp to -0.09 m", 4.00, integrator.currentReservoirMeters(), 1e-6)

        // 3. External speed sensor (suppressReservoir = true), heavy canopy (>= 13 m), uncorroborated (> 10 m),
        //    and canopy fallback / cold-start (allowCatchUp = false) remain strictly blocked
        integrator.recordLongitudinalInnovation(0.0, 10.0, PI / 2.0, 6.0, false, suppressReservoir = true, usedDirectedBaseline6B = true, allowCatchUp = true, isPaused = false)
        integrator.recordLongitudinalInnovation(0.0, 10.0, PI / 2.0, 11.0, false, suppressReservoir = true, usedDirectedBaseline6B = true, allowCatchUp = true, isPaused = false)
        integrator.recordLongitudinalInnovation(0.0, 10.0, PI / 2.0, 13.0, false, suppressReservoir = false, usedDirectedBaseline6B = true, allowCatchUp = true, isPaused = false)
        integrator.recordLongitudinalInnovation(0.0, 10.0, PI / 2.0, 11.0, false, suppressReservoir = false, usedDirectedBaseline6B = false, allowCatchUp = true, isPaused = false)
        integrator.recordLongitudinalInnovation(0.0, 10.0, PI / 2.0, 11.0, false, suppressReservoir = false, usedDirectedBaseline6B = true, allowCatchUp = false, isPaused = false)
        assertEquals("Blocked deposits must leave reservoir untouched", 4.00, integrator.currentReservoirMeters(), 1e-6)

        // 4. Bleed remains capped at +/-25% of baseStep (no step discontinuities)
        integrator.onKinematicStep(2.0, 1.0, 1_000L, isStationary = false, suppressReservoir = false, isPaused = false)
        assertEquals(2.5, integrator.consumePendingDistance(1_000L), 1e-6)
        assertEquals(3.5, integrator.currentReservoirMeters(), 1e-6)
    }

    @Test
    @Tst("TST-FIL-101.1")
    fun testBatched100HzGyroAndLeadingLagging1HzGnss_zeroTailOverlapWithin0Point1Pct_tstFil101_1() {
        val speedMps = 8.0
        val durationSec = 60
        val expectedMeters = speedMps * durationSec
        val leadOffsetsMs = longArrayOf(-20L, -5L, 0L, 5L, 15L, 20L)

        // Test both 100.0 Hz (10.0 ms) and Pixel 10 100.7 Hz (9.93 ms) batched bursts (1..10 samples/burst)
        for (gyroPeriodNs in longArrayOf(10_000_000L, 9_930_000L)) {
            for (gnssOffsetMs in leadOffsetsMs) {
                val integrator = KinematicDistanceIntegrator()
                val startNs = 100_000_000_000L
                val endNs = startNs + durationSec * 1_000_000_000L
                integrator.advanceToLocationEpochNs(speedMps, startNs, false, suppressReservoir = true, isPaused = false)
                var totalDist = integrator.consumePendingDistanceNs(startNs)

                var nextGyroNs = startNs + gyroPeriodNs
                var lastGyroNs = startNs
                var nextGnssSec = 1
                var burstToggle = 0

                while (nextGyroNs <= endNs || nextGnssSec <= durationSec) {
                    val gnssEpochNs = startNs + nextGnssSec * 1_000_000_000L
                    // Simulate FIFO delivery: GNSS arrives when delivered gyro is behind by gnssOffsetMs (leading) or ahead (lagging)
                    val deliveryThresholdNs = gnssEpochNs - gnssOffsetMs * 1_000_000L
                    if (nextGnssSec <= durationSec && (nextGyroNs > deliveryThresholdNs || nextGyroNs > endNs)) {
                        integrator.advanceToLocationEpochNs(speedMps, gnssEpochNs, false, suppressReservoir = true, isPaused = false)
                        totalDist += integrator.consumePendingDistanceNs(gnssEpochNs)
                        nextGnssSec++
                    } else {
                        val burstSize = 1 + (burstToggle++ % 10)
                        repeat(burstSize) {
                            if (nextGyroNs <= endNs) {
                                val dtSec = (nextGyroNs - lastGyroNs) * 1e-9
                                totalDist += integrator.onKinematicStepNs(
                                    speedMps, dtSec, nextGyroNs, false, suppressReservoir = true, isPaused = false
                                )
                                lastGyroNs = nextGyroNs
                                nextGyroNs += gyroPeriodNs
                            }
                        }
                    }
                }
                totalDist += integrator.consumePendingDistanceNs(endNs)
                val relErr = kotlin.math.abs(totalDist - expectedMeters) / expectedMeters
                assertTrue(
                    "periodNs=$gyroPeriodNs gnssOffsetMs=$gnssOffsetMs: dist=$totalDist vs expected=$expectedMeters (relErr=$relErr)",
                    relErr < 0.001
                )
            }
        }

        // Duplicate/identical-timestamp burst delivery after a GNSS tail must NEVER double-count
        val dupInt = KinematicDistanceIntegrator()
        dupInt.onKinematicStepNs(10.0, 0.010, 1_000_000_000L, false, true, false)
        dupInt.advanceToLocationEpochNs(10.0, 1_020_000_000L, false, true, false) // +20 ms tail = 0.20 m
        val firstDrain = dupInt.consumePendingDistanceNs(1_020_000_000L)
        assertEquals(0.30, firstDrain, 1e-6)
        // 4 batched samples sharing same post-tail delivery timestamp 1_025 ms -> only 5 ms integrated once (0.05 m), NEVER 35 ms!
        repeat(4) {
            dupInt.onKinematicStepNs(10.0, 0.010, 1_025_000_000L, false, true, false)
        }
        assertEquals(0.05, dupInt.consumePendingDistanceNs(1_025_000_000L), 1e-6)
    }

    @Test
    @Tst("TST-FIL-101.2")
    fun testPauseAndAutoPauseTransitions_zeroCrossGapAndStaleFifoCreep_tstFil101_2() {
        val integrator = KinematicDistanceIntegrator()
        var nowNs = 10_000_000_000L
        integrator.advanceToLocationEpochNs(6.0, nowNs, false, suppressReservoir = true, isPaused = false)
        assertEquals(0.0, integrator.consumePendingDistanceNs(nowNs), 1e-9)

        // 7 consecutive auto-pause / manual-pause cycles with stale FIFO bursts and parameterless stationary clears
        var totalPausePhantom = 0.0
        for (cycle in 1..7) {
            // Move 1 s before pause
            val moveStartNs = nowNs
            for (k in 1..100) {
                nowNs = moveStartNs + k * 10_000_000L
                integrator.onKinematicStepNs(6.0, 0.010, nowNs, false, true, false)
            }
            integrator.advanceToLocationEpochNs(6.0, nowNs, false, true, false)
            val activeDist = integrator.consumePendingDistanceNs(nowNs)
            assertEquals("Active 1 s before pause #$cycle must be exact 6.0 m", 6.0, activeDist, 1e-6)

            // Enter pause and dwell 15 s (simulating paused gyro + parameterless onStationaryOrPaused clears)
            val pauseStartNs = nowNs
            val pauseEndNs = pauseStartNs + 15_000_000_000L
            integrator.onPauseStateChangedNs(isPaused = true, freezeFloorNs = pauseStartNs)
            integrator.onKinematicStepNs(6.0, 0.010, pauseEndNs - 500_000_000L, false, true, isPaused = true, resumeFloorNs = pauseEndNs)
            // Parameterless onStationaryOrPaused() MUST preserve pauseFreezeEpochNs!
            integrator.onStationaryOrPaused(armPostPauseHold = true)

            // Resume: stale buffered FIFO gyro samples from DURING the pause (<= pauseEndNs) arrive with isPaused = false
            for (staleOffsetMs in longArrayOf(-200L, -100L, -20L, -10L, 0L)) {
                val staleNs = pauseEndNs + staleOffsetMs * 1_000_000L
                totalPausePhantom += integrator.onKinematicStepNs(
                    6.0, 0.010, staleNs, false, true, isPaused = false, resumeFloorNs = pauseEndNs
                )
            }
            // Stale pre-resume GNSS fix (< pauseEndNs) is rejected
            integrator.advanceToLocationEpochNs(6.0, pauseEndNs - 50_000_000L, false, true, isPaused = false, resumeFloorNs = pauseEndNs)
            totalPausePhantom += integrator.consumePendingDistanceNs(pauseEndNs, resumeFloorNs = pauseEndNs)

            // Exact-equality GNSS fix (epochNs == pauseEndNs) anchors cleanly with 0.0 m tail (preserving gyro-free 1st second!)
            integrator.advanceToLocationEpochNs(6.0, pauseEndNs, false, true, isPaused = false, resumeFloorNs = pauseEndNs)
            totalPausePhantom += integrator.consumePendingDistanceNs(pauseEndNs)
            nowNs = pauseEndNs
        }
        assertEquals("Zero phantom distance across all 7 pause/auto-pause gaps", 0.0, totalPausePhantom, 1e-9)

        // Verify gyro-free post-resume exact-equality anchor integrates the first 1-s interval cleanly
        val gyroFree = KinematicDistanceIntegrator()
        val resumeNs = 50_000_000_000L
        gyroFree.onStationaryOrPausedNs(armPostPauseHold = true, epochNs = resumeNs, clearPausedLatch = true)
        gyroFree.advanceToLocationEpochNs(5.0, resumeNs, false, true, false)
        assertEquals("Exact-equality post-resume anchor emits 0.0 m", 0.0, gyroFree.consumePendingDistanceNs(resumeNs), 1e-9)
        gyroFree.advanceToLocationEpochNs(5.0, resumeNs + 1_000_000_000L, false, true, false)
        assertEquals("First post-resume second on gyro-free device must emit full 5.0 m", 5.0, gyroFree.consumePendingDistanceNs(resumeNs + 1_000_000_000L), 1e-6)

        // Verify straddling first post-resume gyro step clips strictly to (epochNs - pauseFreezeEpochNs)
        val straddle = KinematicDistanceIntegrator()
        straddle.onStationaryOrPausedNs(armPostPauseHold = true, epochNs = 60_000_000_000L, clearPausedLatch = true)
        straddle.onKinematicStepNs(10.0, 0.010, 60_004_000_000L, false, true, false)
        assertEquals("Straddling step must clip to exact 4 ms (0.04 m)", 0.04, straddle.consumePendingDistanceNs(60_004_000_000L), 1e-6)
    }

    @Test
    @Tst("TST-FIL-103.3")
    fun testNonPausedStationaryPinDoesNotArmPostPauseSkip_whileRealPauseRetains3FixSkip_tstFil103_3() {
        val integrator = KinematicDistanceIntegrator()
        // 1. Non-paused stationary pin clears pending/reservoir without arming postPauseCatchUpSkipFixes = 3
        integrator.recordLongitudinalInnovation(0.0, 5.0, PI / 2.0, 6.0, false, false, false, allowCatchUp = true, isPaused = false)
        assertEquals(5.0, integrator.currentReservoirMeters(), 1e-6)
        integrator.onKinematicStepNs(0.0, 0.02, 2_000_000_000L, isStationary = true, suppressReservoir = false, isPaused = false)
        integrator.advanceToLocationEpochNs(0.0, 2_000_000_000L, isStationary = true, suppressReservoir = false, isPaused = false)
        integrator.recordLongitudinalInnovation(0.0, 0.0, PI / 2.0, 6.0, isStationary = true, suppressReservoir = false, usedDirectedBaseline6B = false, allowCatchUp = true, isPaused = false)
        assertEquals("Stationary pin must clear reservoir", 0.0, integrator.currentReservoirMeters(), 1e-9)

        // First subsequent open-sky moving fix MUST deposit immediately (0 skipped fixes)
        integrator.recordLongitudinalInnovation(0.0, 4.0, PI / 2.0, 6.0, isStationary = false, suppressReservoir = false, usedDirectedBaseline6B = false, allowCatchUp = true, isPaused = false)
        assertEquals("Non-paused stationary pin must NOT arm 3-fix post-pause skip", 4.0, integrator.currentReservoirMeters(), 1e-6)

        // 2. Real pause (isPaused = true) STILL clears reservoir and arms exact 3-fix skip
        integrator.recordLongitudinalInnovation(0.0, 0.0, PI / 2.0, 6.0, isStationary = false, suppressReservoir = false, usedDirectedBaseline6B = false, allowCatchUp = true, isPaused = true)
        assertEquals(0.0, integrator.currentReservoirMeters(), 1e-9)
        repeat(3) {
            integrator.recordLongitudinalInnovation(0.0, 4.0, PI / 2.0, 6.0, false, false, false, allowCatchUp = true, isPaused = false)
            assertEquals("Real pause must still skip fix #${it + 1} of 3", 0.0, integrator.currentReservoirMeters(), 1e-9)
        }
        integrator.recordLongitudinalInnovation(0.0, 4.0, PI / 2.0, 6.0, false, false, false, allowCatchUp = true, isPaused = false)
        assertEquals("4th fix after real pause must resume reservoir deposits", 4.0, integrator.currentReservoirMeters(), 1e-6)
    }
}
