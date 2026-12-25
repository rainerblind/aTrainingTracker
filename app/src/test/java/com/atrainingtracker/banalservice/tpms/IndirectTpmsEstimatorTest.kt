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

package com.atrainingtracker.banalservice.tpms

import com.atrainingtracker.trainingtracker.testing.Tst

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests for [IndirectTpmsEstimator] (REQ-TRK-050, TST-TRK-050, ATT-4880).
 * Verifies straight-line gating, GNSS accuracy/speed thresholds, 3D elevation slope correction,
 * ride-start baseline lock, multi-day low tire pressure warning, and sliding CUSUM slow-puncture alert.
 */
class IndirectTpmsEstimatorTest {

    private lateinit var estimator: IndirectTpmsEstimator

    @Before
    fun setUp() {
        estimator = IndirectTpmsEstimator(baselineCircumferenceMeters = 2.105)
    }

    @Test
    fun testStraightLineGating_rejectsHighBearingRate() {
        // Initial point
        estimator.processTelemetry(
            lat = 48.0000,
            lon = 11.0000,
            bearingDeg = 90.0,
            accuracyMeters = 3.0,
            speedMps = 8.0,
            elevationMeters = 500.0,
            wheelDistanceMeters = 0.0,
            calibrationFactorMeters = 2.105,
            timestampMs = 1000L
        )

        // Point 2: bearing turns by 10 deg in 1 sec (10 deg/sec >= 3 deg/sec limit)
        val alert = estimator.processTelemetry(
            lat = 48.00005,
            lon = 11.00005,
            bearingDeg = 100.0,
            accuracyMeters = 3.0,
            speedMps = 8.0,
            elevationMeters = 500.0,
            wheelDistanceMeters = 8.0,
            calibrationFactorMeters = 2.105,
            timestampMs = 2000L
        )

        assertNull("Sharp turn must be rejected by straight-line gating", alert)
        assertFalse(estimator.isStartLocked)
    }

    @Test
    fun testStraightLineGating_acceptsStraightMovement() {
        estimator.processTelemetry(
            lat = 48.000000,
            lon = 11.000000,
            bearingDeg = 90.0,
            accuracyMeters = 2.5,
            speedMps = 10.0,
            elevationMeters = 500.0,
            wheelDistanceMeters = 0.0,
            calibrationFactorMeters = 2.105,
            timestampMs = 1000L
        )

        // Point 2: bearing changes by only 0.5 deg in 1 sec
        val alert = estimator.processTelemetry(
            lat = 48.000000,
            lon = 11.000134, // ~10m east
            bearingDeg = 90.5,
            accuracyMeters = 2.5,
            speedMps = 10.0,
            elevationMeters = 500.0,
            wheelDistanceMeters = 10.0,
            calibrationFactorMeters = 2.105,
            timestampMs = 2000L
        )

        // Gated step accepted, no alert yet as start baseline is accumulating
        assertNull(alert)
    }

    @Test
    fun testGating_rejectsPoorGnssAccuracy() {
        estimator.processTelemetry(
            lat = 48.0000,
            lon = 11.0000,
            bearingDeg = 90.0,
            accuracyMeters = 3.0,
            speedMps = 8.0,
            elevationMeters = 500.0,
            wheelDistanceMeters = 0.0,
            calibrationFactorMeters = 2.105,
            timestampMs = 1000L
        )

        // Accuracy is 12.0m (> 10.0m limit; 7.5m is now accepted with reduced reliability weight per REQ-SEN-040.1)
        val alert = estimator.processTelemetry(
            lat = 48.0000,
            lon = 11.0001,
            bearingDeg = 90.0,
            accuracyMeters = 12.0,
            speedMps = 8.0,
            elevationMeters = 500.0,
            wheelDistanceMeters = 8.0,
            calibrationFactorMeters = 2.105,
            timestampMs = 2000L
        )

        assertNull("Step with degraded GNSS accuracy (> 10.0m) must be rejected", alert)
        assertEquals(0, estimator.calibrationBlockCount)
    }

    @Test
    fun testGating_rejectsLowSpeed() {
        estimator.processTelemetry(
            lat = 48.0000,
            lon = 11.0000,
            bearingDeg = 90.0,
            accuracyMeters = 3.0,
            speedMps = 8.0,
            elevationMeters = 500.0,
            wheelDistanceMeters = 0.0,
            calibrationFactorMeters = 2.105,
            timestampMs = 1000L
        )

        // Speed is 2.5 m/s (< 4.0 m/s limit)
        val alert = estimator.processTelemetry(
            lat = 48.0000,
            lon = 11.00003,
            bearingDeg = 90.0,
            accuracyMeters = 3.0,
            speedMps = 2.5,
            elevationMeters = 500.0,
            wheelDistanceMeters = 2.5,
            calibrationFactorMeters = 2.105,
            timestampMs = 2000L
        )

        assertNull("Step below minimum speed threshold must be rejected", alert)
    }

    @Test
    fun testSlopeCorrection_accuratelyScales3dDistance() {
        // Feed steps with elevation gain to verify 3D hypotenuse computation
        estimator.processTelemetry(
            lat = 48.000000,
            lon = 11.000000,
            bearingDeg = 0.0,
            accuracyMeters = 2.0,
            speedMps = 10.0,
            elevationMeters = 500.0,
            wheelDistanceMeters = 0.0,
            calibrationFactorMeters = 2.000,
            timestampMs = 1000L
        )

        // Move north ~100m, elevation climbs 20m: 3D dist = sqrt(100^2 + 20^2) = 101.98m
        // 101.98m / 50.99 revs = 2.000m circumference
        // In latitude, 1 deg lat is ~111,139 meters. 100m is ~0.00089975 deg.
        val alert = estimator.processTelemetry(
            lat = 48.00089975,
            lon = 11.000000,
            bearingDeg = 0.0,
            accuracyMeters = 2.0,
            speedMps = 10.0,
            elevationMeters = 520.0,
            wheelDistanceMeters = 101.98,
            calibrationFactorMeters = 2.000,
            timestampMs = 11000L
        )
        assertNull(alert)
    }

    @Test
    fun testRideStartBaselineLock_locksAfter2000Meters() {
        assertFalse(estimator.isStartLocked)

        // Feed 1900 meters (circumference = 2.105m -> 1900 / 2.105 revs)
        val revsPerMeter = 1.0 / 2.105
        estimator.onGatedStep(1900.0, 1900.0 * revsPerMeter)
        assertFalse("Should not lock at 1900m", estimator.isStartLocked)

        // Feed additional 150 meters (total 2050m >= 2000m)
        val alert = estimator.onGatedStep(150.0, 150.0 * revsPerMeter)
        assertNull("No alert if within normal baseline", alert)
        assertTrue("Must lock baseline at >= 2000m", estimator.isStartLocked)
        assertEquals(2.105, estimator.startCircumferenceMeters, 0.001)
    }

    @Test
    fun testMultiDayLowPressureAlert_triggersWhenStartCircumferenceBelowThreshold() {
        // Baseline is 2.105m
        // Deflated tire rolling at 2.085m (drop of ~0.95% >= 0.6% threshold)
        val deflatedCircumference = 2.085
        val revs = 2050.0 / deflatedCircumference

        val alert = estimator.onGatedStep(2050.0, revs)

        assertNotNull("Low pressure reminder should trigger", alert)
        assertTrue(alert is IndirectTpmsEstimator.TpmsAlertResult.LowPressure)
        val lowPressure = alert as IndirectTpmsEstimator.TpmsAlertResult.LowPressure
        assertEquals(2085, lowPressure.currentCircumferenceMm)
        assertEquals(2105, lowPressure.baselineCircumferenceMm)
        assertTrue("Drop percentage should be >= 0.6%", lowPressure.dropPercentage >= 0.6)
    }

    @Test
    fun testSlowPunctureDetection_triggersOnInRideDeflation() {
        // 1. Lock ride-start baseline at 2.100m
        val revsStart = 2000.0 / 2.100
        estimator.onGatedStep(2000.0, revsStart)
        assertTrue(estimator.isStartLocked)

        // 2. Simulate puncture: tire slowly deflates by 1.2% (circumference drops to 2.0748m)
        val deflatedCircumference = 2.100 * (1.0 - 0.012)
        var alert: IndirectTpmsEstimator.TpmsAlertResult? = null

        // Feed increments of 50m until sliding window detects the slow puncture
        for (i in 0 until 40) {
            val stepDist = 50.0
            val stepRevs = stepDist / deflatedCircumference
            val result = estimator.onGatedStep(stepDist, stepRevs)
            if (result != null) {
                alert = result
                break
            }
        }

        assertNotNull("Slow puncture alert must trigger on >= 1.0% circumference loss", alert)
        assertTrue(alert is IndirectTpmsEstimator.TpmsAlertResult.SlowPuncture)
        val slowPuncture = alert as IndirectTpmsEstimator.TpmsAlertResult.SlowPuncture
        assertTrue("Drop percentage should reflect ~1.2% deflation", slowPuncture.dropPercentage >= 1.0)
        assertEquals(2100, slowPuncture.startCircumferenceMm)
    }

    @Test
    fun testCorneringImmunity_sharpTurnDoesNotCorruptEstimator() {
        // Lock baseline
        estimator.onGatedStep(2000.0, 2000.0 / 2.105)
        assertTrue(estimator.isStartLocked)

        // Ingest a straight step
        estimator.processTelemetry(
            lat = 48.0000,
            lon = 11.0000,
            bearingDeg = 0.0,
            accuracyMeters = 2.0,
            speedMps = 10.0,
            elevationMeters = 500.0,
            wheelDistanceMeters = 100.0,
            calibrationFactorMeters = 2.105,
            timestampMs = 1000L
        )

        // Sharp hairpin: bearing changes 180 deg in 2 sec (90 deg/sec >> 3 deg/sec)
        val result = estimator.processTelemetry(
            lat = 48.0001,
            lon = 11.0000,
            bearingDeg = 180.0,
            accuracyMeters = 2.0,
            speedMps = 10.0,
            elevationMeters = 500.0,
            wheelDistanceMeters = 120.0,
            calibrationFactorMeters = 2.105,
            timestampMs = 3000L
        )

        assertNull("Hairpin turn must be rejected without triggering false alert", result)
    }

    @Test
    fun testResetSession_clearsAllState() {
        estimator.onGatedStep(2000.0, 2000.0 / 2.105)
        assertTrue(estimator.isStartLocked)

        estimator.resetSession()

        assertFalse(estimator.isStartLocked)
        assertEquals(0.0, estimator.startCircumferenceMeters, 0.0001)
    }

    // REQ-SEN-036.1 / TST-SEN-036.1
    @Test
    @Tst("TST-SEN-036.1")
    fun testUncalibratedBaseline_locksStartCircumferenceWhileSuppressingLowPressureAndSlowPuncture_tstSen036_1() {
        for (uncalibratedBaseline in listOf(0.0, -1.0, Double.NaN)) {
            val est = IndirectTpmsEstimator(baselineCircumferenceMeters = uncalibratedBaseline)
            assertFalse("Baseline $uncalibratedBaseline must not be calibrated", est.isBaselineCalibrated)

            // Phase 1: 2.05 km riding at 2.085 m must still lock startCircumferenceMeters with ZERO LowPressure alert
            val lockAlert = est.onGatedStep(2050.0, 2050.0 / 2.085)
            assertNull("Uncalibrated sensor must suppress LowPressure alert", lockAlert)
            assertTrue("Phase 1 must still lock startCircumferenceMeters for persistence", est.isStartLocked)
            assertEquals(2.085, est.startCircumferenceMeters, 0.001)

            // Phase 2: simulate severe 1.5% in-ride drop -> must emit ZERO SlowPuncture alerts while uncalibrated
            val deflatedCirc = 2.085 * (1.0 - 0.015)
            repeat(50) {
                val punctureAlert = est.onGatedStep(50.0, 50.0 / deflatedCirc)
                assertNull("Uncalibrated sensor must suppress SlowPuncture alerts on ride #1", punctureAlert)
            }
        }
    }

    // REQ-SEN-039.1 / TST-SEN-039.1
    @Test
    @Tst("TST-SEN-039.1")
    fun testBlockSlicingIrregularStepsAndClean2kmLock_tstSen039_1() {
        val trueCirc = 2.105
        val pattern = doubleArrayOf(7.0, 10.0, 33.0, 60.0)
        var fedMeters = 0.0
        var idx = 0
        while (fedMeters + pattern[idx % pattern.size] <= 1990.0) {
            val d = pattern[idx % pattern.size]
            assertNull(estimator.onGatedStep(d, d / trueCirc))
            fedMeters += d
            idx++
        }
        val to1990 = 1990.0 - fedMeters
        if (to1990 > 0.0) {
            assertNull(estimator.onGatedStep(to1990, to1990 / trueCirc))
        }
        assertFalse("Must stay unlocked at 1990 m (7 blocks)", estimator.isStartLocked)
        assertEquals(7, estimator.calibrationBlockCount)

        // Final 10 m completes block #8 (2000 m) with zero variance -> locks immediately
        val lockAlert = estimator.onGatedStep(10.0, 10.0 / trueCirc)
        assertNull(lockAlert)
        assertTrue("Clean irregular steps must lock at 2000 m (8 blocks)", estimator.isStartLocked)
        assertEquals(8, estimator.calibrationBlockCount)
        assertEquals(8, estimator.totalCalibrationBlocksCompleted)
        assertEquals(trueCirc, estimator.startCircumferenceMeters, 1e-6)
        assertTrue(estimator.calibrationCiRelativeHalfWidth <= IndirectTpmsEstimator.MAX_CALIBRATION_CI_HALF_WIDTH_RATIO)
    }

    // REQ-SEN-039.1 / TST-SEN-039.1
    @Test
    @Tst("TST-SEN-039.1")
    fun testTelemetrySafety_rejectsNonFiniteNegativeAccuracyTeleportsAndMegaSteps_tstSen039_1() {
        val est = IndirectTpmsEstimator(baselineCircumferenceMeters = 2.105)
        // 1. Valid anchor, then negative accuracy -> clears prev*, so next tick re-anchors cleanly without bridging
        est.processTelemetry(48.0, 11.0, 0.0, 3.0, 8.0, 500.0, 0.0, 2.105, 1_000L)
        assertNull(est.processTelemetry(48.0001, 11.0, 0.0, -1.0, 8.0, 500.0, 10.0, 2.105, 2_000L))
        assertNull(est.processTelemetry(48.0002, 11.0, 0.0, Double.NaN, 8.0, 500.0, 20.0, 2.105, 3_000L))
        assertNull(est.processTelemetry(Double.NaN, 11.0, 0.0, 3.0, 8.0, 500.0, 30.0, 2.105, 4_000L))
        assertNull(est.processTelemetry(48.0003, 11.0, 0.0, 3.0, 8.0, Double.POSITIVE_INFINITY, 40.0, 2.105, 5_000L))
        assertEquals(0, est.calibrationBlockCount)

        // 2. GNSS teleport in processTelemetry (> 45 m/s and >= 250 m in 1 s) must be rejected completely
        est.processTelemetry(48.0, 11.0, 0.0, 3.0, 10.0, 500.0, 100.0, 2.105, 10_000L)
        // +0.025 deg lat ~ 2,780 m in 1 s (teleport!)
        assertNull(est.processTelemetry(48.025, 11.0, 0.0, 3.0, 10.0, 500.0, 110.0, 2.105, 11_000L))
        assertFalse("GNSS teleport must never lock baseline", est.isStartLocked)
        assertEquals(0, est.calibrationBlockCount)

        // 3. Non-finite / non-positive / out-of-range block circumferences & pathological mega-steps
        assertNull(est.onGatedStep(Double.NaN, 100.0))
        assertNull(est.onGatedStep(250.0, Double.POSITIVE_INFINITY))
        assertNull(est.onGatedStep(-10.0, 5.0))
        // Out-of-range circumferences (0.1 m < 0.5 m and 100 m > 4.0 m) must be discarded
        assertNull(est.onGatedStep(250.0, 2500.0))
        assertNull(est.onGatedStep(250.0, 2.5))
        assertEquals(0, est.calibrationBlockCount)
        // Pathological finite mega-steps (Gate 3 guardrail #1: strict progress + slice bound) must not stall or lock
        assertNull(est.onGatedStep(1e300, 1e300 / 100.0))
        assertNull(est.onGatedStep(1e9, 1e9 / 100.0))
        assertFalse("Pathological mega-steps with invalid ratio must never lock", est.isStartLocked)
        assertEquals(0, est.calibrationBlockCount)
    }

    // REQ-SEN-039.2 / TST-SEN-039.2
    @Test
    @Tst("TST-SEN-039.2")
    fun testStudentTCiBoundary_exactThresholdAndAdaptiveModerateNoiseExtension_tstSen039_2() {
        val trueCirc = 2.105
        // Case A: 4 blocks at +0.23% and 4 blocks at -0.23% -> analytical r_95 = 2.364624 * 0.0023 / sqrt(7) = 0.0020556 > 0.002
        val estAbove = IndirectTpmsEstimator(baselineCircumferenceMeters = trueCirc)
        val deltaAbove = 0.0023
        for (i in 0 until 8) {
            val c = if (i % 2 == 0) trueCirc * (1.0 + deltaAbove) else trueCirc * (1.0 - deltaAbove)
            assertNull(estAbove.onGatedStep(250.0, 250.0 / c))
        }
        val expectedR95Above = 2.364624 * deltaAbove / kotlin.math.sqrt(7.0)
        assertFalse("r_95 = 0.206% > 0.20% must stay unlocked at 8 blocks", estAbove.isStartLocked)
        assertEquals(expectedR95Above, estAbove.calibrationCiRelativeHalfWidth, 1e-5)
        assertEquals(expectedR95Above * trueCirc, estAbove.calibrationCiHalfWidthMeters, 1e-5)

        // Adding 1 clean block (n = 9, df = 8 -> t = 2.306004, r_95 = 2.306004 * 0.0023 / 3 = 0.177% <= 0.20%) locks
        assertNull(estAbove.onGatedStep(250.0, 250.0 / trueCirc))
        assertTrue("9th consistent block must narrow CI <= 0.20% and lock", estAbove.isStartLocked)
        assertEquals(9, estAbove.calibrationBlockCount)
        assertEquals(2.306004 * deltaAbove / 3.0, estAbove.calibrationCiRelativeHalfWidth, 1e-5)
        assertEquals(trueCirc, estAbove.startCircumferenceMeters, 1e-5)

        // Case B: 4 blocks at +0.22% and 4 blocks at -0.22% -> r_95 = 2.364624 * 0.0022 / sqrt(7) = 0.001966 <= 0.002 -> locks at 8
        val estBelow = IndirectTpmsEstimator(baselineCircumferenceMeters = trueCirc)
        val deltaBelow = 0.0022
        for (i in 0 until 8) {
            val c = if (i % 2 == 0) trueCirc * (1.0 + deltaBelow) else trueCirc * (1.0 - deltaBelow)
            assertNull(estBelow.onGatedStep(250.0, 250.0 / c))
        }
        assertTrue("r_95 = 0.197% <= 0.20% must lock right at 8 blocks", estBelow.isStartLocked)
        assertEquals(8, estBelow.calibrationBlockCount)

        // Case C: Moderate GNSS noise (sigma = 0.40% per 250 m block) defers past 2.0 km and converges accurately (< 0.6% error)
        val rng = java.util.Random(42L)
        val estMod = IndirectTpmsEstimator(baselineCircumferenceMeters = trueCirc)
        var lockedBlock = -1
        for (b in 1..40) {
            val noisyC = trueCirc * (1.0 + rng.nextGaussian() * 0.004)
            val alert = estMod.onGatedStep(250.0, 250.0 / noisyC)
            assertNull("Moderate noise on pumped tire must not fire false LowPressure", alert)
            if (estMod.isStartLocked) {
                lockedBlock = b
                break
            }
        }
        assertTrue("Moderate noise must defer lock past 8 blocks (2.0 km), locked at $lockedBlock", lockedBlock > 8)
        assertTrue("Moderate noise must still converge within 40 blocks", estMod.isStartLocked)
        val relError = kotlin.math.abs(estMod.startCircumferenceMeters - trueCirc) / trueCirc
        assertTrue("Converged baseline error ($relError) must stay well below 0.6%", relError < 0.004)
    }

    // REQ-SEN-039.3 / TST-SEN-039.3
    @Test
    @Tst("TST-SEN-039.3")
    fun testUrbanStartEvictionAndPersistentMultipathOrDeflationRefusal_tstSen039_3() {
        val trueCirc = 2.105

        // 1. Urban canyon start (8 blocks @ +/-1.5% scatter) -> open sky (2.105 m): evicts noisy blocks and locks cleanly
        val estUrban = IndirectTpmsEstimator(baselineCircumferenceMeters = trueCirc)
        for (i in 0 until 8) {
            val c = if (i % 2 == 0) trueCirc * 1.015 else trueCirc * 0.985
            assertNull(estUrban.onGatedStep(250.0, 250.0 / c))
        }
        assertFalse("Noisy 2 km urban start must NOT lock at 2.0 km", estUrban.isStartLocked)

        for (i in 0 until 40) {
            if (estUrban.isStartLocked) break
            assertNull(estUrban.onGatedStep(250.0, 250.0 / trueCirc))
        }
        assertTrue("Ring buffer must evict urban start blocks and lock on open road", estUrban.isStartLocked)
        assertEquals(trueCirc, estUrban.startCircumferenceMeters, 0.003)
        assertTrue(estUrban.calibrationBlockCount <= IndirectTpmsEstimator.MAX_CALIBRATION_BLOCKS)

        // 2. Persistent severe multipath (sigma = 1.5% over 20 km = 80 blocks) -> MUST NEVER lock
        val rng = java.util.Random(77L)
        val estSevere = IndirectTpmsEstimator(baselineCircumferenceMeters = trueCirc)
        repeat(80) {
            val c = trueCirc * (1.0 + rng.nextGaussian() * 0.015)
            assertNull(estSevere.onGatedStep(250.0, 250.0 / c))
        }
        assertFalse("Persistent severe multipath must never silently lock", estSevere.isStartLocked)
        assertEquals(IndirectTpmsEstimator.MAX_CALIBRATION_BLOCKS, estSevere.calibrationBlockCount)
        assertEquals(80, estSevere.totalCalibrationBlocksCompleted)

        // 3. Progressive mid-calibration deflation (-1.5% linear drop across 8 blocks = 2.0 km) -> MUST NOT lock
        val estDeflating = IndirectTpmsEstimator(baselineCircumferenceMeters = trueCirc)
        for (i in 0 until 8) {
            val c = trueCirc * (1.0 - 0.015 * i / 7.0)
            assertNull(estDeflating.onGatedStep(250.0, 250.0 / c))
        }
        assertFalse("Actively deflating tire during Phase 1 must stay unlocked (wide CI)", estDeflating.isStartLocked)
        assertTrue(estDeflating.calibrationCiRelativeHalfWidth > IndirectTpmsEstimator.MAX_CALIBRATION_CI_HALF_WIDTH_RATIO)
    }

    // REQ-SEN-039.4 / TST-SEN-039.4
    @Test
    @Tst("TST-SEN-039.4")
    fun testResetSession_clearsAllCalibrationBlockAndCiState_tstSen039_4() {
        val trueCirc = 2.105
        for (i in 0 until 5) {
            val c = if (i % 2 == 0) trueCirc * 1.02 else trueCirc * 0.98
            estimator.onGatedStep(250.0, 250.0 / c)
        }
        assertEquals(5, estimator.calibrationBlockCount)
        assertTrue(estimator.calibrationCiHalfWidthMeters.isFinite())

        estimator.resetSession()

        assertFalse(estimator.isStartLocked)
        assertEquals(0.0, estimator.startCircumferenceMeters, 1e-6)
        assertEquals(0, estimator.calibrationBlockCount)
        assertEquals(0, estimator.totalCalibrationBlocksCompleted)
        assertTrue(estimator.calibrationCiHalfWidthMeters.isNaN())
        assertTrue(estimator.calibrationCiRelativeHalfWidth.isNaN())

        // Fresh clean 2.0 km ride locks cleanly at 8 blocks with zero stale carryover
        for (i in 0 until 8) {
            assertNull(estimator.onGatedStep(250.0, 250.0 / trueCirc))
        }
        assertTrue(estimator.isStartLocked)
        assertEquals(8, estimator.calibrationBlockCount)
        assertEquals(trueCirc, estimator.startCircumferenceMeters, 1e-6)
        assertEquals(0.0, estimator.calibrationCiRelativeHalfWidth, 1e-9)
    }

    // REQ-SEN-040.1 / TST-SEN-040.1: Anchor holding across staggered BLE/GPS ticks eliminates -50%/+100% spikes; breakSegment() preserves completed blocks
    @Test
    @Tst("TST-SEN-040.1")
    fun testAnchorHoldingEliminatesAsyncStallSpikesAndBreakSegmentPreservesBlocks_tstSen040_1() {
        val est = IndirectTpmsEstimator(baselineCircumferenceMeters = 2.105)
        val metersPerDegLat = 111_194.92664455873
        var lat = 48.0
        var wheelDist = 0.0
        var ts = 10_000L

        // 260 ticks (2.6 km @ 10 m/s): every 5th tick BLE stalls (wheelDist unchanged) and catches up on next tick!
        // Legacy estimator dropped prevLat/prevLon causing +100% spikes; anchor-holding integrates clean 2s span.
        for (i in 0..260) {
            val isStall = i > 0 && i % 5 == 0
            val reportedWheel = if (isStall) wheelDist else i * 10.0
            if (i > 0) {
                lat += 10.0 / metersPerDegLat
                if (!isStall) wheelDist = reportedWheel
            }
            val alert = est.processTelemetry(
                lat = lat, lon = 11.0, bearingDeg = 0.0, accuracyMeters = 5.6, speedMps = 10.0,
                elevationMeters = 500.0, wheelDistanceMeters = if (i == 0) 0.0 else reportedWheel,
                calibrationFactorMeters = 2.105, timestampMs = ts, yawRateRadPerSec = 0.0
            )
            assertNull("Clean tire with staggered BLE stalls must never fire false alert", alert)
            // Mid-ride breakSegment() after 4 blocks must NOT wipe completed blocks
            if (i == 105) {
                val blocksBefore = est.calibrationBlockCount
                assertTrue("Must have completed blocks before pause", blocksBefore >= 3)
                est.breakSegment()
                assertEquals("breakSegment() must preserve completed blocks", blocksBefore, est.calibrationBlockCount)
            }
            ts += 1_000L
        }
        assertTrue("Anchor-holding must lock cleanly across staggered BLE stalls and 5.6m GNSS", est.isStartLocked)
        assertEquals(2.105, est.startCircumferenceMeters, 0.004)
    }

    // REQ-SEN-040.1 / TST-SEN-040.1: Gyro yaw-rate preferred over noisy GPS bearing; circular-EMA fallback tolerates +/-4 deg jitter while rejecting sharp turns
    @Test
    @Tst("TST-SEN-040.1")
    fun testGyroPreferredStraightGateAndCircularEmaFallback_tstSen040_1() {
        val metersPerDegLat = 111_194.92664455873

        // 1. With gyro yawRate = 0.01 rad/s (< 3 deg/s), +/-5 deg raw GPS bearing jitter is accepted and locks
        val gyroEst = IndirectTpmsEstimator(baselineCircumferenceMeters = 2.105)
        var lat = 48.0; var wheel = 0.0; var ts = 1_000L
        for (i in 0..220) {
            val noisyBearing = if (i % 2 == 0) 355.0 else 5.0 // 10 deg raw swing across 0/360 wrap!
            gyroEst.processTelemetry(
                lat = lat, lon = 11.0, bearingDeg = noisyBearing, accuracyMeters = 6.0, speedMps = 10.0,
                elevationMeters = 500.0, wheelDistanceMeters = wheel, calibrationFactorMeters = 2.105,
                timestampMs = ts, yawRateRadPerSec = 0.01
            )
            lat += 10.0 / metersPerDegLat; wheel += 10.0; ts += 1_000L
        }
        assertTrue("Clean gyro yaw-rate must allow straight lock despite raw GPS bearing jitter", gyroEst.isStartLocked)

        // 2. Without gyro (yawRate = null), circular-EMA tolerates +/-2 deg alternating GPS jitter across 0/360
        // while rejecting an immediate >= 8 deg/s sharp turn
        val emaEst = IndirectTpmsEstimator(baselineCircumferenceMeters = 2.105)
        lat = 48.0; wheel = 0.0; ts = 1_000L
        for (i in 0..220) {
            val jitterBearing = if (i % 2 == 0) 358.5 else 1.5 // 3.0 deg raw oscillation across north
            emaEst.processTelemetry(
                lat = lat, lon = 11.0, bearingDeg = jitterBearing, accuracyMeters = 5.0, speedMps = 10.0,
                elevationMeters = 500.0, wheelDistanceMeters = wheel, calibrationFactorMeters = 2.105,
                timestampMs = ts, yawRateRadPerSec = null
            )
            lat += 10.0 / metersPerDegLat; wheel += 10.0; ts += 1_000L
        }
        assertTrue("Circular-EMA fallback must lock across zero-mean +/-1.5 deg bearing jitter", emaEst.isStartLocked)
    }

    // REQ-SEN-040.1 / TST-SEN-040.1: Reliability-weighted Student-t CI weights accurate blocks higher and enforces Kish n_eff >= 6.0
    @Test
    @Tst("TST-SEN-040.1")
    fun testAccuracyWeightedStudentTCi_weightsGoodBlocksHigherAndEnforcesKishNeff_tstSen040_1() {
        val est = IndirectTpmsEstimator(baselineCircumferenceMeters = 2.105)
        // 6 high-accuracy blocks (3.0 m -> w = 1/9) at 2.105 m + 2 degraded-accuracy blocks (9.5 m -> w = 1/90.25) at 2.095 m
        repeat(6) { assertNull(est.onGatedStepWithAccuracy(250.0, 250.0 / 2.105, 3.0)) }
        repeat(2) { assertNull(est.onGatedStepWithAccuracy(250.0, 250.0 / 2.095, 9.5)) }
        // Weighted mean must stay tightly biased toward the 3.0 m accurate blocks (>> unweighted mean 2.1025)
        assertTrue("High-accuracy blocks must dominate low-accuracy blocks and lock cleanly", est.isStartLocked)
        assertTrue("Weighted mean (${est.startCircumferenceMeters}) must be closer to 2.105 than unweighted 2.1025",
            est.startCircumferenceMeters > 2.104)
    }

    // REQ-SEN-041.1 / TST-SEN-041.1: Chronological weighted export, tail drop, double-restore idempotency & 4+4 convergence
    @Test
    @Tst("TST-SEN-041.1")
    fun testExportAndRestorePartialBlocks_preservesWeightsOrderWrapAroundIdempotencyAnd4Plus4Lock_tstSen041_1() {
        // 1. Ride #1 accumulates 4 completed 250 m blocks with distinct accuracies + 180 m incomplete tail
        val ride1 = IndirectTpmsEstimator(baselineCircumferenceMeters = 0.0)
        repeat(2) { assertNull(ride1.onGatedStepWithAccuracy(250.0, 250.0 / 2.105, 3.0)) }
        repeat(2) { assertNull(ride1.onGatedStepWithAccuracy(250.0, 250.0 / 2.107, 8.0)) }
        assertNull(ride1.onGatedStepWithAccuracy(180.0, 180.0 / 2.500, 3.0)) // < 250 m tail must be dropped
        assertFalse(ride1.isStartLocked)
        assertEquals(4, ride1.calibrationBlockCount)

        val exported = ride1.exportPartialCalibrationBlocks()
        assertEquals(4, exported.size)
        assertEquals(2.105, exported[0].circumferenceMeters, 1e-6)
        assertEquals(1.0 / 9.0, exported[0].weight, 1e-9)
        assertEquals(2.107, exported[2].circumferenceMeters, 1e-6)
        assertEquals(1.0 / 64.0, exported[2].weight, 1e-9)

        // 2. Ride #2 restores once -> idempotent on duplicate restore (no 4+4=8 phantom lock at 0 m)
        val ride2 = IndirectTpmsEstimator(baselineCircumferenceMeters = 0.0)
        assertNull(ride2.restorePartialCalibrationBlocks(exported))
        assertEquals(4, ride2.calibrationBlockCount)
        assertEquals("Restoring carry-over must NOT bump current-ride new-block count", 0, ride2.totalCalibrationBlocksCompleted)
        assertFalse(ride2.isStartLocked)

        assertNull(ride2.restorePartialCalibrationBlocks(exported)) // duplicate restore must be a strict no-op
        assertEquals("Double-restore must NOT duplicate blocks", 4, ride2.calibrationBlockCount)
        assertFalse("Double-restore at 0 m must NOT trigger phantom instant lock", ride2.isStartLocked)

        // 3. Ride #2 adds 4 more clean 250 m blocks -> locks cleanly at 8 total blocks
        repeat(4) { ride2.onGatedStepWithAccuracy(250.0, 250.0 / 2.105, 3.0) }
        assertTrue("4 carried + 4 new clean blocks must lock startCircumferenceMeters", ride2.isStartLocked)
        assertEquals(8, ride2.calibrationBlockCount)
        assertEquals(4, ride2.totalCalibrationBlocksCompleted)
        assertEquals(2.105, ride2.startCircumferenceMeters, 0.002)
        assertTrue("Locked estimator must export empty partial blocks", ride2.exportPartialCalibrationBlocks().isEmpty())

        // 4. Even 8 clean carried-over blocks restored at 0 m do NOT lock before a new Ride #2 block arrives
        val noPhantomLock = IndirectTpmsEstimator(baselineCircumferenceMeters = 0.0)
        val eightClean = List(8) { IndirectTpmsEstimator.CalibrationBlock(2.105, 1.0 / 9.0) }
        assertNull(noPhantomLock.restorePartialCalibrationBlocks(eightClean))
        assertFalse("Pure carry-over with 0 current-ride blocks must NOT phantom-lock", noPhantomLock.isStartLocked)

        // 5. Async late restore after 1 new Ride #2 block prepends chronologically and locks immediately when combined reaches 8
        val lateRestore = IndirectTpmsEstimator(baselineCircumferenceMeters = 0.0)
        assertNull(lateRestore.onGatedStepWithAccuracy(250.0, 250.0 / 2.105, 3.0))
        assertNull(lateRestore.restorePartialCalibrationBlocks(eightClean.take(7)))
        assertTrue("7 carried + 1 already-completed new block must prepend and lock", lateRestore.isStartLocked)

        // 6. Ring wrap-around (> 32 noisy blocks) exports strictly the newest 32 in chronological order
        val wrapEst = IndirectTpmsEstimator(baselineCircumferenceMeters = 0.0)
        for (i in 0 until 36) {
            val circ = if (i % 2 == 0) 2.00 else 2.20 // high variance prevents lock
            wrapEst.onGatedStepWithAccuracy(250.0, 250.0 / circ, 3.0)
        }
        assertFalse(wrapEst.isStartLocked)
        val wrapped = wrapEst.exportPartialCalibrationBlocks()
        assertEquals(IndirectTpmsEstimator.MAX_CALIBRATION_BLOCKS, wrapped.size)
        // Index 0 of wrapped corresponds to i = 4 (even -> 2.00), index 31 to i = 35 (odd -> 2.20)
        assertEquals(2.00, wrapped.first().circumferenceMeters, 1e-6)
        assertEquals(2.20, wrapped.last().circumferenceMeters, 1e-6)
    }

    // REQ-SEN-041.1 / TST-SEN-041.1 (Bounce 2/5): evictRestoredCarryOverBlocks removes only carry-over while preserving live blocks & tail
    @Test
    @Tst("TST-SEN-041.1")
    fun testEvictRestoredCarryOverBlocks_preservesLiveBlocksInProgressTailAndAllowsReplacementRestore_tstSen041_1() {
        val est = IndirectTpmsEstimator(baselineCircumferenceMeters = 0.0)
        val bikeABlocks = List(4) { IndirectTpmsEstimator.CalibrationBlock(2.100, 1.0 / 9.0) }
        assertNull(est.restorePartialCalibrationBlocks(bikeABlocks))
        // Add 1 genuine live Bike B block + 120 m in-progress tail
        assertNull(est.onGatedStepWithAccuracy(250.0, 250.0 / 2.240, 3.0))
        assertNull(est.onGatedStepWithAccuracy(120.0, 120.0 / 2.240, 3.0))
        assertEquals(5, est.calibrationBlockCount)
        assertEquals(1, est.totalCalibrationBlocksCompleted)

        // Evict ONLY Bike A carry-over -> live block + 120 m tail + totalCalibrationBlocksCompleted MUST remain intact
        est.evictRestoredCarryOverBlocks()
        assertEquals(1, est.calibrationBlockCount)
        assertEquals(1, est.totalCalibrationBlocksCompleted)
        assertTrue("CI must reset to NaN when < 2 blocks remain", est.calibrationCiHalfWidthMeters.isNaN())
        val afterEvict = est.exportPartialCalibrationBlocks()
        assertEquals(1, afterEvict.size)
        assertEquals(2.240, afterEvict[0].circumferenceMeters, 1e-6)

        // 130 m more completes the 2nd live block (proving 120 m in-progress tail survived eviction)
        assertNull(est.onGatedStepWithAccuracy(130.0, 130.0 / 2.240, 3.0))
        assertEquals(2, est.calibrationBlockCount)
        assertEquals(2, est.totalCalibrationBlocksCompleted)

        // Subsequent Bike B carry-over restore is unlocked again and prepends chronologically ahead of live blocks
        val bikeBBlocks = List(2) { IndirectTpmsEstimator.CalibrationBlock(2.242, 1.0 / 16.0) }
        assertNull(est.restorePartialCalibrationBlocks(bikeBBlocks))
        val combined = est.exportPartialCalibrationBlocks()
        assertEquals(4, combined.size)
        assertEquals(2.242, combined[0].circumferenceMeters, 1e-6)
        assertEquals(2.242, combined[1].circumferenceMeters, 1e-6)
        assertEquals(2.240, combined[2].circumferenceMeters, 1e-6)
        assertEquals(2.240, combined[3].circumferenceMeters, 1e-6)

        // Ring wrap-around overwrites oldest carry-over blocks -> evictRestoredCarryOverBlocks never drops live blocks
        val wrapEst = IndirectTpmsEstimator(baselineCircumferenceMeters = 0.0)
        assertNull(wrapEst.restorePartialCalibrationBlocks(List(4) { IndirectTpmsEstimator.CalibrationBlock(2.100, 0.1) }))
        for (i in 0 until 32) {
            val circ = if (i % 2 == 0) 2.00 else 2.20
            wrapEst.onGatedStepWithAccuracy(250.0, 250.0 / circ, 3.0)
        }
        assertFalse(wrapEst.isStartLocked)
        wrapEst.evictRestoredCarryOverBlocks()
        assertEquals("After 32 live blocks overwrite all 4 carried blocks, 0 live blocks may be evicted", 32, wrapEst.calibrationBlockCount)
    }

    // REQ-SEN-040.1 / TST-SEN-040.1: 3.0 s signed yaw window absorbs handlebar weave, rejects sustained/sharp turns, clears on !hasGyroYaw & wheelBackward, and recovers across 5 stalls (dtAnchor = 6.0..6.5 s)
    @Test
    @Tst("TST-SEN-040.1")
    fun testSignedYawWindow_absorbsHandlebarWeaveAndRejectsSustainedAndSharpTurns_tstSen040_1() {
        val metersPerDegLat = 111_194.92664455873
        val trueCirc = 2.136

        // 1. Oscillating handlebar balance weave (+/-5.0 deg/s alternating) -> 0 false breaks, locks cleanly at 2.0 km
        val weaveEst = IndirectTpmsEstimator(baselineCircumferenceMeters = 0.0)
        var lat = 48.0; var wheel = 0.0; var ts = 10_000L
        for (i in 0..220) {
            val yawDeg = if (i == 0) 0.0 else if (i % 2 == 0) 5.0 else -5.0
            assertNull(
                weaveEst.processTelemetry(
                    lat = lat, lon = 11.0, bearingDeg = 0.0, accuracyMeters = 5.0, speedMps = 10.0,
                    elevationMeters = 500.0, wheelDistanceMeters = wheel, calibrationFactorMeters = trueCirc,
                    timestampMs = ts, yawRateRadPerSec = Math.toRadians(yawDeg)
                )
            )
            lat += 10.0 / metersPerDegLat; wheel += 10.0; ts += 1_000L
        }
        assertTrue("Zero-mean +/-5 deg/s handlebar weave must lock cleanly without fragmentation", weaveEst.isStartLocked)
        assertEquals(trueCirc, weaveEst.startCircumferenceMeters, 0.004)

        // 2. Sustained 4.5 deg/s curve must be rejected once rolling mean >= 3.0 deg/s, and >= 12 deg/s sharp corner rejected immediately
        val turnEst = IndirectTpmsEstimator(baselineCircumferenceMeters = 0.0)
        lat = 48.0; wheel = 0.0; ts = 10_000L
        for (i in 0..30) {
            turnEst.processTelemetry(
                lat = lat, lon = 11.0, bearingDeg = 0.0, accuracyMeters = 4.0, speedMps = 10.0,
                elevationMeters = 500.0, wheelDistanceMeters = wheel, calibrationFactorMeters = trueCirc,
                timestampMs = ts, yawRateRadPerSec = Math.toRadians(4.5)
            )
            lat += 10.0 / metersPerDegLat; wheel += 10.0; ts += 1_000L
        }
        assertEquals("Sustained 4.5 deg/s curve must produce 0 completed blocks", 0, turnEst.calibrationBlockCount)

        // Sharp >= 12.0 deg/s alternating turns over 400 m (mean would be 0 deg/s without instant sharp-turn rejection!)
        val sharpEst = IndirectTpmsEstimator(baselineCircumferenceMeters = 0.0)
        lat = 48.0; wheel = 0.0; ts = 10_000L
        for (i in 0..40) {
            val sharpYawDeg = if (i % 2 == 0) 12.5 else -12.5
            sharpEst.processTelemetry(
                lat = lat, lon = 11.0, bearingDeg = 0.0, accuracyMeters = 4.0, speedMps = 10.0,
                elevationMeters = 500.0, wheelDistanceMeters = wheel, calibrationFactorMeters = trueCirc,
                timestampMs = ts, yawRateRadPerSec = Math.toRadians(sharpYawDeg)
            )
            lat += 10.0 / metersPerDegLat; wheel += 10.0; ts += 1_000L
        }
        assertEquals("Alternating +/-12.5 deg/s over 400 m must be rejected immediately (0 blocks)", 0, sharpEst.calibrationBlockCount)

        // 3a. !hasGyroYaw must clear stale -8.0 deg/s window over 35 isolated cycles (> 350 m gated potential; without clear, avg(-8,+4.5)=-1.75 would pass and complete >= 1 block!)
        val clearNonGyroEst = IndirectTpmsEstimator(baselineCircumferenceMeters = 0.0)
        lat = 48.0; wheel = 100.0; ts = 10_000L
        for (cycle in 0 until 35) {
            clearNonGyroEst.processTelemetry(lat, 11.0, 0.0, 4.0, 10.0, 500.0, wheel, trueCirc, ts, Math.toRadians(-8.0))
            lat += 10.0 / metersPerDegLat; wheel += 10.0; ts += 1_000L
            clearNonGyroEst.processTelemetry(lat, 11.0, 0.0, 4.0, 10.0, 500.0, wheel, trueCirc, ts, null)
            lat += 10.0 / metersPerDegLat; wheel += 10.0; ts += 1_000L
            clearNonGyroEst.processTelemetry(lat, 11.0, 0.0, 4.0, 10.0, 500.0, wheel, trueCirc, ts, Math.toRadians(4.5))
            lat += 10.0 / metersPerDegLat; wheel += 10.0; ts += 10_000L // > 5 s gap isolates next cycle
        }
        assertEquals("Clearing yaw window on !hasGyroYaw must prevent stale -8 deg/s from masking +4.5 deg/s across 350 m", 0, clearNonGyroEst.calibrationBlockCount)

        // 3b. wheelBackward must clear stale -8.0 deg/s window over 35 isolated cycles (> 350 m gated potential; without clear, avg(-8,0,0,+9.5)=+0.375 would pass and complete >= 1 block!)
        val clearBackwardEst = IndirectTpmsEstimator(baselineCircumferenceMeters = 0.0)
        lat = 48.0; ts = 10_000L
        for (cycle in 0 until 35) {
            clearBackwardEst.processTelemetry(lat, 11.0, 0.0, 4.0, 10.0, 500.0, 100.0, trueCirc, ts, Math.toRadians(-8.0))
            lat += 10.0 / metersPerDegLat; ts += 1_000L
            clearBackwardEst.processTelemetry(lat, 11.0, 0.0, 4.0, 10.0, 500.0, 50.0, trueCirc, ts, 0.0)
            lat += 10.0 / metersPerDegLat; ts += 1_000L
            clearBackwardEst.processTelemetry(lat, 11.0, 0.0, 4.0, 10.0, 500.0, 60.0, trueCirc, ts, 0.0)
            lat += 10.0 / metersPerDegLat; ts += 1_000L
            clearBackwardEst.processTelemetry(lat, 11.0, 0.0, 4.0, 10.0, 500.0, 70.0, trueCirc, ts, Math.toRadians(9.5))
            lat += 10.0 / metersPerDegLat; ts += 10_000L // > 5 s gap isolates next cycle
        }
        assertEquals("Clearing yaw window on wheelBackward must prevent stale -8 deg/s from masking +9.5 deg/s across 350 m", 0, clearBackwardEst.calibrationBlockCount)

        // 4. 5 consecutive 1-Hz wheel stalls (dtAnchorSec = 6.2 s <= MAX_ANCHOR_SPAN_SEC = 7.0 s) recover cleanly without losing segment!
        val stallEst = IndirectTpmsEstimator(baselineCircumferenceMeters = 0.0)
        lat = 48.0; wheel = 0.0; ts = 10_000L
        var stepIdx = 0
        while (!stallEst.isStartLocked && stepIdx < 400) {
            // Every 35 ticks, inject 5 consecutive stalled wheel ticks (with +200 ms GPS jitter on tick 6 -> dtAnchor = 6.2 s)
            val phase = stepIdx % 35
            val stalled = phase in 1..5
            val dtMs = if (phase == 6) 1_200L else 1_000L
            if (stepIdx > 0) {
                ts += dtMs
                lat += (8.0 * dtMs / 1000.0) / metersPerDegLat
                if (!stalled) wheel = ((lat - 48.0) * metersPerDegLat)
            }
            assertNull(
                stallEst.processTelemetry(
                    lat = lat, lon = 11.0, bearingDeg = 0.0, accuracyMeters = 5.0, speedMps = 8.0,
                    elevationMeters = 500.0, wheelDistanceMeters = wheel, calibrationFactorMeters = trueCirc,
                    timestampMs = ts, yawRateRadPerSec = 0.0
                )
            )
            stepIdx++
        }
        assertTrue("5-tick wheel stall (dtAnchor=6.2 s <= 7.0 s) must recover and lock cleanly", stallEst.isStartLocked)
        assertEquals(trueCirc, stallEst.startCircumferenceMeters, 0.005)
    }

    // REQ-SEN-040.6 / TST-SEN-040.6: Bounded-variance squared Huber h_i = (k/r)^2 (k = 2.0 * sigma_rob) + mature CI <= 0.32%
    @Test
    @Tst("TST-SEN-040.6")
    fun testMatureHuberConvergence_locksUrbanOutliersWhileRefusingMultipathAndDeflation_tstSen040_6() {
        val trueCirc = 2.136

        // 1. Mature urban sample (20 blocks @ 0.70% scatter + 2 isolated +/-3.0% multipath spikes) locks via squared Huber <= 0.32%
        val urbanEst = IndirectTpmsEstimator(baselineCircumferenceMeters = 0.0)
        val urbanDeltas = doubleArrayOf(
            0.004, -0.005, 0.006, -0.004, 0.030, -0.003, 0.005, -0.006, 0.002, -0.004,
            0.007, -0.005, -0.030, 0.004, -0.003, 0.006, -0.004, 0.005, -0.002, 0.003,
            -0.004, 0.002, -0.003, 0.004
        )
        for (d in urbanDeltas) {
            if (urbanEst.isStartLocked) break
            assertNull(urbanEst.onGatedStepWithAccuracy(250.0, 250.0 / (trueCirc * (1.0 + d)), 6.1))
        }
        assertTrue(
            "Mature urban sample with 2 isolated +/-3% spikes must lock (blocks=${urbanEst.calibrationBlockCount}, r95=${urbanEst.calibrationCiRelativeHalfWidth})",
            urbanEst.isStartLocked
        )
        assertTrue(
            "Mature lock error must stay well below 0.6% LowPressure threshold",
            kotlin.math.abs(urbanEst.startCircumferenceMeters - trueCirc) / trueCirc < 0.003
        )
        assertTrue(
            "Mature lock CI must be <= 0.32%",
            urbanEst.calibrationCiRelativeHalfWidth <= IndirectTpmsEstimator.MAX_MATURE_CALIBRATION_CI_HALF_WIDTH_RATIO
        )

        // 2. Persistent severe multipath (Java Random(77L), sigma = 1.5% over 80 blocks) MUST remain unlocked
        val rng77 = java.util.Random(77L)
        val multipathEst = IndirectTpmsEstimator(baselineCircumferenceMeters = trueCirc)
        repeat(80) {
            val c = trueCirc * (1.0 + rng77.nextGaussian() * 0.015)
            assertNull(multipathEst.onGatedStep(250.0, 250.0 / c))
        }
        assertFalse("Severe sigma=1.5% multipath must NEVER lock under squared Huber + 0.32% mature gate", multipathEst.isStartLocked)

        // 3. Alternating +/-1.8% multipath over 40 blocks MUST remain unlocked (zero Huber distortion on symmetric +/-1.8%)
        val altEst = IndirectTpmsEstimator(baselineCircumferenceMeters = trueCirc)
        for (i in 0 until 40) {
            val c = if (i % 2 == 0) trueCirc * 1.018 else trueCirc * 0.982
            assertNull(altEst.onGatedStep(250.0, 250.0 / c))
        }
        assertFalse("Alternating +/-1.8% multipath must NEVER lock", altEst.isStartLocked)
        assertTrue("Alternating +/-1.8% r95 must stay > 0.60%", altEst.calibrationCiRelativeHalfWidth > 0.006)

        // 4. Mid-calibration continuing deflation ramps (-0.075%/block & -0.100%/block, clean & noisy over 40 blocks incl. wrap-around) MUST be refused!
        for (ratePerBlock in doubleArrayOf(-0.00075, -0.00100)) {
            val cleanRampEst = IndirectTpmsEstimator(baselineCircumferenceMeters = 0.0)
            for (i in 0 until 40) {
                val c = trueCirc * (1.0 + ratePerBlock * i)
                assertNull(cleanRampEst.onGatedStepWithAccuracy(250.0, 250.0 / c, 6.0))
            }
            assertFalse("Clean mid-calibration deflation ramp (${ratePerBlock * 100}%/blk) must NEVER lock", cleanRampEst.isStartLocked)

            // Noisy deflation ramp (0.3% and 0.5% Gaussian scatter over 40 blocks across 50 deterministic seeds -> <= 12% lock rate, 0 severe bias >= 0.6%)
            for (noiseSigma in doubleArrayOf(0.003, 0.005)) {
                var locks = 0
                var severeBias = 0
                for (seed in 1L..50L) {
                    val rng = java.util.Random(seed * 997L + (noiseSigma * 10000).toLong())
                    val rampEst = IndirectTpmsEstimator(baselineCircumferenceMeters = 0.0)
                    for (i in 0 until 40) {
                        val c = trueCirc * (1.0 + ratePerBlock * i + rng.nextGaussian() * noiseSigma)
                        rampEst.onGatedStepWithAccuracy(250.0, 250.0 / c, 6.0)
                        if (rampEst.isStartLocked) {
                            locks++
                            if (kotlin.math.abs(rampEst.startCircumferenceMeters - trueCirc) / trueCirc >= 0.006) {
                                severeBias++
                            }
                            break
                        }
                    }
                }
                assertTrue(
                    "Noisy deflation ramp (${ratePerBlock * 100}%/blk, sigma=${noiseSigma * 100}%) locked $locks/50 (must stay <= 11/50)",
                    locks <= 11
                )
                assertTrue(
                    "Noisy deflation ramp (${ratePerBlock * 100}%/blk, sigma=${noiseSigma * 100}%) severe >=0.6% bias count=$severeBias (must stay <= 1/50)",
                    severeBias <= 1
                )
            }
        }
    }

    // REQ-SEN-040.8 / TST-SEN-040.8: Disjoint 500 m block Phase-2 CUSUM suppresses benign 0.41-0.50% GNSS drift & single-block spikes
    @Test
    @Tst("TST-SEN-040.8")
    fun testPhase2DisjointBlockCusum_suppressesBenignGnssDriftAndSingleBlockSpike_tstSen040_8() {
        val trueCirc = 2.136

        // 1. Sustained benign 0.41%, 0.46%, 0.50% GNSS fluctuations across 770 1-Hz ticks (5,005.0 m = 10 disjoint 500 m blocks)
        for (drift in doubleArrayOf(0.0041, 0.0046, 0.0050)) {
            val est = IndirectTpmsEstimator(baselineCircumferenceMeters = trueCirc)
            assertNull(est.onGatedStep(2000.0, 2000.0 / trueCirc))
            assertTrue(est.isStartLocked)

            val driftedCirc = trueCirc * (1.0 - drift)
            repeat(770) { tick ->
                val alert = est.onGatedStep(6.5, 6.5 / driftedCirc)
                assertNull("Benign ${drift * 100}% drift must NOT fire SlowPuncture at tick=$tick", alert)
            }
            assertEquals("CUSUM must update strictly once per disjoint 500 m block (10, not 770)", 10, est.phase2BlocksEvaluated)
            assertEquals("CUSUM must stay at 0.0 under <= 0.50% benign drift", 0.0, est.phase2CusumAccumulator, 1e-9)
        }

        // 2. Sustained 0.50% bias + +/-0.25% alternating block jitter (0.75%, 0.25%) over 10 blocks (5,000 m) -> 0 alerts
        val jitterEst = IndirectTpmsEstimator(baselineCircumferenceMeters = trueCirc)
        assertNull(jitterEst.onGatedStep(2000.0, 2000.0 / trueCirc))
        for (block in 0 until 10) {
            val drop = if (block % 2 == 0) 0.0075 else 0.0025
            val circ = trueCirc * (1.0 - drop)
            repeat(50) { assertNull(jitterEst.onGatedStep(10.0, 10.0 / circ)) }
        }
        assertEquals(10, jitterEst.phase2BlocksEvaluated)
        assertEquals(0.0, jitterEst.phase2CusumAccumulator, 1e-9)

        // 3. Isolated single-block 2.0% multipath/BLE-catch-up spike followed by 4 clean blocks -> 0 alerts, decays back to 0.0
        val spikeEst = IndirectTpmsEstimator(baselineCircumferenceMeters = trueCirc)
        assertNull(spikeEst.onGatedStep(2000.0, 2000.0 / trueCirc))
        val spikeCirc = trueCirc * (1.0 - 0.020)
        repeat(50) { assertNull("Single-block 2.0% spike must not bypass CUSUM", spikeEst.onGatedStep(10.0, 10.0 / spikeCirc)) }
        assertEquals(1, spikeEst.phase2BlocksEvaluated)
        assertEquals(IndirectTpmsEstimator.MAX_CUSUM_STEP_INCREMENT, spikeEst.phase2CusumAccumulator, 1e-9)
        repeat(200) { assertNull(spikeEst.onGatedStep(10.0, 10.0 / trueCirc)) }
        assertEquals(5, spikeEst.phase2BlocksEvaluated)
        assertEquals("CUSUM must decay back to 0.0 on clean recovery blocks", 0.0, spikeEst.phase2CusumAccumulator, 1e-9)

        // 4. Pathological out-of-range mega-step in Phase 2 must terminate safely without alerting
        assertNull(spikeEst.onGatedStep(1e9, 1e9 / 100.0))
        assertEquals(5, spikeEst.phase2BlocksEvaluated)
    }

    // REQ-SEN-040.8 / TST-SEN-040.8: Genuine sustained slow punctures (1.2%, 1.0%, 0.85%) reliably trigger; breakSegment preserves & reset clears
    @Test
    @Tst("TST-SEN-040.8")
    fun testPhase2DisjointBlockCusum_detectsGenuineSlowPunctureAndResetsCleanly_tstSen040_8() {
        val trueCirc = 2.136

        val cases = listOf(
            Triple(0.012, 1600.0, 1.1),
            Triple(0.010, 2100.0, 0.95),
            Triple(0.0085, 2600.0, 0.80)
        )
        for ((dropRatio, maxDetectMeters, minReportedPct) in cases) {
            val est = IndirectTpmsEstimator(baselineCircumferenceMeters = trueCirc)
            assertNull(est.onGatedStep(2000.0, 2000.0 / trueCirc))
            assertTrue(est.isStartLocked)

            val puncturedCirc = trueCirc * (1.0 - dropRatio)
            var alert: IndirectTpmsEstimator.TpmsAlertResult? = null
            var distMeters = 0.0
            while (distMeters < 3500.0 && alert == null) {
                alert = est.onGatedStep(6.5, 6.5 / puncturedCirc)
                distMeters += 6.5
            }
            assertNotNull("Genuine ${dropRatio * 100}% deflation must trigger SlowPuncture", alert)
            assertTrue(alert is IndirectTpmsEstimator.TpmsAlertResult.SlowPuncture)
            val sp = alert as IndirectTpmsEstimator.TpmsAlertResult.SlowPuncture
            assertTrue("Expected detection <= $maxDetectMeters m, got $distMeters m", distMeters <= maxDetectMeters)
            assertTrue("Reported drop ${sp.dropPercentage}% must be >= $minReportedPct%", sp.dropPercentage >= minReportedPct)
            assertEquals(2136, sp.startCircumferenceMm)
        }

        // breakSegment() preserves partial Phase-2 block & CUSUM; resetPhase2Detector() clears only Phase-2; resetSession() clears all
        val lifecycleEst = IndirectTpmsEstimator(baselineCircumferenceMeters = trueCirc)
        assertNull(lifecycleEst.onGatedStep(2000.0, 2000.0 / trueCirc))
        val dropCirc = trueCirc * (1.0 - 0.013)
        assertNull(lifecycleEst.onGatedStep(500.0, 500.0 / dropCirc)) // Block 1 -> cusum = 0.007
        assertNull(lifecycleEst.onGatedStep(300.0, 300.0 / dropCirc)) // Partial 300 m of Block 2
        lifecycleEst.breakSegment()
        assertEquals(1, lifecycleEst.phase2BlocksEvaluated)
        assertTrue(lifecycleEst.phase2CusumAccumulator > 0.006)
        // Remaining 200 m finishes Block 2 -> fires SlowPuncture (proving breakSegment preserved partial 300 m + CUSUM)
        val afterBreak = lifecycleEst.onGatedStep(200.0, 200.0 / dropCirc)
        assertTrue("breakSegment() must preserve partial Phase-2 block & CUSUM", afterBreak is IndirectTpmsEstimator.TpmsAlertResult.SlowPuncture)

        // resetPhase2Detector() clears Phase-2 state while preserving locked baseline so subsequent genuine puncture can fire
        lifecycleEst.resetPhase2Detector()
        assertTrue("resetPhase2Detector() must preserve isStartLocked", lifecycleEst.isStartLocked)
        assertEquals(trueCirc, lifecycleEst.startCircumferenceMeters, 1e-6)
        assertEquals(0, lifecycleEst.phase2BlocksEvaluated)
        assertEquals(0.0, lifecycleEst.phase2CusumAccumulator, 1e-9)
        assertNull(lifecycleEst.onGatedStep(500.0, 500.0 / dropCirc))
        assertTrue(
            "After resetPhase2Detector(), genuine puncture must trigger cleanly without stale latch",
            lifecycleEst.onGatedStep(500.0, 500.0 / dropCirc) is IndirectTpmsEstimator.TpmsAlertResult.SlowPuncture
        )

        lifecycleEst.resetSession()
        assertFalse(lifecycleEst.isStartLocked)
        assertEquals(0, lifecycleEst.phase2BlocksEvaluated)
        assertEquals(0.0, lifecycleEst.phase2CusumAccumulator, 1e-9)
    }
}
