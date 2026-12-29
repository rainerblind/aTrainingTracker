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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

/**
 * Unit tests for [AttFusedColdStartHelper] covering cold-start corroborated pin release,
 * indoor oscillating multipath rejection, raw-chord heading seeding, and calibrated bounded
 * Doppler speed variance (REQ-FIL-036.1, REQ-FIL-036.2, TST-FIL-036.1, TST-FIL-036.2, ATT-9158).
 */
class AttFusedColdStartHelperTest {

    // REQ-FIL-036.1 / TST-FIL-036.1
    @Test
    fun testDirectedOutdoorMotion_releasesColdStartPinAndSeedsSouthHeading_tstFil036_1() {
        val helper = AttFusedColdStartHelper()

        // t = 0: stationary anchor
        val d0 = helper.evaluateStep(
            eastM = 0.0, northM = 0.0, accuracyMeters = 18.9, timestampMs = 1_000L,
            hasTrustedGpsSpeed = true, gpsSpeedMps = 0.0, bearingDeg = null,
            isWheelMoving = false, isStationary = true, isStationaryByClassifier = false, activeMotionModeOrSteps = false
        )
        assertFalse(d0.shouldReleasePin)
        assertNull(d0.seedHeadingRad)

        // t = 1..3 s: steady running South at 2.0 m/s under 16 m cold-start accuracy
        val d1 = helper.evaluateStep(
            eastM = 0.0, northM = -2.0, accuracyMeters = 17.5, timestampMs = 2_000L,
            hasTrustedGpsSpeed = true, gpsSpeedMps = 2.0, bearingDeg = null,
            isWheelMoving = false, isStationary = false, isStationaryByClassifier = false, activeMotionModeOrSteps = true
        )
        assertFalse("1 moving fix must not release pin yet", d1.shouldReleasePin)
        assertTrue("Unanchored heading must decouple position-velocity before seed", d1.decouplePositionVelocity)

        val d2 = helper.evaluateStep(
            eastM = 0.1, northM = -4.0, accuracyMeters = 16.0, timestampMs = 3_000L,
            hasTrustedGpsSpeed = true, gpsSpeedMps = 2.0, bearingDeg = null,
            isWheelMoving = false, isStationary = false, isStationaryByClassifier = false, activeMotionModeOrSteps = true
        )
        assertFalse("2 samples (< 3) must wait for directed 2-interval confirmation", d2.shouldReleasePin)

        val d3 = helper.evaluateStep(
            eastM = -0.1, northM = -6.0, accuracyMeters = 15.0, timestampMs = 4_000L,
            hasTrustedGpsSpeed = true, gpsSpeedMps = 2.0, bearingDeg = null,
            isWheelMoving = false, isStationary = false, isStationaryByClassifier = false, activeMotionModeOrSteps = true
        )
        assertTrue("3 directed moving fixes (>= 3.0 m, straightness >= 0.55) must release cold-start pin", d3.shouldReleasePin)
        assertNotNull("Directed >= 4.0 m progression must emit one-shot raw-chord heading seed", d3.seedHeadingRad)
        assertEquals(-PI / 2.0, d3.seedHeadingRad!!, 0.12)
        assertFalse("Seeded tick must allow coupled updates", d3.decouplePositionVelocity)
    }

    // REQ-FIL-036.1 / TST-FIL-036.1
    @Test
    fun testIndoorHandheldOscillatingMultipath_rejectedByAntiOscillationGuard_tstFil036_1() {
        val helper = AttFusedColdStartHelper()

        // Oscillating indoor multipath around origin (±6 m East/West) with spurious 1.5 m/s Doppler
        val bounces = listOf(
            Pair(5.5, 0.5),
            Pair(-5.5, -0.5),
            Pair(5.0, 0.2),
            Pair(-5.0, -0.3),
            Pair(4.5, 0.4),
            Pair(-4.5, -0.2)
        )
        for ((idx, pos) in bounces.withIndex()) {
            val decision = helper.evaluateStep(
                eastM = pos.first,
                northM = pos.second,
                accuracyMeters = 15.0,
                timestampMs = 1_000L + idx * 1_000L,
                hasTrustedGpsSpeed = true,
                gpsSpeedMps = 1.5,
                bearingDeg = null,
                isWheelMoving = false,
                isStationary = false,
                isStationaryByClassifier = false,
                activeMotionModeOrSteps = true
            )
            assertFalse(
                "Oscillating indoor multipath at step $idx must NOT release cold-start pin",
                decision.shouldReleasePin
            )
            assertNull(
                "Oscillating indoor multipath at step $idx must NOT seed bogus heading",
                decision.seedHeadingRad
            )
        }
    }

    // REQ-FIL-036.2 / TST-FIL-036.2
    @Test
    fun testCalibratedDopplerSpeedVariance_boundsTrustedFixesAndPreservesUntrustedDistrust_tstFil036_2() {
        // Trusted GNSS fixes (0 < acc <= 20.0 m) stay bounded in [0.25, 2.25]
        assertEquals(0.25, AttFusedColdStartHelper.calibratedDopplerSpeedVariance(3.0), 1e-6)
        assertEquals(0.64, AttFusedColdStartHelper.calibratedDopplerSpeedVariance(10.0), 1e-6)
        val coldStartVar = AttFusedColdStartHelper.calibratedDopplerSpeedVariance(18.9)
        assertTrue("18.9 m cold-start fix variance must stay <= 2.25 (was $coldStartVar)", coldStartVar in 2.0..2.25)
        assertEquals(2.25, AttFusedColdStartHelper.calibratedDopplerSpeedVariance(20.0), 1e-6)

        // Untrusted GNSS fixes (acc > 20.0 m) retain coarse distrust variance max(0.5, (acc * 0.25)^2)
        val degraded25 = AttFusedColdStartHelper.calibratedDopplerSpeedVariance(25.0)
        assertEquals(39.0625, degraded25, 1e-6)
        val degraded40 = AttFusedColdStartHelper.calibratedDopplerSpeedVariance(40.0)
        assertEquals(100.0, degraded40, 1e-6)

        // Non-finite / non-positive fallback
        assertEquals(1.0, AttFusedColdStartHelper.calibratedDopplerSpeedVariance(Double.NaN), 1e-6)
        assertEquals(1.0, AttFusedColdStartHelper.calibratedDopplerSpeedVariance(0.0), 1e-6)
        assertTrue(abs(AttFusedColdStartHelper.calibratedDopplerSpeedVariance(-5.0) - 1.0) < 1e-6)
    }

    @Test
    @Tst("TST-FIL-071.2")
    fun testPoorColdStartAnchorLifecycleAndPauseResumeHeadingReset_tstFil071_2_3() {
        val helper = AttFusedColdStartHelper()

        // Tight anchor <= 12 m does not arm provisional poor-anchor state
        helper.recordInitialAnchor(9.5)
        assertTrue(helper.currentPoorColdStartAnchorAccuracy().isNaN())

        // Poor anchor > 12 m arms provisional state until <= 10 m fix converges within <= 2.0 m
        helper.recordInitialAnchor(17.86)
        assertEquals(17.86, helper.currentPoorColdStartAnchorAccuracy(), 1e-6)
        helper.onStationaryAnchorUpdated(accuracyMeters = 12.0, residualMeters = 1.0)
        assertEquals(17.86, helper.currentPoorColdStartAnchorAccuracy(), 1e-6)
        helper.onStationaryAnchorUpdated(accuracyMeters = 9.2, residualMeters = 4.5)
        assertEquals(17.86, helper.currentPoorColdStartAnchorAccuracy(), 1e-6)
        helper.onStationaryAnchorUpdated(accuracyMeters = 9.2, residualMeters = 1.5)
        assertTrue(helper.currentPoorColdStartAnchorAccuracy().isNaN())

        // clearPoorColdStartAnchor clears active provisional anchor; resetHeadingAnchor clears heading & window
        helper.recordInitialAnchor(18.0)
        helper.clearPoorColdStartAnchor()
        assertTrue(helper.currentPoorColdStartAnchorAccuracy().isNaN())

        helper.markHeadingAnchored()
        assertTrue(helper.hasAnchoredHeading)
        helper.resetHeadingAnchor()
        assertFalse(helper.hasAnchoredHeading)
    }

    @Test
    @Tst("TST-STB-050.3")
    fun freshFastWheelSpeed_releasesPinOnTick1_whileSlowWheelAndNoWheelKeepExistingGuards() {
        val helper = AttFusedColdStartHelper()

        // Stationary anchor at t = 0
        helper.evaluateStep(
            eastM = 0.0, northM = 0.0, accuracyMeters = 18.0, timestampMs = 1_000L,
            hasTrustedGpsSpeed = true, gpsSpeedMps = 0.0, bearingDeg = null,
            isWheelMoving = false, isStationary = true, isStationaryByClassifier = false, activeMotionModeOrSteps = false
        )

        // Slow wheel nudge (< 1.5 m/s) on Tick 1 must NOT release immediately
        val slowTick1 = helper.evaluateStep(
            eastM = 0.2, northM = 0.2, accuracyMeters = 18.0, timestampMs = 2_000L,
            hasTrustedGpsSpeed = true, gpsSpeedMps = 0.0, bearingDeg = null,
            isWheelMoving = true, isStationary = false, isStationaryByClassifier = false, activeMotionModeOrSteps = false,
            freshWheelSpeedMps = 0.8
        )
        assertFalse("Slow wheel nudge (< 1.5 m/s) on Tick 1 must wait for 2nd fix", slowTick1.shouldReleasePin)

        // Reset via stationary tick, then fast BLE wheel >= 1.5 m/s releases on Tick 1 even with 23 m GPS accuracy
        helper.evaluateStep(
            eastM = 0.0, northM = 0.0, accuracyMeters = 18.0, timestampMs = 3_000L,
            hasTrustedGpsSpeed = true, gpsSpeedMps = 0.0, bearingDeg = null,
            isWheelMoving = false, isStationary = true, isStationaryByClassifier = false, activeMotionModeOrSteps = false
        )
        val fastTick1 = helper.evaluateStep(
            eastM = 0.5, northM = 0.5, accuracyMeters = 23.0, timestampMs = 4_000L,
            hasTrustedGpsSpeed = false, gpsSpeedMps = Double.NaN, bearingDeg = null,
            isWheelMoving = true, isStationary = false, isStationaryByClassifier = false, activeMotionModeOrSteps = false,
            freshWheelSpeedMps = 1.76
        )
        assertTrue("Fresh moving wheel >= 1.5 m/s must release cold-start pin on Tick 1", fastTick1.shouldReleasePin)

        // Non-wheel indoor GPS wander stays blocked even if freshWheelSpeedMps were non-zero when isWheelMoving = false
        val noWheel = AttFusedColdStartHelper()
        val wander = noWheel.evaluateStep(
            eastM = 1.0, northM = 0.5, accuracyMeters = 16.0, timestampMs = 5_000L,
            hasTrustedGpsSpeed = true, gpsSpeedMps = 1.8, bearingDeg = null,
            isWheelMoving = false, isStationary = false, isStationaryByClassifier = false, activeMotionModeOrSteps = true,
            freshWheelSpeedMps = 2.0
        )
        assertFalse("Non-wheel fix must never trigger immediate wheel release", wander.shouldReleasePin)
    }

    @Test
    @Tst("TST-FIL-103.2")
    fun testCorroboratedSlowWalkUnpinDownTo025Mps_andOscillatingMultipathStillBlocked_tstFil103_2() {
        // 1. Corroborated slow walk with clamped 0.0 m/s Doppler + 0.55 m/s gnssDispSpeed releases after >= 3 directed fixes (>= 3 m)
        val walkHelper = AttFusedColdStartHelper()
        walkHelper.evaluateStep(0.0, 0.0, 14.0, 1_000L, true, 0.0, null, false, true, false, false)
        val w1 = walkHelper.evaluateStep(0.0, 1.5, 14.0, 4_000L, true, 0.0, null, false, false, false, true, 0.0, 0.55, true)
        assertFalse("1st fix must not release yet", w1.shouldReleasePin)
        val w2 = walkHelper.evaluateStep(0.0, 3.0, 14.0, 7_000L, true, 0.0, null, false, false, false, true, 0.0, 0.55, true)
        assertFalse("2nd fix (< 3 samples) must not release yet", w2.shouldReleasePin)
        val w3 = walkHelper.evaluateStep(0.0, 4.5, 14.0, 10_000L, true, 0.0, null, false, false, false, true, 0.0, 0.55, true)
        assertTrue("3 directed corroborated slow-walk fixes (>= 3 m) must release pin", w3.shouldReleasePin)

        // 2. Corroborated 0.30 m/s Doppler slow walk releases, while uncorroborated 0.35 m/s or < 0.25 m/s stays pinned
        val slowDoppler = AttFusedColdStartHelper()
        val uncorroborated = AttFusedColdStartHelper()
        val tooSlow = AttFusedColdStartHelper()
        var releasedCorrob = false
        for (i in 0 until 4) {
            val ts = 1_000L + i * 3_500L
            val y = i * 1.2
            val yTooSlow = i * 0.6
            releasedCorrob = slowDoppler.evaluateStep(0.0, y, 14.0, ts, true, 0.30, null, false, false, false, true, 0.0, Double.NaN, true).shouldReleasePin
            assertFalse("Uncorroborated 0.35 m/s must stay pinned", uncorroborated.evaluateStep(0.0, y, 14.0, ts, true, 0.35, null, false, false, false, true, 0.0, Double.NaN, false).shouldReleasePin)
            assertFalse("Sub-0.25 m/s drift must stay pinned", tooSlow.evaluateStep(0.0, yTooSlow, 14.0, ts, true, 0.20, null, false, false, false, true, 0.0, 0.20, true).shouldReleasePin)
        }
        assertTrue("Corroborated 0.30 m/s slow walk across >= 3 m directed path must release pin", releasedCorrob)

        // 3. Oscillating indoor multipath remains blocked even when isWalkingCorroborated = true
        val oscHelper = AttFusedColdStartHelper()
        val bounces = listOf(4.0 to 0.0, -4.0 to 0.0, 4.0 to 0.0, -4.0 to 0.0)
        for ((idx, pos) in bounces.withIndex()) {
            val dec = oscHelper.evaluateStep(pos.first, pos.second, 14.0, 1_000L + idx * 1_000L, true, 0.0, null, false, false, false, true, 0.0, 0.80, true)
            assertFalse("Oscillating multipath must remain blocked at idx=$idx", dec.shouldReleasePin)
        }
    }
}
