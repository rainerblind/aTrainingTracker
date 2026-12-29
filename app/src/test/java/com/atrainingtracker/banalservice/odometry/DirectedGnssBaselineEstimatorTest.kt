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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class DirectedGnssBaselineEstimatorTest {

    private val baseLat = 48.6567
    private val baseLon = 9.0545
    private val degPerMeterLat = 1.0 / (Math.toRadians(1.0) * DirectedGnssBaselineEstimator.EARTH_RADIUS_METERS)
    private val degPerMeterLon = degPerMeterLat / cos(Math.toRadians(baseLat))

    @Test
    @Tst("TST-FIL-074.2")
    fun testCalibratedDopplerVariance_leavesOpenSkyAndWheelUntouchedAndInflatesShadowed_tstFil074_2() {
        // Open-sky <= 10 m untouched
        assertEquals(
            AttFusedColdStartHelper.calibratedDopplerSpeedVariance(6.0),
            DirectedGnssBaselineEstimator.calibratedDopplerVariance(6.0, suppressForWheel = false),
            1e-9
        )
        assertEquals(
            AttFusedColdStartHelper.calibratedDopplerSpeedVariance(10.0),
            DirectedGnssBaselineEstimator.calibratedDopplerVariance(10.0, suppressForWheel = false),
            1e-9
        )
        // Wheel active OR stale-held untouched even under acc = 18.9 m (REQ-FIL-070.2)
        assertEquals(
            AttFusedColdStartHelper.calibratedDopplerSpeedVariance(18.9),
            DirectedGnssBaselineEstimator.calibratedDopplerVariance(18.9, suppressForWheel = true),
            1e-9
        )
        // Shadowed non-wheel acc = 18.9 m follows C0 canopy ramp capped at MAX_CANOPY_DOPPLER_VARIANCE (64.0)
        val shadowedVar = DirectedGnssBaselineEstimator.calibratedDopplerVariance(18.9, suppressForWheel = false)
        assertEquals(DirectedGnssBaselineEstimator.MAX_CANOPY_DOPPLER_VARIANCE, shadowedVar, 1e-6)
        assertTrue(shadowedVar > AttFusedColdStartHelper.calibratedDopplerSpeedVariance(18.9))
    }

    @Test
    @Tst("TST-FIL-085.1")
    fun testCanopyDopplerVarianceInflationCurveAndWheelOpenSkyPreservation_tstFil085_1() {
        // Open-sky <= 10.0 m & external-speed suppressForWheel=true remain bit-exact untouched
        for (acc in listOf(3.0, 6.0, 8.0, 10.0)) {
            assertEquals(
                AttFusedColdStartHelper.calibratedDopplerSpeedVariance(acc),
                DirectedGnssBaselineEstimator.calibratedDopplerVariance(acc, suppressForWheel = false),
                1e-9
            )
        }
        for (acc in listOf(10.5, 12.0, 14.0, 18.9, 25.0, 32.0)) {
            assertEquals(
                AttFusedColdStartHelper.calibratedDopplerSpeedVariance(acc),
                DirectedGnssBaselineEstimator.calibratedDopplerVariance(acc, suppressForWheel = true),
                1e-9
            )
        }
        // C0 continuity at lower boundary 10.0 m (0.64 -> 0.664225 at 10.01 m) & upper handoff 32.0 m (64.0)
        val at10 = DirectedGnssBaselineEstimator.calibratedDopplerVariance(10.0, suppressForWheel = false)
        val justAbove10 = DirectedGnssBaselineEstimator.calibratedDopplerVariance(10.01, suppressForWheel = false)
        assertEquals(0.64, at10, 1e-9)
        assertEquals(0.815 * 0.815, justAbove10, 1e-6)
        assertTrue("Ramp must be C0-continuous at 10.0 m (no step jump)", justAbove10 - at10 < 0.05)

        assertEquals(1.55 * 1.55, DirectedGnssBaselineEstimator.calibratedDopplerVariance(10.5, false), 1e-6)
        assertEquals(2.30 * 2.30, DirectedGnssBaselineEstimator.calibratedDopplerVariance(11.0, false), 1e-6)
        assertEquals(3.80 * 3.80, DirectedGnssBaselineEstimator.calibratedDopplerVariance(12.0, false), 1e-6)
        assertEquals(6.80 * 6.80, DirectedGnssBaselineEstimator.calibratedDopplerVariance(14.0, false), 1e-6)
        assertEquals(64.0, DirectedGnssBaselineEstimator.calibratedDopplerVariance(16.0, false), 1e-6)
        assertEquals(64.0, DirectedGnssBaselineEstimator.calibratedDopplerVariance(20.0, false), 1e-6)
        assertEquals(64.0, DirectedGnssBaselineEstimator.calibratedDopplerVariance(32.0, false), 1e-6)
        // Exact C0 handoff above 32.0 m to (acc * 0.25)^2
        assertEquals(144.0, DirectedGnssBaselineEstimator.calibratedDopplerVariance(48.0, false), 1e-6)
        assertEquals(
            AttFusedColdStartHelper.calibratedDopplerSpeedVariance(Double.NaN),
            DirectedGnssBaselineEstimator.calibratedDopplerVariance(Double.NaN, false),
            1e-9
        )
    }

    @Test
    @Tst("TST-FIL-074.2")
    fun testStraightDegradedRunEmitsAccurateBaseline_whileOpenSkyWheelAndStaleWheelSuppress_tstFil074_2() {
        val est = DirectedGnssBaselineEstimator()
        val trueSpeed = 2.15
        var lastEstimate: BaselineSpeedEstimate? = null
        for (sec in 0..12) {
            val lat = baseLat + (sec * trueSpeed) * degPerMeterLat
            val res = est.recordAndEvaluateBaseline(
                lat = lat, lon = baseLon, accuracyMeters = 18.5, timestampMs = sec * 1_000L,
                isStationary = false, isPausedOrIndoor = false, suppressForWheel = false, activeMotionEvidence = true
            )
            if (sec < 8) {
                assertNull("Must not emit before 8 s baseline (sec=$sec)", res)
            } else {
                lastEstimate = res
            }
        }
        assertNotNull("Expected 8-16 s directed baseline estimate on straight 18.5 m run", lastEstimate)
        assertEquals(trueSpeed, lastEstimate!!.speedMps, 0.05)
        assertTrue("Variance must be >= 0.30 (was ${lastEstimate.variance})", lastEstimate.variance >= 0.30)
        assertTrue("Straightness must be >= 0.78 (was ${lastEstimate.straightness})", lastEstimate.straightness >= 0.98)

        // Open sky (acc = 8.0 m <= 10 m) returns null
        assertNull(
            est.recordAndEvaluateBaseline(
                baseLat + (13 * trueSpeed) * degPerMeterLat, baseLon, 8.0, 13_000L,
                isStationary = false, isPausedOrIndoor = false, suppressForWheel = false, activeMotionEvidence = true
            )
        )
        // Fresh or stale-held wheel (suppressForWheel = true) returns null
        assertNull(
            est.recordAndEvaluateBaseline(
                baseLat + (14 * trueSpeed) * degPerMeterLat, baseLon, 18.5, 14_000L,
                isStationary = false, isPausedOrIndoor = false, suppressForWheel = true, activeMotionEvidence = true
            )
        )
        // No active motion evidence returns null
        assertNull(
            est.recordAndEvaluateBaseline(
                baseLat + (15 * trueSpeed) * degPerMeterLat, baseLon, 18.5, 15_000L,
                isStationary = false, isPausedOrIndoor = false, suppressForWheel = false, activeMotionEvidence = false
            )
        )
    }

    @Test
    @Tst("TST-FIL-074.2")
    fun testCurvedSwitchbackAndSparseDropoutUTurnRejected_andLifecycleClearsRing_tstFil074_2() {
        // 1. Hairpin 180-deg switchback (5 s North, 5 s South -> straightness ~ 0.0 < 0.78)
        val switchback = DirectedGnssBaselineEstimator()
        for (sec in 0..10) {
            val northM = if (sec <= 5) sec * 2.5 else (10 - sec) * 2.5
            val res = switchback.recordAndEvaluateBaseline(
                baseLat + northM * degPerMeterLat, baseLon, 18.0, sec * 1_000L,
                isStationary = false, isPausedOrIndoor = false, suppressForWheel = false, activeMotionEvidence = true
            )
            assertNull("Hairpin switchback must be rejected (sec=$sec)", res)
        }

        // 2. Tight R = 10 m circle at 3.5 m/s over 10 s (straightness < 0.78)
        val tightCircle = DirectedGnssBaselineEstimator()
        for (sec in 0..12) {
            val theta = (sec * 3.5) / 10.0
            val res = tightCircle.recordAndEvaluateBaseline(
                baseLat + (10.0 * sin(theta)) * degPerMeterLat,
                baseLon + (10.0 * cos(theta)) * degPerMeterLon,
                16.0, sec * 1_000L,
                isStationary = false, isPausedOrIndoor = false, suppressForWheel = false, activeMotionEvidence = true
            )
            if (sec >= 8) assertNull("Tight R=10m curve must be rejected at sec=$sec", res)
        }

        // 3. Sparse > 5 s dropout spanning an unobserved U-turn (only 2 fixes 9 s apart -> MUST reject!)
        val sparse = DirectedGnssBaselineEstimator()
        sparse.recordAndEvaluateBaseline(baseLat, baseLon, 16.0, 1_000L, false, false, false, true)
        sparse.recordAndEvaluateBaseline(baseLat + 2.5 * degPerMeterLat, baseLon, 16.0, 2_000L, false, false, false, true)
        val afterGap = sparse.recordAndEvaluateBaseline(
            baseLat + 25.0 * degPerMeterLat, baseLon, 16.0, 10_000L, false, false, false, true
        )
        assertNull("Step gap > 5 s must clear ring and reject sparse straightness=1.0 spoof", afterGap)
        assertEquals(1, sparse.baselineRingSizeForTest())

        // 4. Pause / indoor / stationary clears ring; non-finite, > 38 m, backward timestamps ignored safely
        assertNull(sparse.recordAndEvaluateBaseline(Double.NaN, baseLon, 16.0, 11_000L, false, false, false, true))
        assertNull(sparse.recordAndEvaluateBaseline(baseLat, baseLon, 45.0, 11_000L, false, false, false, true))
        assertNull(sparse.recordAndEvaluateBaseline(baseLat, baseLon, 16.0, 9_000L, false, false, false, true))
        assertNull(sparse.recordAndEvaluateBaseline(baseLat, baseLon, 16.0, 11_000L, false, isPausedOrIndoor = true, false, true))
        assertEquals(0, sparse.baselineRingSizeForTest())
    }

    @Test
    @Tst("TST-FIL-074.2")
    fun testRawGnssDisplacementSpeedAndStandstillClusterParity_tstFil074_2() {
        val est = DirectedGnssBaselineEstimator()
        // Clustered standstill over 4 s within 1.5 m -> returns 0.0
        for (sec in 0..4) {
            val jitter = if (sec % 2 == 0) 0.2 else -0.2
            val spd = est.computeRawGnssDisplacementSpeedMps(
                baseLat + jitter * degPerMeterLat, baseLon, 5.0, sec * 1_000L
            )
            if (sec >= 3) assertEquals(0.0, spd ?: -1.0, 1e-6)
        }
        // Moving escape (> max(3.5, 0.85 * 5.0) = 4.25 m) -> detects moving speed
        val moveSpd = est.computeRawGnssDisplacementSpeedMps(
            baseLat + 10.0 * degPerMeterLat, baseLon, 5.0, 6_000L
        )
        assertNotNull("Expected detected raw GNSS displacement speed", moveSpd)
        assertTrue("Expected positive displacement speed (was $moveSpd)", moveSpd!! in 1.5..6.0)
    }
}
