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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Pure-JVM unit tests for [MovingSpeedHistogram] and [KinematicSportTypeDiscriminator]
 * (`ATT-8891`, `REQ-FIL-030.1`, `TST-FIL-030.1`).
 */
// Linked test specs: TST-FIL-030, TST-FIL-046, TST-FIL-047, TST-FIL-049
class KinematicSportTypeDiscriminatorTest {

    @Test
    fun movingSpeedHistogram_throttlesHighRateAndBoundsQuantileError() {
        val hist = MovingSpeedHistogram()
        // 50-Hz burst at 6.0 m/s over 1 second must collapse to 1 moving second
        for (i in 0 until 50) {
            hist.recordThrottled(6.0, 1_000L + i * 20L)
        }
        assertEquals(1, hist.sampleCount())

        // Stationary samples (<= 0.8 m/s) are ignored
        assertFalse(hist.recordThrottled(0.0, 2_000L))
        assertFalse(hist.recordThrottled(0.8, 3_000L))
        assertEquals(1, hist.sampleCount())

        // Record 19 more 1-Hz moving samples (total 20): 10 at 4.0 m/s, 10 at 6.5 m/s
        for (sec in 1..10) {
            assertTrue(hist.recordThrottled(4.0, 2_000L + sec * 1_000L))
        }
        for (sec in 1..9) {
            assertTrue(hist.recordThrottled(6.5, 13_000L + sec * 1_000L))
        }
        val summary = hist.snapshot(coastingSeconds = 42.0)
        assertNotNull(summary)
        assertEquals(20, summary!!.movingSampleCount)
        assertEquals(42.0, summary.coastingSeconds, 1e-6)
        // Quantile midpoint error bounded to <= 0.05 m/s
        assertEquals(4.05, summary.p50Mps, 0.05)
        assertEquals(6.55, summary.p90Mps, 0.05)

        // Unthrottled 1-Hz entrypoint for LiveWorkoutSession loops without timestamps
        val oneHzHist = MovingSpeedHistogram()
        repeat(15) { oneHzHist.recordOneHzSample(5.23) }
        assertEquals(15, oneHzHist.sampleCount())
        assertEquals(5.23, oneHzHist.movingMeanMps(), 1e-6)
        assertEquals(5.25, oneHzHist.quantileMps(0.50), 0.05)

        oneHzHist.reset()
        assertEquals(0, oneHzHist.sampleCount())
        assertNull(oneHzHist.snapshot())
    }

    @Test
    fun errandBikeRide_metzgerProfileWithUnpausedStops_classifiesBikeAndPreservesMovingSpeed() {
        val disc = KinematicSportTypeDiscriminator()
        var ts = 1_000L

        // 20 s cycling at ~6.3 m/s with coasting (no steps, quiet gyro/acc)
        for (sec in 0 until 20) {
            feedQuietImuSecond(disc, ts, gyroMag = 0.05)
            disc.onCarriageMode(PhoneCarriageMode.BIKE_HANDLEBAR, ts)
            disc.onSpeedSample(if (sec < 10) 3.88 else 6.34, ts)
            ts += 1_000L
        }
        // 1200 s (20 min) unpaused bakery/butcher indoor stop at 0.0 m/s
        for (sec in 0 until 1200) {
            disc.onCarriageMode(PhoneCarriageMode.STATIONARY, ts)
            disc.onSpeedSample(0.0, ts)
            ts += 1_000L
        }
        // 15 s return ride with coasting at 6.65 m/s
        for (sec in 0 until 15) {
            feedQuietImuSecond(disc, ts, gyroMag = 0.04)
            disc.onCarriageMode(PhoneCarriageMode.BIKE_FRONT_POCKET, ts)
            disc.onSpeedSample(6.65, ts)
            ts += 1_000L
        }

        assertEquals(BSportType.BIKE, disc.inferredBSportType)
        assertTrue("Expected confirmed bicycle coasting seconds", disc.coastingSeconds >= 25.0)
        val summary = disc.getMovingSpeedSummary()
        assertNotNull(summary)
        assertEquals(35, summary!!.movingSampleCount)
        assertTrue("p90 must stay >= 6.3 m/s despite 20-min stop", summary.p90Mps >= 6.3)
        assertTrue("movingMean must stay >= 5.0 m/s despite 20-min stop", summary.movingMeanMps >= 5.0)
    }

    @Test
    fun runningKurzeRunde_withStepDetector_classifiesRunWithin30sAndZeroCoasting() {
        val disc = KinematicSportTypeDiscriminator()
        var ts = 1_000L
        var nextStepMs = 1_000L
        val stepPeriodMs = 370L // 2.70 Hz (162 steps/min), speed 2.32 m/s -> L_step = 0.86 m

        for (sec in 0 until 20) {
            while (nextStepMs <= ts + 1_000L) {
                disc.onStepDetected(nextStepMs)
                nextStepMs += stepPeriodMs
            }
            feedRunningAccImpactsSecond(disc, ts, stepFreqHz = 2.70, amplitudeMps2 = 6.0)
            disc.onCarriageMode(PhoneCarriageMode.RUN_WAIST_HIP, ts)
            disc.onSpeedSample(2.32, ts)
            ts += 1_000L
        }

        assertEquals(BSportType.RUN, disc.inferredBSportType)
        assertEquals(0.0, disc.coastingSeconds, 1e-6)
        val summary = disc.getMovingSpeedSummary()
        assertNotNull(summary)
        assertEquals(20, summary!!.movingSampleCount)
        assertEquals(2.32, summary.movingMeanMps, 0.05)
    }

    @Test
    fun budgetPhoneDegraded_noBaroNoGyroNoActivityRecognition_fast56MpsRunnerClassifiesRun() {
        // Simulates a budget phone lacking gyro/baro/rotVec with ACTIVITY_RECOGNITION denied:
        // zero TYPE_STEP_DETECTOR events, PhoneCarriageClassifier falls back to BIKE_HANDLEBAR at 5.6 m/s!
        val disc = KinematicSportTypeDiscriminator()
        var ts = 1_000L

        for (sec in 0 until 20) {
            feedRunningAccImpactsSecond(disc, ts, stepFreqHz = 3.20, amplitudeMps2 = 8.5)
            disc.onCarriageMode(PhoneCarriageMode.BIKE_HANDLEBAR, ts) // worst-case degraded fallback!
            disc.onSpeedSample(5.60, ts) // L_step = 5.60 / 3.20 = 1.75 m
            ts += 1_000L
        }

        assertEquals(
            "Permission-free 50-Hz ACC footstrike coherence must classify 5.6 m/s runner as RUN within 30 s",
            BSportType.RUN,
            disc.inferredBSportType
        )
        assertEquals(0.0, disc.coastingSeconds, 1e-6)
    }

    @Test
    fun slow20MpsUphillMtb_bumpyBroadbandChatter_doesNotMisclassifyAsRun() {
        val disc = KinematicSportTypeDiscriminator()
        val rng = Random(42)
        var ts = 1_000L

        // Slow 2.0 m/s steep MTB climb with bumpy gravel chatter (non-periodic) & worst-case RUN_WAIST_HIP fallback
        for (sec in 0 until 25) {
            for (k in 0 until 50) {
                val sampleTs = ts + k * 20L
                val crankPhase = 2.0 * PI * 1.15 * (sampleTs / 1000.0) // 69 RPM crank
                val noise = (rng.nextDouble() - 0.5) * 3.0
                val az = 9.81 + 0.5 * sin(crankPhase) + noise
                disc.onAccSample(0.2 * sin(crankPhase), 0.2, az, sampleTs)
            }
            disc.onCarriageMode(PhoneCarriageMode.RUN_WAIST_HIP, ts)
            disc.onSpeedSample(2.0, ts)
            ts += 1_000L
        }
        assertNotEquals(
            "Slow 2.0 m/s uphill MTB with broadband chatter must never lock BSportType.RUN",
            BSportType.RUN,
            disc.inferredBSportType
        )

        // When carriage detects BIKE_HANDLEBAR at 2.0 m/s, discriminator classifies BIKE
        for (sec in 0 until 10) {
            feedQuietImuSecond(disc, ts, gyroMag = 0.05)
            disc.onCarriageMode(PhoneCarriageMode.BIKE_HANDLEBAR, ts)
            disc.onSpeedSample(2.0, ts)
            ts += 1_000L
        }
        assertEquals(BSportType.BIKE, disc.inferredBSportType)
    }

    @Test
    fun midSessionRunToBikeTransition_recoversCleanlyToBike() {
        val disc = KinematicSportTypeDiscriminator()
        var ts = 1_000L
        var nextStepMs = 1_000L

        // 15 s initial run -> locks RUN
        for (sec in 0 until 15) {
            while (nextStepMs <= ts + 1_000L) {
                disc.onStepDetected(nextStepMs)
                nextStepMs += 350L // ~2.86 Hz
            }
            feedRunningAccImpactsSecond(disc, ts, stepFreqHz = 2.86, amplitudeMps2 = 6.5)
            disc.onCarriageMode(PhoneCarriageMode.RUN_WAIST_HIP, ts)
            disc.onSpeedSample(2.8, ts)
            ts += 1_000L
        }
        assertEquals(BSportType.RUN, disc.inferredBSportType)

        // Mount bicycle: 15 s riding/coasting at 6.2 m/s with zero steps
        for (sec in 0 until 15) {
            feedQuietImuSecond(disc, ts, gyroMag = 0.08)
            disc.onCarriageMode(PhoneCarriageMode.BIKE_HANDLEBAR, ts)
            disc.onSpeedSample(6.2, ts)
            ts += 1_000L
        }
        assertEquals(
            "Sustained bicycle coasting & carriage must recover RUN -> BIKE",
            BSportType.BIKE,
            disc.inferredBSportType
        )

        disc.reset()
        assertEquals(BSportType.UNKNOWN, disc.inferredBSportType)
        assertEquals(0.0, disc.coastingSeconds, 1e-6)
        assertNull(disc.getMovingSpeedSummary())
    }

    // TST-FIL-046.1: Walking-speed (< 1.8 m/s) BIKE_FRONT_POCKET flicker never falsely latches BIKE
    // (real Pixel 10 2026-11-23_171814 regression), while >= 2.0 m/s cycling still latches BIKE.
    @Test
    fun walkingSpeedBikePocketFlicker_neverLatchesBike_whileCyclingSpeedStillLatches_tstFil046_1() {
        val disc = KinematicSportTypeDiscriminator()
        var ts = 1_000L
        for (sec in 0 until 20) {
            disc.onCarriageMode(PhoneCarriageMode.BIKE_FRONT_POCKET, ts)
            disc.onSpeedSample(1.3, ts)
            ts += 1_000L
        }
        assertEquals("Walking-speed BIKE_FRONT_POCKET flicker must stay UNKNOWN", BSportType.UNKNOWN, disc.inferredBSportType)

        for (sec in 0 until 10) {
            disc.onCarriageMode(PhoneCarriageMode.BIKE_FRONT_POCKET, ts)
            disc.onSpeedSample(2.0, ts)
            ts += 1_000L
        }
        assertEquals("2.0 m/s uphill cycling must still infer BIKE", BSportType.BIKE, disc.inferredBSportType)
    }

    // REQ-FIL-047.2 / TST-FIL-047.2: Bounded SportSpeedPriors raise carriage-vote floor & highBikeSpeedMps and survive reset()
    @Test
    fun boundedSportSpeedPriors_gateCarriageVotesAndHighSpeedThresholdAndSurviveReset_tstFil047_2() {
        val priors = SportSpeedPriors(maxWalkSpeedMps = 2.2, minBikeSpeedMps = 2.78, maxRunSpeedMps = 6.0)
        val disc = KinematicSportTypeDiscriminator(sportSpeedPriors = priors)
        var ts = 1_000L

        // 2.1 m/s (< maxWalkSpeedMps 2.2) BIKE_FRONT_POCKET flicker stays UNKNOWN
        for (sec in 0 until 15) {
            disc.onCarriageMode(PhoneCarriageMode.BIKE_FRONT_POCKET, ts)
            disc.onSpeedSample(2.1, ts)
            ts += 1_000L
        }
        assertEquals("2.1 m/s < configured maxWalk 2.2 must stay UNKNOWN", BSportType.UNKNOWN, disc.inferredBSportType)

        // 5.6 m/s (< maxRunSpeedMps 6.0) with high gyro (not coasting) and WALKING_TRANSITION must NOT add +2.0*dt bike score
        for (sec in 0 until 10) {
            disc.onGyroSample(1.2, ts)
            disc.onCarriageMode(PhoneCarriageMode.WALKING_TRANSITION, ts)
            disc.onSpeedSample(5.6, ts)
            ts += 1_000L
        }
        assertEquals("5.6 m/s < configured maxRun 6.0 without coasting/bike mode must stay UNKNOWN", BSportType.UNKNOWN, disc.inferredBSportType)

        // 2.3 m/s (>= 2.2) uphill cycling with BIKE_HANDLEBAR infers BIKE
        for (sec in 0 until 10) {
            disc.onCarriageMode(PhoneCarriageMode.BIKE_HANDLEBAR, ts)
            disc.onSpeedSample(2.3, ts)
            ts += 1_000L
        }
        assertEquals("2.3 m/s >= 2.2 uphill cycling must infer BIKE", BSportType.BIKE, disc.inferredBSportType)

        disc.reset()
        assertEquals("reset() must retain SportSpeedPriors", priors, disc.currentSportSpeedPriors)
    }

    // REQ-FIL-049.1 / TST-FIL-049.1: >= 2 h stationary & walking coarse indoor GNSS spikes (> 20 m) and
    // STATIONARY multipath spikes never accumulate coasting, never flip UNKNOWN -> BIKE, never pollute
    // MovingSpeedSummary, and never leak stale spike speed onto a subsequent WALKING_TRANSITION tick.
    @Test
    fun coarseIndoorGnssSpikesAndStationaryMultipath_neverFlipBikeOrPolluteHistogram_tstFil049_1() {
        val disc = KinematicSportTypeDiscriminator()
        var ts = 1_000L

        // 1. 7,200 s (2 h) alternating STATIONARY & WALKING_TRANSITION with periodic coarse spikes (4–8 m/s @ acc 22–85 m)
        //    plus invalid accuracy values (NaN, 0.0, -5.0) and STATIONARY valid-acc multipath spikes (4.2 m/s @ 15 m).
        for (sec in 0 until 7_200) {
            val isWalking = (sec % 600) < 120
            val mode = if (isWalking) PhoneCarriageMode.WALKING_TRANSITION else PhoneCarriageMode.STATIONARY
            disc.onCarriageMode(mode, ts)
            if (isWalking) {
                disc.onSpeedSample(1.25, ts, accuracyMeters = 8.0)
                if (sec % 20 in 0..7) {
                    // Coarse indoor GNSS spike during walking (must be rejected completely)
                    disc.onSpeedSample(6.2, ts + 200L, accuracyMeters = 45.0 + (sec % 40))
                    disc.onSpeedSample(7.8, ts + 400L, accuracyMeters = Double.NaN)
                    disc.onSpeedSample(5.5, ts + 600L, accuracyMeters = 0.0)
                }
            } else {
                // Stationary indoor dinner stop: coarse bursts AND valid-accuracy 4.2 m/s multipath burst
                if (sec % 30 in 0..9) {
                    disc.onSpeedSample(4.4, ts, accuracyMeters = 68.0)
                    disc.onSpeedSample(4.2, ts + 300L, accuracyMeters = 15.0)
                } else {
                    disc.onSpeedSample(0.0, ts, accuracyMeters = 16.0)
                }
            }
            ts += 1_000L
        }

        assertEquals("2-h stationary/walking coarse & multipath spikes must keep coasting at 0", 0.0, disc.coastingSeconds, 1e-6)
        assertEquals("2-h stationary/walking coarse & multipath spikes must never flip UNKNOWN -> BIKE", BSportType.UNKNOWN, disc.inferredBSportType)
        val summary = disc.getMovingSpeedSummary()
        assertNotNull("Walking samples must still populate MovingSpeedSummary", summary)
        assertTrue("MovingSpeedSummary p90 must stay unpolluted by stationary/coarse spikes (was ${summary!!.p90Mps})", summary.p90Mps <= 1.5)

        // 2. Verify STATIONARY 4.5 m/s multipath spike does NOT leak into lastSpeedMps on next WALKING_TRANSITION tick
        disc.onCarriageMode(PhoneCarriageMode.STATIONARY, ts)
        disc.onSpeedSample(0.0, ts, accuracyMeters = 12.0)
        ts += 1_000L
        disc.onSpeedSample(4.5, ts, accuracyMeters = 15.0) // must be ignored while STATIONARY
        for (sec in 1..6) {
            ts += 1_000L
            disc.onCarriageMode(PhoneCarriageMode.WALKING_TRANSITION, ts)
        }
        assertEquals("Stationary multipath spike must not leak coasting onto subsequent WALKING_TRANSITION", 0.0, disc.coastingSeconds, 1e-6)
        assertEquals(BSportType.UNKNOWN, disc.inferredBSportType)
    }

    // REQ-FIL-049.1 / TST-FIL-049.1: Interleaved 0.0 m/s valid fixes break coasting streaks; delayed older
    // packets (< lastSpeedTimestampMs) cannot clear newer streaks (Gate 3 Watchpoint 1); active external
    // bike wheel hardware bypasses STATIONARY while 0.0 m/s, stale (> 6 s), and post-reset wheel state do not.
    @Test
    fun interleavedZeroSpeedClearsCoasting_delayedPacketIgnored_andExternalWheelBypassesStationary_tstFil049_1() {
        // 1. Interleaved 0.0 m/s 100 ms after each 4.2 m/s spike breaks coastingStreakStartMs
        val disc = KinematicSportTypeDiscriminator()
        var ts = 1_000L
        for (sec in 0 until 10) {
            feedQuietImuSecond(disc, ts, gyroMag = 0.04)
            disc.onCarriageMode(PhoneCarriageMode.WALKING_TRANSITION, ts)
            disc.onSpeedSample(4.2, ts, accuracyMeters = 12.0)
            disc.onSpeedSample(0.0, ts + 100L, accuracyMeters = 12.0)
            ts += 1_000L
        }
        assertEquals("Interleaved 0.0 m/s fixes must break coasting streak", 0.0, disc.coastingSeconds, 1e-6)
        assertEquals(BSportType.UNKNOWN, disc.inferredBSportType)

        // 2. Delayed older 0.0 m/s packet (timestampMs < lastSpeedTimestampMs) must NOT clear an active coasting streak
        val delayedDisc = KinematicSportTypeDiscriminator()
        var dTs = 10_000L
        for (sec in 0 until 8) {
            feedQuietImuSecond(delayedDisc, dTs, gyroMag = 0.04)
            delayedDisc.onCarriageMode(PhoneCarriageMode.WALKING_TRANSITION, dTs)
            delayedDisc.onSpeedSample(5.5, dTs, accuracyMeters = 6.0)
            if (sec >= 2) {
                // Late-arriving older packet from 2 s earlier must be ignored for streak reset
                delayedDisc.onSpeedSample(0.0, dTs - 2_000L, accuracyMeters = 6.0)
            }
            dTs += 1_000L
        }
        assertTrue("Delayed older 0.0 m/s packet must not clear newer coasting streak", delayedDisc.coastingSeconds >= 3.0)
        assertEquals(BSportType.BIKE, delayedDisc.inferredBSportType)

        // 3. Active external bike wheel hardware bypasses STATIONARY; stopped/stale/post-reset wheel does not
        val hwDisc = KinematicSportTypeDiscriminator()
        var hTs = 1_000L
        // Stopped wheel (0.0 m/s) + stationary multipath GNSS spike must NOT flip BIKE
        for (sec in 0 until 8) {
            hwDisc.onCarriageMode(PhoneCarriageMode.STATIONARY, hTs)
            hwDisc.onSpeedSample(0.0, hTs, isExternalBikeHardware = true)
            hwDisc.onSpeedSample(4.8, hTs + 100L, accuracyMeters = 12.0)
            hTs += 1_000L
        }
        assertEquals("Stopped wheel sensor (0.0 m/s) must not bypass STATIONARY guard", BSportType.UNKNOWN, hwDisc.inferredBSportType)

        // Moving wheel (5.2 m/s) while phone is STATIONARY (e.g., indoor trainer on desk) infers BIKE
        for (sec in 0 until 8) {
            feedQuietImuSecond(hwDisc, hTs, gyroMag = 0.03)
            hwDisc.onCarriageMode(PhoneCarriageMode.STATIONARY, hTs)
            hwDisc.onSpeedSample(5.2, hTs, isExternalBikeHardware = true)
            hTs += 1_000L
        }
        assertEquals("Active moving external bike wheel must bypass STATIONARY and infer BIKE", BSportType.BIKE, hwDisc.inferredBSportType)

        // Post-reset and stale wheel (> 6 s) must not bypass STATIONARY
        hwDisc.reset()
        hTs += 1_000L
        hwDisc.onSpeedSample(5.0, hTs, isExternalBikeHardware = true)
        hTs += 7_000L // > SPEED_STALE_MS (6_000L)
        for (sec in 0 until 8) {
            hwDisc.onCarriageMode(PhoneCarriageMode.STATIONARY, hTs)
            hwDisc.onSpeedSample(4.5, hTs, accuracyMeters = 12.0)
            hTs += 1_000L
        }
        assertEquals("Stale (> 6 s) external wheel must not bypass STATIONARY guard", BSportType.UNKNOWN, hwDisc.inferredBSportType)
    }

    // REQ-FIL-049.1 / TST-FIL-049.1 (Stage 6 Bounce 1/5): Cross-sensor 150-ms lagged STATIONARY onCarriageMode
    // ticks and interleaved valid 0.0 m/s indoor/window GNSS fixes must not wipe active wheel coasting/speed
    // or block BSportType.BIKE inference; negative timestamps on onCarriageMode are ignored without mutation.
    @Test
    fun activeExternalWheel_survivesLaggedStationaryCarriageAndValidZeroGnss_tstFil049_1() {
        val disc = KinematicSportTypeDiscriminator()
        // Negative timestamp onCarriageMode must be a no-op
        assertEquals(BSportType.UNKNOWN, disc.onCarriageMode(PhoneCarriageMode.STATIONARY, -50L))

        var ts = 10_000L
        for (sec in 0 until 8) {
            feedQuietImuSecond(disc, ts, gyroMag = 0.03)
            // External wheel emits at SystemClock monotonic ts
            disc.onSpeedSample(5.5, ts, isExternalBikeHardware = true)
            // IMU/GNSS carriage mode lags 150 ms behind SystemClock wheel timestamp
            disc.onCarriageMode(PhoneCarriageMode.STATIONARY, ts - 150L)
            // Valid indoor/window GNSS fix reports 0.0 m/s @ 10 m accuracy 50 ms later
            disc.onSpeedSample(0.0, ts + 50L, accuracyMeters = 10.0)
            ts += 1_000L
        }
        assertTrue(
            "Active external wheel coasting must survive 150-ms lagged STATIONARY & 0.0 m/s indoor GNSS (coasting=${disc.coastingSeconds})",
            disc.coastingSeconds >= 3.0
        )
        assertEquals(
            "Active external wheel must infer BSportType.BIKE despite lagged STATIONARY and valid 0.0 m/s indoor GNSS",
            BSportType.BIKE,
            disc.inferredBSportType
        )
    }

    @Tst("TST-FIL-103.1")
    @Test
    fun testSingleSpikeStaleHoldMultiHourRatchetAndHwWalkVeto_neverFlipBikeWhilePreservingCycling_tstFil103_1() {
        // 1. Single 5.33 m/s urban-canyon spike + 6 s GNSS alley silence must NOT re-score or flip BIKE
        val singleSpike = KinematicSportTypeDiscriminator()
        var ts = 10_000L
        feedQuietImuSecond(singleSpike, ts, gyroMag = 0.04)
        singleSpike.onCarriageMode(PhoneCarriageMode.WALKING_TRANSITION, ts)
        singleSpike.onSpeedSample(5.33, ts, accuracyMeters = 12.0)
        for (sec in 1..6) {
            ts += 1_000L
            feedQuietImuSecond(singleSpike, ts, gyroMag = 0.04)
            singleSpike.onCarriageMode(PhoneCarriageMode.WALKING_TRANSITION, ts)
        }
        assertEquals("Single spike + 6 s silence must record 0.0 s coasting", 0.0, singleSpike.coastingSeconds, 1e-6)
        assertEquals("Single spike + 6 s silence must stay UNKNOWN", BSportType.UNKNOWN, singleSpike.inferredBSportType)

        // 2. Post-gap 3.0 s dtSec amplification at 5.33 m/s must NOT flip BIKE in 1 tick
        val gapSpike = KinematicSportTypeDiscriminator()
        gapSpike.onCarriageMode(PhoneCarriageMode.WALKING_TRANSITION, 1_000L)
        gapSpike.onSpeedSample(1.1, 1_000L, accuracyMeters = 8.0)
        gapSpike.onCarriageMode(PhoneCarriageMode.BIKE_HANDLEBAR, 4_000L)
        gapSpike.onSpeedSample(5.33, 4_000L, accuracyMeters = 10.0)
        gapSpike.evaluate(5_000L)
        assertEquals("Single post-gap 5.33 m/s spike must stay UNKNOWN", BSportType.UNKNOWN, gapSpike.inferredBSportType)

        // 3. 3.5-h urban walk with periodic 2-s multipath bursts every 15 min separated by slow strolls (<= 0.8 m/s),
        //    GNSS silence, and >= 15 s STATIONARY stops must decay uncommitted evidence and never ratchet to BIKE
        val longWalk = KinematicSportTypeDiscriminator()
        var wTs = 1_000L
        for (burst in 0 until 14) {
            // Brief 2-s multipath burst with BIKE_FRONT_POCKET flicker at 5.4 m/s
            for (s in 0 until 2) {
                feedQuietImuSecond(longWalk, wTs, gyroMag = 0.05)
                longWalk.onCarriageMode(PhoneCarriageMode.BIKE_FRONT_POCKET, wTs)
                longWalk.onSpeedSample(5.4, wTs, accuracyMeters = 12.0)
                wTs += 1_000L
            }
            // Followed by 20 s of slow <= 0.7 m/s strolling, 5 s GNSS silence, and 20 s STATIONARY shop stop
            for (s in 0 until 20) {
                longWalk.onCarriageMode(PhoneCarriageMode.WALKING_TRANSITION, wTs)
                longWalk.onSpeedSample(0.65, wTs, accuracyMeters = 10.0)
                wTs += 1_000L
            }
            for (s in 0 until 5) {
                longWalk.onCarriageMode(PhoneCarriageMode.WALKING_TRANSITION, wTs)
                wTs += 1_000L
            }
            for (s in 0 until 20) {
                longWalk.onCarriageMode(PhoneCarriageMode.STATIONARY, wTs)
                longWalk.onSpeedSample(0.0, wTs, accuracyMeters = 10.0)
                wTs += 1_000L
            }
            wTs += 850_000L // advance ~15 min
        }
        assertEquals("3.5-h walk with periodic bursts must never ratchet to BIKE", BSportType.UNKNOWN, longWalk.inferredBSportType)

        // 4. Active hardware walking steps (1.4 Hz in 0.8..2.0 Hz) veto non-hardware highBikeSpeed & BIKE_* votes
        //    without flipping into RUN
        val hwWalk = KinematicSportTypeDiscriminator()
        var hTs = 1_000L
        var nextStep = 1_000L
        for (sec in 0 until 12) {
            while (nextStep <= hTs + 1_000L) {
                hwWalk.onStepDetected(nextStep)
                nextStep += 714L // 1.40 Hz walking cadence
            }
            hwWalk.onCarriageMode(PhoneCarriageMode.BIKE_FRONT_POCKET, hTs)
            hwWalk.onSpeedSample(5.4, hTs, accuracyMeters = 10.0)
            hTs += 1_000L
        }
        assertEquals("Hardware 1.4 Hz walking steps must veto non-hw BIKE without locking RUN", BSportType.UNKNOWN, hwWalk.inferredBSportType)

        // 5. Genuine BIKE_FRONT_POCKET cycling without hardware steps still infers BIKE promptly
        val bikePocket = KinematicSportTypeDiscriminator()
        var bTs = 1_000L
        for (sec in 0 until 10) {
            bikePocket.onGyroSample(0.85, bTs)
            bikePocket.onCarriageMode(PhoneCarriageMode.BIKE_FRONT_POCKET, bTs)
            bikePocket.onSpeedSample(4.8, bTs, accuracyMeters = 6.0)
            bTs += 1_000L
        }
        assertEquals("Genuine BIKE_FRONT_POCKET cycling must still infer BIKE", BSportType.BIKE, bikePocket.inferredBSportType)
    }

    private fun feedQuietImuSecond(disc: KinematicSportTypeDiscriminator, startMs: Long, gyroMag: Double) {
        for (k in 0 until 50) {
            val t = startMs + k * 20L
            disc.onAccSample(0.05, 0.05, 9.81, t)
            disc.onGyroSample(gyroMag, t)
        }
    }

    private fun feedRunningAccImpactsSecond(
        disc: KinematicSportTypeDiscriminator,
        startMs: Long,
        stepFreqHz: Double,
        amplitudeMps2: Double
    ) {
        for (k in 0 until 50) {
            val t = startMs + k * 20L
            val phase = 2.0 * PI * stepFreqHz * (t / 1000.0)
            // Sharp vertical footstrike impact train at stepFreqHz
            val az = 9.81 + amplitudeMps2 * sin(phase)
            disc.onAccSample(0.3, 0.2, az, t)
        }
    }
}
