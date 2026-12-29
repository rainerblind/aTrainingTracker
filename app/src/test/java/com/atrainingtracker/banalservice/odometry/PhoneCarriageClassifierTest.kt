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
 * along with this program.  If not, see https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.banalservice.odometry

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Unit tests verifying 50-Hz [PhoneCarriageClassifier] classification accuracy across all
 * 9 [PhoneCarriageMode] states, transition hysteresis, glance detection, `Zum Bäcker`
 * dismount timeline, and missing-sensor fallback (REQ-FIL-028.1, TST-FIL-028.1, ATT-8890).
 */
// Linked test specs: TST-FIL-028, TST-FIL-034, TST-FIL-035, TST-FIL-039, TST-FIL-043, TST-FIL-044,
// TST-FIL-047, TST-FIL-050, TST-FIL-052, TST-FIL-053, TST-FIL-056, TST-FIL-057, TST-FIL-061, TST-FIL-062, TST-FIL-068, TST-FIL-073, TST-FIL-079
class PhoneCarriageClassifierTest {

    private fun quaternionFromEulerXDeg(tiltDeg: Double): FloatArray {
        val halfRad = Math.toRadians(tiltDeg) * 0.5
        return floatArrayOf(sin(halfRad).toFloat(), 0f, 0f, cos(halfRad).toFloat())
    }

    private fun quaternionFromTiltAndRollDeg(pitchDeg: Double, rollDeg: Double): FloatArray {
        val hx = Math.toRadians(pitchDeg) * 0.5
        val hy = Math.toRadians(rollDeg) * 0.5
        val cx = cos(hx); val sx = sin(hx)
        val cy = cos(hy); val sy = sin(hy)
        return floatArrayOf(
            (sx * cy).toFloat(),
            (cx * sy).toFloat(),
            (-sx * sy).toFloat(),
            (cx * cy).toFloat()
        )
    }

    /**
     * Feeds body-frame acceleration aligned with the quaternion's world `+Z` (gravity) unit vector
     * so synthetic waist-belt tilts do not project phantom `0.5 * f_step` gravity leakage into world-Z.
     */
    private fun ingestWorldVerticalAccel(
        classifier: PhoneCarriageClassifier,
        rotVec: FloatArray,
        worldZTotalMps2: Double,
        timestampMs: Long
    ) {
        val qx = rotVec[0].toDouble()
        val qy = rotVec[1].toDouble()
        val qz = rotVec[2].toDouble()
        val qw = rotVec[3].toDouble()
        val gx = 2.0 * (qx * qz - qw * qy)
        val gy = 2.0 * (qy * qz + qw * qx)
        val gz = 1.0 - 2.0 * (qx * qx + qy * qy)
        classifier.ingestAccelerometer(
            worldZTotalMps2 * gx,
            worldZTotalMps2 * gy,
            worldZTotalMps2 * gz,
            timestampMs
        )
    }

    private fun feedWindow50Hz(
        classifier: PhoneCarriageClassifier,
        startMs: Long,
        durationMs: Long,
        basePitchDeg: Double,
        pitchAmpDeg: Double,
        oscFreqHz: Double,
        yawAmpRadPerSec: Double,
        baroAmpM: Double,
        speedMps: Double,
        wheelSpeedMps: Double? = null,
        stepFreqHz: Double? = null,
        includeRotVec: Boolean = true,
        includeBaro: Boolean = true,
        includeGyro: Boolean = true
    ): PhoneCarriageMode {
        val dtMs = 20L
        var lastStepEmitMs = startMs - 1000L
        val stepIntervalMs = stepFreqHz?.let { (1000.0 / it).toLong().coerceAtLeast(100L) }
        var t = startMs
        while (t <= startMs + durationMs) {
            val sec = (t - startMs) / 1000.0
            val phase = 2.0 * PI * oscFreqHz * sec
            if (includeRotVec) {
                val pitch = basePitchDeg + pitchAmpDeg * sin(phase)
                classifier.ingestRotationVector(quaternionFromEulerXDeg(pitch), t)
            }
            if (includeGyro) {
                val yawRate = yawAmpRadPerSec * sin(phase)
                val pitchRate = if (includeRotVec) {
                    2.0 * PI * oscFreqHz * Math.toRadians(pitchAmpDeg) * cos(phase)
                } else {
                    0.0
                }
                classifier.ingestGyro(yawRate, hypot(pitchRate, yawRate), t)
            }

            if (t % 200L == 0L && includeBaro) {
                // Barometric pocket pumping oscillates on 1-Hz cadence when baroAmpM > 0
                val baroAlt = 300.0 + baroAmpM * sin(PI * (t / 1000.0))
                classifier.ingestBarometerAltitude(baroAlt, t)
            }
            if (t % 1000L == 0L) {
                classifier.ingestGnssSpeed(speedMps, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                if (wheelSpeedMps != null) {
                    classifier.ingestWheelSpeed(wheelSpeedMps, t)
                }
                classifier.classify(t)
            }
            if (stepIntervalMs != null && t - lastStepEmitMs >= stepIntervalMs) {
                classifier.ingestStepEvent(t)
                lastStepEmitMs = t
            }
            t += dtMs
        }
        return classifier.classify(startMs + durationMs)
    }

    @Test
    fun testInitialState_startsUnknownAndMapsAllCodesCleanly() {
        val classifier = PhoneCarriageClassifier()
        assertEquals(PhoneCarriageMode.UNKNOWN, classifier.currentMode)
        assertEquals(PhoneCarriageMode.UNKNOWN, PhoneCarriageMode.fromCode(-1))
        assertEquals(PhoneCarriageMode.UNKNOWN, PhoneCarriageMode.fromCode(999))
        assertEquals(PhoneCarriageMode.UNKNOWN, PhoneCarriageMode.fromCode(null))
        for ((expectedIdx, mode) in PhoneCarriageMode.entries.withIndex()) {
            assertEquals(mode, PhoneCarriageMode.fromCode(mode.code))
            assertTrue(expectedIdx >= 0)
        }
    }

    @Test
    fun testAllCyclingAndRunningModes_classifiedAccurately() {
        // 1. Bike Handlebar
        PhoneCarriageClassifier().also { c ->
            val mode = feedWindow50Hz(
                c, 0L, 4_000L, basePitchDeg = 5.0, pitchAmpDeg = 1.0, oscFreqHz = 1.0,
                yawAmpRadPerSec = 0.03, baroAmpM = 0.04, speedMps = 7.5, wheelSpeedMps = 7.5
            )
            assertEquals(PhoneCarriageMode.BIKE_HANDLEBAR, mode)
        }

        // 2. Bike Jersey Back Pocket
        PhoneCarriageClassifier().also { c ->
            val mode = feedWindow50Hz(
                c, 0L, 4_000L, basePitchDeg = 48.0, pitchAmpDeg = 4.5, oscFreqHz = 1.1,
                yawAmpRadPerSec = 0.18, baroAmpM = 0.24, speedMps = 7.5, wheelSpeedMps = 7.5
            )
            assertEquals(PhoneCarriageMode.BIKE_JERSEY_BACK, mode)
        }

        // 3. Bike Front Jeans Pocket
        PhoneCarriageClassifier().also { c ->
            val mode = feedWindow50Hz(
                c, 0L, 4_000L, basePitchDeg = 60.0, pitchAmpDeg = 20.0, oscFreqHz = 1.35,
                yawAmpRadPerSec = 0.78, baroAmpM = 0.55, speedMps = 7.0, wheelSpeedMps = 7.0
            )
            assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, mode)
        }

        // 4. Run Waist / Hip Belt
        PhoneCarriageClassifier().also { c ->
            val mode = feedWindow50Hz(
                c, 0L, 4_000L, basePitchDeg = 80.0, pitchAmpDeg = 5.0, oscFreqHz = 2.9,
                yawAmpRadPerSec = 0.30, baroAmpM = 0.25, speedMps = 3.2, stepFreqHz = 2.9
            )
            assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, mode)
        }

        // 5. Run Upper Arm / Bicep Strap (pendulum at 0.5 * f_step = 1.45 Hz)
        PhoneCarriageClassifier().also { c ->
            val mode = feedWindow50Hz(
                c, 0L, 4_500L, basePitchDeg = 65.0, pitchAmpDeg = 24.0, oscFreqHz = 1.45,
                yawAmpRadPerSec = 0.38, baroAmpM = 0.20, speedMps = 3.2, stepFreqHz = 2.9
            )
            assertEquals(PhoneCarriageMode.RUN_BICEP_ARM, mode)
        }

        // 6. Run Handheld (large wrist yaw + glance baseline shift + chassis pressure)
        PhoneCarriageClassifier().also { c ->
            feedWindow50Hz(
                c, 0L, 3_000L, basePitchDeg = 70.0, pitchAmpDeg = 22.0, oscFreqHz = 1.45,
                yawAmpRadPerSec = 0.85, baroAmpM = 0.45, speedMps = 3.1, stepFreqHz = 2.9
            )
            // Brief flat glance hold at 25 deg for 1 s to trigger glance detection
            for (t in 3_020L..4_200L step 20L) {
                c.ingestRotationVector(quaternionFromEulerXDeg(20.0), t)
                c.ingestGyro(0.75, 0.75, t)
                c.ingestStepEvent(t)
            }
            val mode = c.classify(4_200L)
            assertTrue("Expected glance event detected during handheld transition", c.isGlanceActive(4_200L))
            assertEquals(PhoneCarriageMode.RUN_HANDHELD, mode)
        }
    }

    @Test
    fun testZumBaeckerBakeryTimeline_hysteresisAndResetClean() {
        val classifier = PhoneCarriageClassifier(
            windowMs = 5_000L,
            mountHysteresisMs = 4_000L,
            dismountHysteresisMs = 2_000L
        )
        classifier.setSportContext(SportContextHint.CYCLING)

        // Phase 1: Riding with phone in front jeans pocket (t = 0..8s)
        val ridingMode = feedWindow50Hz(
            classifier, 0L, 8_000L, basePitchDeg = 60.0, pitchAmpDeg = 20.0, oscFreqHz = 1.35,
            yawAmpRadPerSec = 0.78, baroAmpM = 0.55, speedMps = 6.8, wheelSpeedMps = 6.8
        )
        assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, ridingMode)

        // Phase 2: Brief 1.0s smooth glide / coasting must NOT prematurely flip out of BIKE_FRONT_POCKET (hysteresis)
        val afterBriefBump = feedWindow50Hz(
            classifier, 8_020L, 1_000L, basePitchDeg = 5.0, pitchAmpDeg = 0.5, oscFreqHz = 1.0,
            yawAmpRadPerSec = 0.02, baroAmpM = 0.02, speedMps = 6.5, wheelSpeedMps = 6.5
        )
        assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, afterBriefBump)

        // Phase 3: Dismount and walk into bakery (t = 12s..19s, wheel gone, v = 1.2 m/s, walking step 1.7 Hz)
        val walkingInMode = feedWindow50Hz(
            classifier, 12_000L, 7_000L, basePitchDeg = 65.0, pitchAmpDeg = 8.0, oscFreqHz = 1.7,
            yawAmpRadPerSec = 0.25, baroAmpM = 0.20, speedMps = 1.2, wheelSpeedMps = null, stepFreqHz = 1.7
        )
        assertEquals(PhoneCarriageMode.WALKING_TRANSITION, walkingInMode)

        // Phase 4: Standing still at bakery counter (t = 22s..30s, v = 0.0)
        val stationaryMode = feedWindow50Hz(
            classifier, 22_000L, 8_000L, basePitchDeg = 70.0, pitchAmpDeg = 0.2, oscFreqHz = 0.2,
            yawAmpRadPerSec = 0.01, baroAmpM = 0.02, speedMps = 0.0
        )
        assertEquals(PhoneCarriageMode.STATIONARY, stationaryMode)

        // Phase 5: Walk back out to bike (t = 33s..40s)
        val walkingOutMode = feedWindow50Hz(
            classifier, 33_000L, 7_000L, basePitchDeg = 65.0, pitchAmpDeg = 8.0, oscFreqHz = 1.7,
            yawAmpRadPerSec = 0.25, baroAmpM = 0.20, speedMps = 1.3, stepFreqHz = 1.7
        )
        assertEquals(PhoneCarriageMode.WALKING_TRANSITION, walkingOutMode)

        // Phase 6: Ride home in front pocket (t = 44s..52s)
        val rideHomeMode = feedWindow50Hz(
            classifier, 44_000L, 8_000L, basePitchDeg = 60.0, pitchAmpDeg = 20.0, oscFreqHz = 1.35,
            yawAmpRadPerSec = 0.78, baroAmpM = 0.55, speedMps = 6.9, wheelSpeedMps = 6.9
        )
        assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, rideHomeMode)

        classifier.reset()
        assertEquals(PhoneCarriageMode.UNKNOWN, classifier.currentMode)
        assertFalse(classifier.isGlanceActive(52_000L))
    }

    @Test
    fun testGracefulDegradation_missingStepRotVecOrBarometer() {
        // Without step detector or barometer (denied ACTIVITY_RECOGNITION & barometer-free emulator):
        PhoneCarriageClassifier().also { c ->
            val pocketNoStepNoBaro = feedWindow50Hz(
                c, 0L, 4_500L, basePitchDeg = 60.0, pitchAmpDeg = 20.0, oscFreqHz = 1.35,
                yawAmpRadPerSec = 0.78, baroAmpM = 0.0, speedMps = 6.5, wheelSpeedMps = 6.5,
                stepFreqHz = null, includeBaro = false
            )
            assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, pocketNoStepNoBaro)
        }

        // Without step detector, walking dismount still classifies deterministically from speed + IMU:
        PhoneCarriageClassifier().also { c ->
            val walkNoStep = feedWindow50Hz(
                c, 0L, 5_000L, basePitchDeg = 65.0, pitchAmpDeg = 7.0, oscFreqHz = 1.65,
                yawAmpRadPerSec = 0.25, baroAmpM = 0.20, speedMps = 1.25, wheelSpeedMps = null,
                stepFreqHz = null
            )
            assertEquals(PhoneCarriageMode.WALKING_TRANSITION, walkNoStep)
        }

        // Without rotation vector, front pocket still separates from handlebar via yaw + baro:
        PhoneCarriageClassifier().also { c ->
            val noRotVecHandlebar = feedWindow50Hz(
                c, 0L, 4_500L, basePitchDeg = 0.0, pitchAmpDeg = 0.0, oscFreqHz = 1.0,
                yawAmpRadPerSec = 0.02, baroAmpM = 0.04, speedMps = 7.5, wheelSpeedMps = 7.5,
                includeRotVec = false
            )
            assertEquals(PhoneCarriageMode.BIKE_HANDLEBAR, noRotVecHandlebar)
        }
        PhoneCarriageClassifier().also { c ->
            val noRotVecPocket = feedWindow50Hz(
                c, 0L, 4_500L, basePitchDeg = 0.0, pitchAmpDeg = 0.0, oscFreqHz = 1.3,
                yawAmpRadPerSec = 0.75, baroAmpM = 0.55, speedMps = 7.5, wheelSpeedMps = 7.5,
                includeRotVec = false
            )
            assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, noRotVecPocket)
        }

        // Tilted aero stem mount still classifies as rigid BIKE_HANDLEBAR:
        PhoneCarriageClassifier().also { c ->
            for (t in 0L..4_000L step 20L) {
                c.ingestRotationVector(quaternionFromTiltAndRollDeg(32.0 + 0.4 * sin(t * 0.01), 1.0), t)
                c.ingestGyro(0.02, 0.02, t)
                if (t % 200L == 0L) c.ingestBarometerAltitude(200.0 + 0.03 * sin(t * 0.003), t)
                if (t % 1000L == 0L) {
                    c.ingestGnssSpeed(8.0, 45.0, 3.0, t)
                    c.ingestWheelSpeed(8.0, t)
                }
            }
            assertEquals(PhoneCarriageMode.BIKE_HANDLEBAR, c.classify(4_000L))
        }
    }

    @Test
    fun testStepDetectorLessPocketAndHandheldWalkingDismount_singleLimbPendulumNotFrontPocket() {
        // Without TYPE_STEP_DETECTOR (API 29+ ACTIVITY_RECOGNITION denied), pocket walking with
        // single-leg pendulum at 0.85 Hz (< 1.1 Hz) and swingSdDeg >= 12.0 at v = 1.4 and 2.3 m/s
        // under CYCLING context must classify as WALKING_TRANSITION rather than BIKE_FRONT_POCKET.
        for (walkSpeedMps in listOf(1.2, 2.3)) {
            val classifier = PhoneCarriageClassifier(
                windowMs = 5_000L,
                mountHysteresisMs = 4_000L,
                dismountHysteresisMs = 2_000L
            )
            classifier.setSportContext(SportContextHint.CYCLING)
            val rideMode = feedWindow50Hz(
                classifier, 0L, 5_000L, basePitchDeg = 60.0, pitchAmpDeg = 20.0, oscFreqHz = 1.35,
                yawAmpRadPerSec = 0.78, baroAmpM = 0.55, speedMps = 7.0, wheelSpeedMps = 7.0,
                stepFreqHz = null
            )
            assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, rideMode)

            val dismountMode = feedWindow50Hz(
                classifier, 6_000L, 6_000L, basePitchDeg = 68.0, pitchAmpDeg = 22.0, oscFreqHz = 0.85,
                yawAmpRadPerSec = 0.72, baroAmpM = 0.45, speedMps = walkSpeedMps, wheelSpeedMps = null,
                stepFreqHz = null
            )
            assertEquals(
                "Step-detector-less single-leg/arm pendulum walk ($walkSpeedMps m/s, 0.85 Hz, high swingSdDeg) must classify as WALKING_TRANSITION",
                PhoneCarriageMode.WALKING_TRANSITION,
                dismountMode
            )
        }
    }

    @Test
    fun testGnssBearingGapAndInvalidFix_resetsStaleEstimatedYawRate() {
        val classifier = PhoneCarriageClassifier()

        // 1. Establish a sharp turning yaw rate (~1.57 rad/s) across two valid consecutive 1-s fixes
        classifier.ingestGnssSpeed(speedMps = 6.0, bearingDeg = 0.0, accuracyMeters = 4.0, timestampMs = 1_000L)
        classifier.ingestGnssSpeed(speedMps = 6.0, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = 2_000L)
        assertTrue(
            "Consecutive 1-s 90-deg turn must estimate non-zero GNSS yaw rate",
            kotlin.math.abs(classifier.currentEstimatedGnssYawRateRadPerSecForTest()) > 1.0
        )

        // 2. After a > 3_000 ms bearing gap (e.g. 4.5 s outage/gap), stale turn rate MUST reset to 0.0
        classifier.ingestGnssSpeed(speedMps = 6.0, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = 6_500L)
        assertEquals(
            "Expired > 3 s GNSS bearing gap must reset estimatedGnssYawRateRadPerSec to 0.0",
            0.0,
            classifier.currentEstimatedGnssYawRateRadPerSecForTest(),
            1e-9
        )

        // 3. Repeat sharp turn, then verify degraded accuracy (> 25 m) and slow speed (< 1.2 m/s) also reset it
        classifier.ingestGnssSpeed(speedMps = 6.0, bearingDeg = 180.0, accuracyMeters = 4.0, timestampMs = 7_500L)
        assertTrue(kotlin.math.abs(classifier.currentEstimatedGnssYawRateRadPerSecForTest()) > 1.0)
        classifier.ingestGnssSpeed(speedMps = 6.0, bearingDeg = 180.0, accuracyMeters = 40.0, timestampMs = 8_500L)
        assertEquals(0.0, classifier.currentEstimatedGnssYawRateRadPerSecForTest(), 1e-9)

        classifier.ingestGnssSpeed(speedMps = 6.0, bearingDeg = 0.0, accuracyMeters = 4.0, timestampMs = 9_500L)
        classifier.ingestGnssSpeed(speedMps = 6.0, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = 10_500L)
        assertTrue(kotlin.math.abs(classifier.currentEstimatedGnssYawRateRadPerSecForTest()) > 1.0)
        classifier.ingestGnssSpeed(speedMps = 1.0, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = 11_500L)
        assertEquals(0.0, classifier.currentEstimatedGnssYawRateRadPerSecForTest(), 1e-9)
    }

    // REQ-FIL-034.1 / TST-FIL-034.1: Indoor GNSS outage, stagnant cached OEM fixes & low-speed quiet IMU transition to STATIONARY
    @Test
    fun testIndoorGnssOutageAndStagnantCachedFixes_transitionToStationaryInsteadOfRunWaistHipFreeze_tstFil034_1() {
        // 1. Bakery walk-in (1.44 m/s) -> 120 s indoor GNSS outage with quiet IMU and zero steps
        val outageClassifier = PhoneCarriageClassifier(
            windowMs = 6_000L,
            mountHysteresisMs = 4_000L,
            dismountHysteresisMs = 2_000L
        )
        feedWindow50Hz(
            outageClassifier, 0L, 4_000L, basePitchDeg = 75.0, pitchAmpDeg = 6.0, oscFreqHz = 1.7,
            yawAmpRadPerSec = 0.22, baroAmpM = 0.18, speedMps = 1.44, stepFreqHz = 1.7
        )
        // Last indoor fix at t=4s (1.44 m/s), then zero GNSS callbacks & zero steps for 120 s with quiet IMU
        for (t in 4_020L..124_000L step 20L) {
            outageClassifier.ingestRotationVector(quaternionFromEulerXDeg(72.0 + 0.3 * sin(t * 0.002)), t)
            outageClassifier.ingestGyro(0.02, 0.02, t)
            if (t % 1000L == 0L) {
                val mode = outageClassifier.classify(t)
                if (t >= 12_000L) {
                    assertEquals(
                        "Indoor GNSS outage with quiet IMU must stay STATIONARY at t=${t / 1000L}s (never RUN_WAIST_HIP freeze)",
                        PhoneCarriageMode.STATIONARY,
                        mode
                    )
                }
            }
        }
        assertEquals(PhoneCarriageMode.STATIONARY, outageClassifier.currentMode)

        // 2. Stagnant cached OEM indoor fixes (optimistic acc=5 m, fake cached speed=2.0 m/s, < 2 m spread over >= 4 s) + quiet IMU
        val stagnantClassifier = PhoneCarriageClassifier()
        feedWindow50Hz(
            stagnantClassifier, 0L, 4_000L, basePitchDeg = 75.0, pitchAmpDeg = 6.0, oscFreqHz = 1.7,
            yawAmpRadPerSec = 0.22, baroAmpM = 0.18, speedMps = 1.4, stepFreqHz = 1.7
        )
        for (t in 4_020L..14_000L step 20L) {
            stagnantClassifier.ingestRotationVector(quaternionFromEulerXDeg(70.0 + 0.2 * sin(t * 0.001)), t)
            stagnantClassifier.ingestGyro(0.01, 0.01, t)
            if (t % 1000L == 0L) {
                stagnantClassifier.ingestGnssSpeed(
                    speedMps = 2.0,
                    bearingDeg = 90.0,
                    accuracyMeters = 5.0,
                    timestampMs = t,
                    latitude = 48.6567,
                    longitude = 9.0545
                )
                stagnantClassifier.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.STATIONARY, stagnantClassifier.currentMode)

        // 3. Pure IMU-only unit check with zero prior speed/steps must stay UNKNOWN (neutral 1.0 s yaw window invariant)
        val imuOnlyClassifier = PhoneCarriageClassifier()
        for (t in 0L..5_000L step 20L) {
            imuOnlyClassifier.ingestRotationVector(quaternionFromEulerXDeg(10.0), t)
            imuOnlyClassifier.ingestGyro(0.01, 0.01, t)
            if (t % 1000L == 0L) {
                assertEquals(PhoneCarriageMode.UNKNOWN, imuOnlyClassifier.classify(t))
            }
        }
    }

    // REQ-FIL-034.2 / TST-FIL-034.2: Cyclic thigh flexion (0.8-1.8 Hz +-25 deg) yields 0 false glances and BIKE_FRONT_POCKET while gentle wrist glances still fire
    @Test
    fun testCyclicFrontPocketPedaling_zeroFalseGlancesAndClassifiesBikeFrontPocket_tstFil034_2() {
        for (freqHz in listOf(0.85, 1.2, 1.5, 1.75)) {
            val classifier = PhoneCarriageClassifier()
            classifier.setSportContext(SportContextHint.UNKNOWN)
            classifier.setStepDetectorRegistered(true)
            var falseGlances = 0
            for (t in 0L..8_000L step 20L) {
                val sec = t / 1000.0
                val phase = 2.0 * PI * freqHz * sec
                val speed = 2.5 + (5.4 - 2.5) * (sec / 8.0)
                val pitch = 60.0 + 25.0 * sin(phase)
                classifier.ingestRotationVector(quaternionFromEulerXDeg(pitch), t)
                if (classifier.isGlanceActive(t)) falseGlances++
                val yaw = 0.72 * sin(phase)
                classifier.ingestGyro(yaw, kotlin.math.abs(yaw), t)
                // Smooth 1-1.75 Hz thigh motion without 2.4-3.6 Hz running footstrike impacts
                classifier.ingestAccelerometer(0.4 * sin(phase), -0.3 * cos(phase), 9.81 + 0.5 * sin(phase), t)
                if (t % 200L == 0L) {
                    classifier.ingestBarometerAltitude(438.0 + 0.50 * sin(PI * sec), t)
                }
                if (t % 1000L == 0L) {
                    classifier.ingestGnssSpeed(speed, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                    classifier.classify(t)
                }
            }
            assertEquals("Cyclic ${freqHz} Hz +-25 deg thigh flexion must trigger 0 false glances", 0, falseGlances)
            assertEquals(
                "Front-pocket acceleration 2.5->5.4 m/s at ${freqHz} Hz must classify BIKE_FRONT_POCKET (not RUN_HANDHELD)",
                PhoneCarriageMode.BIKE_FRONT_POCKET,
                classifier.currentMode
            )
        }

        // Gentle wrist glance (70 deg -> 35 deg sustained hold) must still trigger isGlanceActive
        val gentleGlanceClassifier = PhoneCarriageClassifier()
        for (t in 0L..4_200L step 20L) {
            val sec = t / 1000.0
            val pitch = if (t >= 3_000L) 35.0 else 70.0 + 18.0 * sin(2.0 * PI * 1.45 * sec)
            gentleGlanceClassifier.ingestRotationVector(quaternionFromEulerXDeg(pitch), t)
        }
        assertTrue(
            "Genuine gentle 70->35 deg wrist glance hold must trigger isGlanceActive",
            gentleGlanceClassifier.isGlanceActive(4_200L)
        )
    }

    // REQ-FIL-034.4 / TST-FIL-034.4: Cross-device & cross-athlete portability (permission-denied baro-free runner, 5.6 m/s interval runner, 2.0 m/s uphill MTB)
    @Test
    fun testCrossDeviceAndAthletePortability_deniedPermissionBaroFreeFastRunnerAndUphillMtb_tstFil034_4() {
        // 1. Permission-denied (stepDetectorRegistered=false), barometer-free runner at 3.2 m/s with 2.8 Hz accel footstrikes
        val deniedPermRunner = PhoneCarriageClassifier()
        deniedPermRunner.setSportContext(SportContextHint.UNKNOWN)
        deniedPermRunner.setStepDetectorRegistered(false)
        for (t in 0L..5_500L step 20L) {
            val sec = t / 1000.0
            val stepPhase = 2.0 * PI * 2.8 * sec
            val armPhase = 2.0 * PI * 1.4 * sec
            deniedPermRunner.ingestRotationVector(quaternionFromEulerXDeg(78.0 + 5.0 * sin(stepPhase)), t)
            deniedPermRunner.ingestGyro(0.26 * sin(armPhase), 0.26, t)
            // Signed 3-axis accel with strong 2.8 Hz running impact (> 1.2 m/s^2 RMS)
            deniedPermRunner.ingestAccelerometer(-0.8 * sin(stepPhase), 0.5 * cos(stepPhase), 9.81 + 4.2 * sin(stepPhase), t)
            if (t % 1000L == 0L) {
                deniedPermRunner.ingestGnssSpeed(3.2, bearingDeg = 45.0, accuracyMeters = 4.0, timestampMs = t)
                deniedPermRunner.classify(t)
            }
        }
        assertTrue(
            "Barometer-free permission-denied runner must classify RUN_* (was ${deniedPermRunner.currentMode})",
            deniedPermRunner.currentMode.isRunningMode()
        )

        // 2. Fast interval runner at 5.6 m/s (3:00 min/km) with 3.0 Hz footstrikes (both with & without step detector)
        for (withStepDetector in listOf(true, false)) {
            val fastRunner = PhoneCarriageClassifier()
            fastRunner.setSportContext(SportContextHint.UNKNOWN)
            fastRunner.setStepDetectorRegistered(withStepDetector)
            var lastStepMs = -1000L
            for (t in 0L..5_500L step 20L) {
                val sec = t / 1000.0
                val stepPhase = 2.0 * PI * 3.0 * sec
                val armPhase = 2.0 * PI * 1.5 * sec
                fastRunner.ingestRotationVector(quaternionFromEulerXDeg(68.0 + 20.0 * sin(armPhase)), t)
                fastRunner.ingestGyro(0.35 * sin(armPhase), 0.35, t)
                fastRunner.ingestAccelerometer(0.5 * sin(stepPhase), -0.6 * cos(stepPhase), 9.81 + 4.8 * sin(stepPhase), t)
                if (withStepDetector && t - lastStepMs >= 333L) {
                    fastRunner.ingestStepEvent(t)
                    lastStepMs = t
                }
                if (t % 1000L == 0L) {
                    fastRunner.ingestGnssSpeed(5.6, bearingDeg = 90.0, accuracyMeters = 3.0, timestampMs = t)
                    fastRunner.classify(t)
                }
            }
            assertTrue(
                "Fast 5.6 m/s interval runner (withStepDetector=$withStepDetector) must classify RUN_* (was ${fastRunner.currentMode})",
                fastRunner.currentMode.isRunningMode()
            )
        }

        // 3. Steep uphill MTB climber at 2.0 m/s, 60 RPM (1.0 Hz) smooth pedaling + low-energy 3.0 Hz harmonic (< 1.2 m/s^2 RMS)
        val uphillMtb = PhoneCarriageClassifier()
        uphillMtb.setSportContext(SportContextHint.UNKNOWN)
        uphillMtb.setStepDetectorRegistered(false) // Even without step detector, accel confirms zero footstrikes!
        for (t in 0L..6_000L step 20L) {
            val sec = t / 1000.0
            val pedalPhase = 2.0 * PI * 1.0 * sec
            uphillMtb.ingestRotationVector(quaternionFromEulerXDeg(60.0 + 18.0 * sin(pedalPhase)), t)
            uphillMtb.ingestGyro(0.65 * sin(pedalPhase), 0.65, t)
            // Low-energy 3.0 Hz harmonic (0.5 m/s^2 -> RMS ~0.35 < 1.2 m/s^2) must NOT spoof running footstrikes
            uphillMtb.ingestAccelerometer(
                0.3 * sin(pedalPhase),
                -0.2 * cos(pedalPhase),
                9.81 + 0.6 * sin(pedalPhase) + 0.5 * sin(3.0 * pedalPhase),
                t
            )
            if (t % 200L == 0L) {
                uphillMtb.ingestBarometerAltitude(800.0 + 0.45 * sin(PI * sec), t)
            }
            if (t % 1000L == 0L) {
                uphillMtb.ingestGnssSpeed(2.0, bearingDeg = 180.0, accuracyMeters = 5.0, timestampMs = t)
                uphillMtb.classify(t)
            }
        }
        assertTrue(
            "Steep uphill 2.0 m/s 60 RPM MTB climber must classify BIKE_* and never RUN_* (was ${uphillMtb.currentMode})",
            uphillMtb.currentMode.isCyclingMode()
        )
    }

    // REQ-FIL-035.1 / TST-FIL-035.1: Sport = RUN cycling guardrail, stale BIKE_* non-sticky eviction & triathlon/brick override
    @Test
    fun testRunningSportContextGuardrail_masksCyclingEvictsStaleBikeAndAllowsBrickOverride_tstFil035_1() {
        // 1. Sport = RUN with cycling-like front-pocket IMU, wheelSpeed <= 0.5 and speed < 5.5 -> 0% BIKE_*
        val runner = PhoneCarriageClassifier()
        runner.setSportContext(SportContextHint.RUNNING)
        runner.setStepDetectorRegistered(true) // zero steps reported
        for (t in 0L..8_000L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 1.25 * sec
            runner.ingestRotationVector(quaternionFromEulerXDeg(58.0 + 28.0 * sin(phase)), t)
            runner.ingestGyro(0.75 * sin(phase), 0.75, t)
            if (t % 200L == 0L) {
                runner.ingestBarometerAltitude(400.0 + 0.55 * sin(PI * sec), t)
            }
            if (t % 1000L == 0L) {
                if (t >= 4_000L) runner.ingestWheelSpeed(0.15, t) // stationary/noise wheel speed <= 0.2 -> uses GNSS speed
                runner.ingestGnssSpeed(3.2, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                val mode = runner.classify(t)
                assertFalse(
                    "Cycling mode must be masked during Sport=RUN without wheel>0.5 or speed>=5.5 at t=$t (was $mode)",
                    mode.isCyclingMode()
                )
            }
        }
        assertTrue(
            "Running workout with cycling-like IMU must settle in RUN_* (was ${runner.currentMode})",
            runner.currentMode.isRunningMode()
        )
        // Also verify wheelSpeed = 0.4 m/s (<= 0.5) never emits any BIKE_* mode
        runner.ingestWheelSpeed(0.4, 9_000L)
        runner.ingestGnssSpeed(3.2, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = 9_000L)
        assertFalse("wheelSpeed=0.4 <= 0.5 must still mask BIKE_*", runner.classify(9_000L).isCyclingMode())

        // 2. Zero-IMU fallback under Sport = RUN must emit RUN_WAIST_HIP (never BIKE_HANDLEBAR)
        val zeroImuRunner = PhoneCarriageClassifier()
        zeroImuRunner.setSportContext(SportContextHint.RUNNING)
        for (sec in 0L..5L) {
            zeroImuRunner.ingestGnssSpeed(2.8, bearingDeg = 45.0, accuracyMeters = 4.0, timestampMs = sec * 1000L)
            zeroImuRunner.classify(sec * 1000L)
        }
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, zeroImuRunner.currentMode)

        // 3. Stale committed BIKE_FRONT_POCKET must be non-sticky when Sport = RUN activates without cycling evidence
        val switched = PhoneCarriageClassifier()
        switched.setSportContext(SportContextHint.CYCLING)
        switched.setStepDetectorRegistered(true)
        feedWindow50Hz(
            classifier = switched,
            startMs = 0L,
            durationMs = 5_000L,
            basePitchDeg = 55.0,
            pitchAmpDeg = 28.0,
            oscFreqHz = 1.3,
            yawAmpRadPerSec = 0.75,
            baroAmpM = 0.50,
            speedMps = 7.0,
            wheelSpeedMps = 7.0
        )
        assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, switched.currentMode)
        switched.setSportContext(SportContextHint.RUNNING)
        for (t in 5_020L..16_000L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 1.3 * sec
            switched.ingestRotationVector(quaternionFromEulerXDeg(76.0 + 16.0 * sin(phase)), t)
            switched.ingestGyro(0.45 * sin(phase), 0.45, t)
            if (t % 200L == 0L) {
                switched.ingestBarometerAltitude(400.0 + 0.25 * sin(PI * sec), t)
            }
            if (t % 1000L == 0L) {
                switched.ingestGnssSpeed(2.4, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                switched.classify(t)
            }
        }
        assertEquals(
            "Stale BIKE_FRONT_POCKET must not stay sticky once Sport=RUN activates without wheel/>=5.5 m/s",
            PhoneCarriageMode.RUN_WAIST_HIP,
            switched.currentMode
        )

        // 4. Triathlon/brick override: wheelSpeed > 0.5 OR gnssSpeed >= 5.5 lifts mask and detects BIKE_*
        for (useWheelTrigger in listOf(true, false)) {
            val brick = PhoneCarriageClassifier()
            brick.setSportContext(SportContextHint.RUNNING)
            brick.setStepDetectorRegistered(true)
            for (t in 0L..7_000L step 20L) {
                val sec = t / 1000.0
                val phase = 2.0 * PI * 1.2 * sec
                brick.ingestRotationVector(quaternionFromEulerXDeg(14.0 + 1.0 * sin(phase)), t)
                brick.ingestGyro(0.02, 0.02, t)
                if (t % 200L == 0L) brick.ingestBarometerAltitude(400.0, t)
                if (t % 1000L == 0L) {
                    if (useWheelTrigger) {
                        brick.ingestWheelSpeed(6.0, t)
                        brick.ingestGnssSpeed(5.0, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                    } else {
                        brick.ingestGnssSpeed(6.5, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                    }
                    brick.classify(t)
                }
            }
            assertTrue(
                "Triathlon/brick override (useWheelTrigger=$useWheelTrigger) must lift cycling mask (was ${brick.currentMode})",
                brick.currentMode.isCyclingMode()
            )
        }
    }

    // REQ-FIL-035.2 / TST-FIL-035.2: Easy-pace walking-band bypass, front-hip running belt tiers, obstacle walk & 9-profile separation
    @Test
    fun testFrontHipRunningBeltAndEasyPace_bypassesWalkingBandsPreservesObstacleWalkAndCarrySeparation_tstFil035_2() {
        // 1. Front-hip running belt profiles (mild, lively, bouncy, low-yaw) at easy pace 1.9–2.3 m/s:
        //    both with 2.20 Hz in walkingStepBand and with dropped step detector + impactRms >= 1.8 m/s^2
        data class BeltCase(
            val label: String,
            val pitchAmpDeg: Double,
            val yawAmp: Double,
            val baroAmp: Double,
            val speedMps: Double,
            val stepHz: Double?,
            val impactAmp: Double
        )
        val beltCases = listOf(
            BeltCase("mild_easy_step_band", 15.5, 0.56, 0.25, 1.95, 2.20, 3.2),
            BeltCase("lively_dropped_steps", 20.0, 0.78, 0.30, 2.15, null, 3.4),
            BeltCase("bouncy_belt", 20.5, 0.85, 0.36, 2.30, 2.55, 3.6),
            BeltCase("low_yaw_belt", 16.5, 0.20, 0.22, 1.85, null, 3.0),
            // Permission-denied runner with moderate impact (1.5 m/s^2 RMS) + accel footstrike cadence >= 2.15 Hz
            BeltCase("accel_cadence_moderate_impact", 16.0, 0.50, 0.24, 1.70, null, 2.2)
        )
        for (c in beltCases) {
            val clf = PhoneCarriageClassifier()
            clf.setSportContext(SportContextHint.RUNNING)
            clf.setStepDetectorRegistered(c.stepHz != null)
            val stepIntervalMs = c.stepHz?.let { (1000.0 / it).toLong() } ?: Long.MAX_VALUE
            var lastStepMs = -stepIntervalMs
            for (t in 0L..7_000L step 20L) {
                val sec = t / 1000.0
                val swingPhase = 2.0 * PI * 1.3 * sec
                val strikePhase = 2.0 * PI * (c.stepHz ?: 2.65) * sec
                val q = quaternionFromEulerXDeg(78.0 + c.pitchAmpDeg * sin(swingPhase))
                clf.ingestRotationVector(q, t)
                clf.ingestGyro(c.yawAmp * sin(swingPhase), c.yawAmp, t)
                ingestWorldVerticalAccel(clf, q, 9.81 + c.impactAmp * sin(strikePhase), t)
                if (t % 200L == 0L) {
                    clf.ingestBarometerAltitude(500.0 + c.baroAmp * sin(PI * sec), t)
                }
                if (c.stepHz != null && t - lastStepMs >= stepIntervalMs) {
                    clf.ingestStepEvent(t)
                    lastStepMs = t
                }
                if (t % 1000L == 0L) {
                    clf.ingestGnssSpeed(c.speedMps, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                    clf.classify(t)
                }
            }
            assertEquals(
                "Front-hip running belt case '${c.label}' must classify RUN_WAIST_HIP (was ${clf.currentMode})",
                PhoneCarriageMode.RUN_WAIST_HIP,
                clf.currentMode
            )
        }

        // 2. Slow obstacle climb (< 1.65 m/s, low impact) during Sport = RUN transitions to WALKING_TRANSITION
        val obstacleRun = PhoneCarriageClassifier()
        obstacleRun.setSportContext(SportContextHint.RUNNING)
        obstacleRun.setStepDetectorRegistered(true)
        var lastStepMs = -400L
        for (t in 0L..6_000L step 20L) {
            val sec = t / 1000.0
            val q = quaternionFromEulerXDeg(78.0 + 16.0 * sin(2.0 * PI * 1.3 * sec))
            obstacleRun.ingestRotationVector(q, t)
            obstacleRun.ingestGyro(0.45 * sin(2.0 * PI * 1.3 * sec), 0.45, t)
            ingestWorldVerticalAccel(obstacleRun, q, 9.81 + 3.4 * sin(2.0 * PI * 2.6 * sec), t)
            if (t - lastStepMs >= 385L) { obstacleRun.ingestStepEvent(t); lastStepMs = t }
            if (t % 1000L == 0L) {
                obstacleRun.ingestGnssSpeed(2.2, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                obstacleRun.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, obstacleRun.currentMode)

        // Fallen-tree obstacle stretch: 1.2 m/s, 1.5 Hz steps, low impact (~0.5 m/s^2 RMS) for 6 s -> WALKING_TRANSITION
        for (t in 6_020L..14_000L step 20L) {
            val sec = t / 1000.0
            obstacleRun.ingestRotationVector(quaternionFromEulerXDeg(76.0 + 9.0 * sin(2.0 * PI * 0.85 * sec)), t)
            obstacleRun.ingestGyro(0.20 * sin(2.0 * PI * 0.85 * sec), 0.20, t)
            obstacleRun.ingestAccelerometer(0.2, 0.1, 9.81 + 0.5 * sin(2.0 * PI * 1.5 * sec), t)
            if (t - lastStepMs >= 667L) { obstacleRun.ingestStepEvent(t); lastStepMs = t }
            if (t % 1000L == 0L) {
                obstacleRun.ingestGnssSpeed(1.2, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                obstacleRun.classify(t)
            }
        }
        assertEquals(
            "Genuine slow fallen-tree obstacle stretch must enter WALKING_TRANSITION",
            PhoneCarriageMode.WALKING_TRANSITION,
            obstacleRun.currentMode
        )

        // 3. Low-impact brisk walking at 1.85 m/s (impactRms < 1.2, 0 steps) must NOT be suppressed as running
        val briskWalk = PhoneCarriageClassifier()
        briskWalk.setSportContext(SportContextHint.RUNNING)
        briskWalk.setStepDetectorRegistered(false)
        for (t in 0L..6_000L step 20L) {
            val sec = t / 1000.0
            briskWalk.ingestRotationVector(quaternionFromEulerXDeg(76.0 + 10.0 * sin(2.0 * PI * 0.9 * sec)), t)
            briskWalk.ingestGyro(0.22 * sin(2.0 * PI * 0.9 * sec), 0.22, t)
            briskWalk.ingestAccelerometer(0.1, 0.1, 9.81 + 0.5 * sin(2.0 * PI * 1.8 * sec), t)
            if (t % 1000L == 0L) {
                briskWalk.ingestGnssSpeed(1.85, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                briskWalk.classify(t)
            }
        }
        assertEquals(
            "Low-impact brisk walk (1.85 m/s, impactRms < 1.2) must classify WALKING_TRANSITION",
            PhoneCarriageMode.WALKING_TRANSITION,
            briskWalk.currentMode
        )

        // 4. Handheld without glance (high swing >= 15 deg, high yaw >= 0.55, high baro >= 0.45) still classifies RUN_HANDHELD
        val handheldNoGlance = PhoneCarriageClassifier()
        handheldNoGlance.setSportContext(SportContextHint.RUNNING)
        feedWindow50Hz(
            classifier = handheldNoGlance,
            startMs = 0L,
            durationMs = 5_000L,
            basePitchDeg = 70.0,
            pitchAmpDeg = 26.0,
            oscFreqHz = 1.4,
            yawAmpRadPerSec = 1.05,
            baroAmpM = 0.65,
            speedMps = 3.2,
            stepFreqHz = 2.8
        )
        assertEquals(PhoneCarriageMode.RUN_HANDHELD, handheldNoGlance.currentMode)
    }

    // REQ-FIL-035.3 / TST-FIL-035.3: SCORE_MARGIN=0.85, 4 s RUN->WALK dwell, 6 s intra-run dwell, 0 ms wrist glance & 2 s WALK->RUN / STATIONARY
    @Test
    fun testChatterResistantMarginAndAsymmetricDwell_suppressesTransientDipsWhilePreservingFastGlanceAndWalkToRun_tstFil035_3() {
        val clf = PhoneCarriageClassifier()
        clf.setSportContext(SportContextHint.RUNNING)
        clf.setStepDetectorRegistered(true)

        // 1. Establish steady front-hip belt RUN_WAIST_HIP
        var lastStepMs = -400L
        for (t in 0L..6_000L step 20L) {
            val sec = t / 1000.0
            val q = quaternionFromEulerXDeg(78.0 + 17.0 * sin(2.0 * PI * 1.3 * sec))
            clf.ingestRotationVector(q, t)
            clf.ingestGyro(0.55 * sin(2.0 * PI * 1.3 * sec), 0.55, t)
            ingestWorldVerticalAccel(clf, q, 9.81 + 3.4 * sin(2.0 * PI * 2.6 * sec), t)
            if (t % 200L == 0L) clf.ingestBarometerAltitude(500.0 + 0.24 * sin(PI * sec), t)
            if (t - lastStepMs >= 385L) { clf.ingestStepEvent(t); lastStepMs = t }
            if (t % 1000L == 0L) {
                clf.ingestGnssSpeed(2.3, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                clf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, clf.currentMode)

        // 2. Transient 2.5 s canopy GPS speed dip (1.2 m/s, < 4.0 s RUN->WALK dwell) must produce 0 switches
        var switches = 0
        var prev = clf.currentMode
        for (t in 6_020L..8_500L step 20L) {
            val sec = t / 1000.0
            clf.ingestRotationVector(quaternionFromEulerXDeg(78.0 + 17.0 * sin(2.0 * PI * 1.3 * sec)), t)
            clf.ingestGyro(0.55 * sin(2.0 * PI * 1.3 * sec), 0.55, t)
            clf.ingestAccelerometer(0.2, 0.1, 9.81 + 0.6 * sin(2.0 * PI * 1.5 * sec), t)
            if (t % 200L == 0L) clf.ingestBarometerAltitude(500.0 + 0.24 * sin(PI * sec), t)
            if (t - lastStepMs >= 650L) { clf.ingestStepEvent(t); lastStepMs = t }
            if (t % 500L == 0L) {
                clf.ingestGnssSpeed(1.2, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                val m = clf.classify(t)
                if (m != prev) { switches++; prev = m }
            }
        }
        assertEquals("2.5 s canopy GPS dip must not exit RUN_WAIST_HIP (4.0 s dwell)", 0, switches)
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, clf.currentMode)

        // 3. Transient 4.5 s non-glance bicep-like IMU burst (< 6.0 s intra-run dwell) must produce 0 switches
        for (t in 8_520L..13_000L step 20L) {
            val sec = t / 1000.0
            clf.ingestRotationVector(quaternionFromEulerXDeg(75.0 + 25.0 * sin(2.0 * PI * 1.4 * sec)), t)
            clf.ingestGyro(0.35 * sin(2.0 * PI * 1.4 * sec), 0.35, t)
            clf.ingestAccelerometer(0.4, 0.3, 9.81 + 3.4 * sin(2.0 * PI * 2.8 * sec), t)
            if (t % 200L == 0L) clf.ingestBarometerAltitude(500.0 + 0.18 * sin(PI * sec), t)
            if (t - lastStepMs >= 357L) { clf.ingestStepEvent(t); lastStepMs = t }
            if (t % 500L == 0L) {
                clf.ingestGnssSpeed(2.6, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                val m = clf.classify(t)
                if (m != prev) { switches++; prev = m }
            }
        }
        assertEquals("4.5 s non-glance IMU burst must not chatter out of RUN_WAIST_HIP (6.0 s intra-run dwell)", 0, switches)
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, clf.currentMode)

        // 4. Corroborated phone extraction + glance from RUN_WAIST_HIP switches cleanly in dismountHysteresisMs (2.0 s, Option 4A)
        val glanceClf = PhoneCarriageClassifier()
        glanceClf.setSportContext(SportContextHint.RUNNING)
        glanceClf.setStepDetectorRegistered(true)
        var gStepMs = -400L
        for (t in 0L..6_000L step 20L) {
            val sec = t / 1000.0
            glanceClf.ingestRotationVector(quaternionFromEulerXDeg(76.0 + 16.0 * sin(2.0 * PI * 1.3 * sec)), t)
            glanceClf.ingestGyro(0.50 * sin(2.0 * PI * 1.3 * sec), 0.50, t)
            if (t % 200L == 0L) glanceClf.ingestBarometerAltitude(500.0 + 0.25 * sin(PI * sec), t)
            if (t - gStepMs >= 370L) { glanceClf.ingestStepEvent(t); gStepMs = t }
            if (t % 500L == 0L) {
                glanceClf.ingestGnssSpeed(2.6, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                glanceClf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, glanceClf.currentMode)
        // Pull phone out of front-hip belt (extraction gyro burst >= 5.5 rad/s + 58 deg shift -> 18 deg hold) -> RUN_HANDHELD in 2.0 s
        for (t in 6_020L..9_750L step 20L) {
            val sec = t / 1000.0
            val pitch = if (t < 6_700L) 72.0 + 24.0 * sin(2.0 * PI * 1.4 * sec) else 18.0
            val rawGyro = if (t in 6_600L..7_000L) 6.0 else 1.10
            glanceClf.ingestRotationVector(quaternionFromEulerXDeg(pitch), t)
            glanceClf.ingestGyro(1.10 * sin(2.0 * PI * 1.4 * sec), rawGyro, t)
            if (t % 200L == 0L) glanceClf.ingestBarometerAltitude(500.0 + 0.55 * sin(PI * sec), t)
            if (t - gStepMs >= 370L) { glanceClf.ingestStepEvent(t); gStepMs = t }
            if (t % 250L == 0L) {
                glanceClf.ingestGnssSpeed(2.8, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                glanceClf.classify(t)
            }
        }
        assertEquals(
            "Corroborated extraction glance from RUN_WAIST_HIP must switch to RUN_HANDHELD in dismountHysteresisMs (Option 4A)",
            PhoneCarriageMode.RUN_HANDHELD,
            glanceClf.currentMode
        )

        // 5. Fast asymmetric 2.0 s dismount/resume: WALKING_TRANSITION -> RUN_WAIST_HIP and RUN_WAIST_HIP -> STATIONARY
        val fastResume = PhoneCarriageClassifier()
        fastResume.setSportContext(SportContextHint.RUNNING)
        fastResume.setStepDetectorRegistered(true)
        var stepTs = -700L
        for (t in 0L..5_000L step 20L) {
            val sec = t / 1000.0
            fastResume.ingestRotationVector(quaternionFromEulerXDeg(76.0 + 8.0 * sin(2.0 * PI * 0.85 * sec)), t)
            fastResume.ingestGyro(0.18 * sin(2.0 * PI * 0.85 * sec), 0.18, t)
            if (t - stepTs >= 650L) { fastResume.ingestStepEvent(t); stepTs = t }
            if (t % 500L == 0L) {
                fastResume.ingestGnssSpeed(1.2, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                fastResume.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.WALKING_TRANSITION, fastResume.currentMode)
        // Resume running -> must commit RUN_WAIST_HIP within 2.5 s (dismountHysteresisMs = 2.0 s, NOT 4.0/6.0 s)
        for (t in 5_020L..7_500L step 20L) {
            val sec = t / 1000.0
            fastResume.ingestRotationVector(quaternionFromEulerXDeg(78.0 + 14.0 * sin(2.0 * PI * 1.3 * sec)), t)
            fastResume.ingestGyro(0.42 * sin(2.0 * PI * 1.3 * sec), 0.42, t)
            if (t - stepTs >= 360L) { fastResume.ingestStepEvent(t); stepTs = t }
            if (t % 500L == 0L) {
                fastResume.ingestGnssSpeed(2.8, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                fastResume.classify(t)
            }
        }
        assertEquals(
            "WALKING_TRANSITION -> RUN_WAIST_HIP must remain fast (2.0 s dismountHysteresisMs)",
            PhoneCarriageMode.RUN_WAIST_HIP,
            fastResume.currentMode
        )
        // Stop at traffic light -> RUN_WAIST_HIP -> STATIONARY must remain fast (2.0 s dismountHysteresisMs)
        for (t in 7_520L..12_500L step 20L) {
            fastResume.ingestRotationVector(quaternionFromEulerXDeg(78.0), t)
            fastResume.ingestGyro(0.01, 0.01, t)
            if (t % 500L == 0L) {
                fastResume.ingestGnssSpeed(0.0, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                fastResume.classify(t)
            }
        }
        assertEquals(
            "RUN_WAIST_HIP -> STATIONARY must remain fast (2.0 s dismountHysteresisMs)",
            PhoneCarriageMode.STATIONARY,
            fastResume.currentMode
        )
    }

    // REQ-FIL-039.1 / TST-FIL-039.1: Active-footstrike cycling mask (UNKNOWN/post-crash & >=5.5 m/s GNSS spike) + high-impact step-batching guard
    @Test
    fun testActiveFootstrikeCyclingMaskAndHighImpactBatchingGuard_eliminatesBikeFrontPocketBleed_tstFil039_1() {
        // 1. Sport = UNKNOWN (e.g., post-crash RESUME_SERVICE_RECREATION) with cycling-like front-pocket IMU
        //    AND active 2.75 Hz running footstrikes (both hardware step detector and accel-only) -> 0% BIKE_*
        for (withStepDetector in listOf(true, false)) {
            val clf = PhoneCarriageClassifier()
            clf.setSportContext(SportContextHint.UNKNOWN)
            clf.setStepDetectorRegistered(withStepDetector)
            var lastStepMs = -400L
            for (t in 0L..8_000L step 20L) {
                val sec = t / 1000.0
                val swingPhase = 2.0 * PI * 1.35 * sec
                val strikePhase = 2.0 * PI * 2.75 * sec
                // Cycling-like front-pocket IMU: swingSd ~ 17 deg, yawRms ~ 0.78, baroStepRms ~ 0.46, dom = 1.35 Hz
                clf.ingestRotationVector(quaternionFromEulerXDeg(76.0 + 24.0 * sin(swingPhase)), t)
                clf.ingestGyro(1.10 * sin(swingPhase), 1.10, t)
                clf.ingestAccelerometer(0.5 * sin(strikePhase), -0.4 * cos(strikePhase), 9.81 + 4.0 * sin(strikePhase), t)
                if (t % 200L == 0L) clf.ingestBarometerAltitude(430.0 + 0.36 * sin(PI * sec), t)
                if (withStepDetector && t - lastStepMs >= 364L) {
                    clf.ingestStepEvent(t)
                    lastStepMs = t
                }
                if (t % 1000L == 0L) {
                    clf.ingestGnssSpeed(3.1, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                    val mode = clf.classify(t)
                    assertFalse(
                        "Active running footstrikes (withStepDetector=$withStepDetector) under UNKNOWN sportHint must never emit BIKE_* at t=$t (was $mode)",
                        mode.isCyclingMode()
                    )
                }
            }
            assertTrue(
                "Active running footstrikes under UNKNOWN sportHint must settle in RUN_* (was ${clf.currentMode})",
                clf.currentMode.isRunningMode()
            )
        }

        // 2. Sport = RUN with transient 5.8 m/s (>= 5.5 m/s) GNSS speed spike + active 2.8 Hz footstrikes -> 0% BIKE_*
        val spikeClf = PhoneCarriageClassifier()
        spikeClf.setSportContext(SportContextHint.RUNNING)
        spikeClf.setStepDetectorRegistered(true)
        var spikeStepMs = -400L
        for (t in 0L..9_000L step 20L) {
            val sec = t / 1000.0
            val swingPhase = 2.0 * PI * 1.4 * sec
            val strikePhase = 2.0 * PI * 2.8 * sec
            spikeClf.ingestRotationVector(quaternionFromEulerXDeg(76.0 + 24.0 * sin(swingPhase)), t)
            spikeClf.ingestGyro(1.10 * sin(swingPhase), 1.10, t)
            spikeClf.ingestAccelerometer(0.4 * sin(strikePhase), 0.3 * cos(strikePhase), 9.81 + 4.0 * sin(strikePhase), t)
            if (t % 200L == 0L) spikeClf.ingestBarometerAltitude(430.0 + 0.36 * sin(PI * sec), t)
            if (t - spikeStepMs >= 357L) {
                spikeClf.ingestStepEvent(t)
                spikeStepMs = t
            }
            if (t % 1000L == 0L) {
                val speed = if (t >= 3_000L) 5.8 else 3.2
                spikeClf.ingestGnssSpeed(speed, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                val mode = spikeClf.classify(t)
                assertFalse(
                    "GNSS >= 5.5 m/s spike with active 2.8 Hz footstrikes must never emit BIKE_* at t=$t (was $mode)",
                    mode.isCyclingMode()
                )
            }
        }
        assertTrue(spikeClf.currentMode.isRunningMode())

        // 3. SensorHub step-batching gap (> 2.2 s) under UNKNOWN sportHint with high-impact trail running (impactRms >= 1.8 m/s^2)
        //    must NOT falsely confirm no-footstrikes or flip steady RUN_WAIST_HIP into BIKE_FRONT_POCKET.
        val batchGapClf = PhoneCarriageClassifier()
        batchGapClf.setSportContext(SportContextHint.UNKNOWN)
        batchGapClf.setStepDetectorRegistered(true)
        var gapStepMs = -400L
        for (t in 0L..6_000L step 20L) {
            val sec = t / 1000.0
            val q = quaternionFromEulerXDeg(78.0 + 18.0 * sin(2.0 * PI * 1.35 * sec))
            batchGapClf.ingestRotationVector(q, t)
            batchGapClf.ingestGyro(0.85 * sin(2.0 * PI * 1.35 * sec), 0.85, t)
            ingestWorldVerticalAccel(batchGapClf, q, 9.81 + 4.0 * sin(2.0 * PI * 2.7 * sec), t)
            if (t % 200L == 0L) batchGapClf.ingestBarometerAltitude(430.0 + 0.28 * sin(PI * sec), t)
            if (t - gapStepMs >= 370L) { batchGapClf.ingestStepEvent(t); gapStepMs = t }
            if (t % 1000L == 0L) {
                batchGapClf.ingestGnssSpeed(3.0, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                batchGapClf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, batchGapClf.currentMode)

        // 5 s step-detector batching silence + uneven trail impacts (high RMS >= 2.2 m/s^2, non-periodic chirp)
        for (t in 6_020L..11_000L step 20L) {
            val sec = t / 1000.0
            val q = quaternionFromEulerXDeg(78.0 + 18.0 * sin(2.0 * PI * 1.35 * sec))
            batchGapClf.ingestRotationVector(q, t)
            batchGapClf.ingestGyro(0.85 * sin(2.0 * PI * 1.35 * sec), 0.85, t)
            // Chirped/uneven high-impact trail steps keeping bandpass RMS >= 2.2 m/s^2 while suppressing ACF peak
            val trailAccelZ = 9.81 + 3.8 * sin(2.0 * PI * 2.4 * sec + 2.2 * sin(1.7 * sec)) + 2.4 * cos(2.0 * PI * 3.55 * sec)
            ingestWorldVerticalAccel(batchGapClf, q, trailAccelZ, t)
            if (t % 200L == 0L) batchGapClf.ingestBarometerAltitude(430.0 + 0.28 * sin(PI * sec), t)
            if (t % 1000L == 0L) {
                batchGapClf.ingestGnssSpeed(3.0, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                val mode = batchGapClf.classify(t)
                assertFalse(
                    "High-impact trail step-batching gap must not bleed into BIKE_* at t=$t (was $mode)",
                    mode.isCyclingMode()
                )
            }
        }
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, batchGapClf.currentMode)
    }

    // REQ-FIL-039.2 / TST-FIL-039.2: Viewing-inclination glance guard rejects vertical belt rolls/slips & stow while preserving genuine wrist glances
    @Test
    fun testViewingInclinationGlanceGuard_rejectsVerticalBeltRollsAndPreservesWristGlances_tstFil039_2() {
        // 1. Vertical-plane belt rolls (18 deg AND 35 deg lateral roll at 80 deg base pitch -> recInclination > 60 deg)
        for (rollShiftDeg in listOf(18.0, 35.0)) {
            val beltClf = PhoneCarriageClassifier()
            beltClf.setSportContext(SportContextHint.RUNNING)
            beltClf.setStepDetectorRegistered(true)
            var stepMs = -400L
            var falseGlances = 0
            for (t in 0L..8_000L step 20L) {
                val sec = t / 1000.0
                val roll = if (t >= 4_500L) rollShiftDeg else 0.0
                val pitch = 80.0 + 5.0 * sin(2.0 * PI * 1.35 * sec)
                beltClf.ingestRotationVector(quaternionFromTiltAndRollDeg(pitch, roll), t)
                if (beltClf.isGlanceActive(t)) falseGlances++
                beltClf.ingestGyro(0.75 * sin(2.0 * PI * 1.35 * sec), 0.75, t)
                if (t % 200L == 0L) beltClf.ingestBarometerAltitude(450.0 + 0.30 * sin(PI * sec), t)
                if (t - stepMs >= 370L) { beltClf.ingestStepEvent(t); stepMs = t }
                if (t % 500L == 0L) {
                    beltClf.ingestGnssSpeed(2.8, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                    beltClf.classify(t)
                }
            }
            assertEquals("Vertical-plane ${rollShiftDeg} deg belt roll must trigger 0 false glances", 0, falseGlances)
            assertEquals(
                "Vertical-plane ${rollShiftDeg} deg belt roll must stay RUN_WAIST_HIP",
                PhoneCarriageMode.RUN_WAIST_HIP,
                beltClf.currentMode
            )
        }

        // 2. Hill torso-lean (85 deg -> 68 deg, recInclination = 68 deg > 60 deg) & stow (20 deg -> 75 deg) -> 0 glances
        val hillAndStowClf = PhoneCarriageClassifier()
        var hillStowGlances = 0
        for (t in 0L..6_000L step 20L) {
            val pitch = if (t < 3_500L) 85.0 else 68.0
            hillAndStowClf.ingestRotationVector(quaternionFromEulerXDeg(pitch), t)
            if (hillAndStowClf.isGlanceActive(t)) hillStowGlances++
        }
        assertEquals("Hill torso-lean 85->68 deg (recIncl > 60 deg) must trigger 0 false glances", 0, hillStowGlances)

        val stowClf = PhoneCarriageClassifier()
        var stowGlances = 0
        for (t in 0L..6_000L step 20L) {
            val pitch = if (t < 3_500L) 20.0 else 75.0
            stowClf.ingestRotationVector(quaternionFromEulerXDeg(pitch), t)
            if (stowClf.isGlanceActive(t)) stowGlances++
        }
        assertEquals("Stowing phone 20->75 deg must trigger 0 false glances", 0, stowGlances)

        // 3. Genuine mid-angle wrist glance (55 deg -> 30 deg, recIncl = 30 <= 60, drop = 25 >= 10) from RUN_BICEP_ARM -> fires & switches 0 ms
        val midGlanceClf = PhoneCarriageClassifier()
        midGlanceClf.setSportContext(SportContextHint.RUNNING)
        midGlanceClf.setStepDetectorRegistered(true)
        var midStepMs = -400L
        for (t in 0L..5_500L step 20L) {
            val sec = t / 1000.0
            val halfP = 2.0 * PI * 1.4 * sec
            val fullP = 2.0 * PI * 2.8 * sec
            val isGlancePhase = t >= 4_500L
            val pitch = if (!isGlancePhase) 55.0 + 18.0 * sin(halfP) else 30.0
            val q = quaternionFromEulerXDeg(pitch)
            midGlanceClf.ingestRotationVector(q, t)
            midGlanceClf.ingestGyro(if (!isGlancePhase) 0.38 * sin(halfP) else 0.95 * sin(halfP), if (!isGlancePhase) 2.4 else 0.95, t)
            if (!isGlancePhase) {
                ingestWorldVerticalAccel(midGlanceClf, q, 9.81 + 2.45 * sin(halfP) + 8.0 * sin(fullP), t)
            }
            if (t % 200L == 0L) midGlanceClf.ingestBarometerAltitude(450.0 + 0.16 * sin(PI * sec), t)
            if (t - midStepMs >= 365L) { midGlanceClf.ingestStepEvent(t); midStepMs = t }
            if (t % 500L == 0L) {
                midGlanceClf.ingestGnssSpeed(2.9, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                midGlanceClf.classify(t)
            }
        }
        assertTrue("Genuine 55->30 deg wrist glance must trigger isGlanceActive", midGlanceClf.isGlanceActive(5_500L))
        assertEquals(PhoneCarriageMode.RUN_HANDHELD, midGlanceClf.currentMode)
    }

    // REQ-FIL-039.3 / TST-FIL-039.3: 45-min Salomon front-hip belt replay (>=85% RUN_WAIST_HIP, 0% BIKE_*, low chatter),
    // narrow BICEP vs WAIST corner (steady-state & cold-warmup recovery), 10 s non-glance WAIST->HANDHELD dwell & sustained handheld
    @Test
    fun testSalomonFrontHipBeltReplayNarrowBicepCornerAndTenSecondDwell_achievesHighWaistShare_tstFil039_3() {
        // 1. 45-minute (2,700 s) synthetic Salomon front-hip belt run at 155-170 spm (2.58-2.83 Hz)
        val clf = PhoneCarriageClassifier()
        clf.setSportContext(SportContextHint.RUNNING)
        clf.setStepDetectorRegistered(true)

        var steadyRunSec = 0
        var steadyWaistSec = 0
        var bikeSec = 0
        var transitions = 0
        var prevMode = PhoneCarriageMode.UNKNOWN
        var sawObstacleWalk = false
        var sawGlanceHandheld = false
        var switchesDuring8sBurst = 0
        var switchesDuringNarrowCorner = 0
        var lastStepMs = -400L

        // Helper segments across 2,700 s:
        //   0..299 s:   calm/moderate belt (swingSd ~12 deg, yawRms ~0.55, baro ~0.28)
        //   300..599 s: lively pelvic-yaw belt (swingSd ~16.5 deg, yawRms ~0.78, baro ~0.40) + 18 deg roll at 420 s
        //   600..899 s: bouncy/hill belt (swingSd ~17.0 deg, yawRms ~0.82, baro ~0.55) + 35 deg roll at 720 s
        //   900..1199s: post-crash UNKNOWN sportHint simulation with strong pelvic yaw (swingSd ~15 deg, yawRms ~1.02, baro ~0.52)
        //   1200..1229s: steady-state narrow BICEP vs WAIST corner (swingSd ~16.5 deg, yawRms ~0.55, baro ~0.30, dom = 0.5*step)
        //   1230..1237s: 8 s non-glance extreme handheld-like bounce burst (< 10 s WAIST->HANDHELD dwell -> 0 switches)
        //   1238..1799s: lively front-hip belt with 158-168 spm cadence
        //   1800..1829s: genuine 30 s slow fallen-tree obstacle walk (1.2 m/s, 1.55 Hz, low impact -> WALKING_TRANSITION)
        //   1830..2399s: bouncy front-hip belt back to running
        //   2400..2414s: genuine 15 s wrist-glance screen check (78 -> 20 deg -> immediate 0 ms RUN_HANDHELD)
        //   2415..2699s: front-hip belt finish (recovers back to RUN_WAIST_HIP)
        for (t in 0L..2_700_000L step 20L) {
            val secInt = (t / 1000L).toInt()
            val sec = t / 1000.0
            val inObstacleWalk = secInt in 1800..1829
            val inGlanceWindow = secInt in 2400..2414
            val in8sBurst = secInt in 1230..1237
            val inNarrowCorner = secInt in 1200..1229
            val isSteadyRun = !inObstacleWalk && !inGlanceWindow && secInt >= 5 && secInt !in 2415..2440

            // Simulate post-crash UNKNOWN sportHint from t=900..1199 s (verifying 0% BIKE_* even without hint)
            if (t == 900_000L) clf.setSportContext(SportContextHint.UNKNOWN)
            if (t == 1_200_000L) clf.setSportContext(SportContextHint.RUNNING)

            val stepHz: Double
            val pitchAmpDeg: Double
            val basePitchDeg: Double
            val rollDeg: Double
            val oscHz: Double
            val yawAmp: Double
            val baroAmp: Double
            val impactAmp: Double
            val speedMps: Double

            when {
                inObstacleWalk -> {
                    stepHz = 1.55; basePitchDeg = 76.0; pitchAmpDeg = 8.0; rollDeg = 0.0
                    oscHz = 0.85; yawAmp = 0.22; baroAmp = 0.16; impactAmp = 0.5; speedMps = 1.2
                }
                inGlanceWindow -> {
                    stepHz = 2.70; basePitchDeg = if (t >= 2_401_500L) 20.0 else 78.0
                    pitchAmpDeg = if (t >= 2_401_500L) 1.5 else 24.0; rollDeg = 0.0
                    oscHz = 1.35; yawAmp = 1.15; baroAmp = 0.58; impactAmp = 3.5; speedMps = 2.9
                }
                in8sBurst -> {
                    stepHz = 2.72; basePitchDeg = 74.0; pitchAmpDeg = 27.0; rollDeg = 0.0
                    oscHz = 1.36; yawAmp = 1.15; baroAmp = 0.65; impactAmp = 3.8; speedMps = 3.0
                }
                inNarrowCorner -> {
                    // Narrow Gate 2 corner: swingSd ~ 16.5 deg (amp 23.3), yawRms ~ 0.55 (amp 0.78), baro ~ 0.30 (amp 0.23)
                    stepHz = 2.70; basePitchDeg = 78.0; pitchAmpDeg = 23.3; rollDeg = 0.0
                    oscHz = 1.35; yawAmp = 0.78; baroAmp = 0.23; impactAmp = 3.5; speedMps = 2.9
                }
                secInt in 300..599 -> {
                    stepHz = 2.70; basePitchDeg = 78.0; pitchAmpDeg = 23.3; rollDeg = if (secInt >= 420) 18.0 else 0.0
                    oscHz = 1.35; yawAmp = 1.10; baroAmp = 0.31; impactAmp = 3.6; speedMps = 2.9
                }
                secInt in 600..899 -> {
                    stepHz = 2.65; basePitchDeg = 78.0; pitchAmpDeg = 24.0; rollDeg = if (secInt >= 720) 35.0 else 0.0
                    oscHz = 1.32; yawAmp = 1.16; baroAmp = 0.43; impactAmp = 3.6; speedMps = 2.7
                }
                secInt in 900..1199 -> {
                    stepHz = 2.78; basePitchDeg = 78.0; pitchAmpDeg = 21.2; rollDeg = 10.0
                    oscHz = 1.39; yawAmp = 1.44; baroAmp = 0.41; impactAmp = 3.8; speedMps = 3.1
                }
                else -> {
                    stepHz = 2.68; basePitchDeg = 78.0; pitchAmpDeg = 17.0; rollDeg = 0.0
                    oscHz = 1.34; yawAmp = 0.80; baroAmp = 0.25; impactAmp = 3.4; speedMps = 2.85
                }
            }

            val oscPhase = 2.0 * PI * oscHz * sec
            val strikePhase = 2.0 * PI * stepHz * sec
            val q = quaternionFromTiltAndRollDeg(basePitchDeg + pitchAmpDeg * sin(oscPhase), rollDeg)
            clf.ingestRotationVector(q, t)
            val yawRate = yawAmp * sin(oscPhase)
            val rawGyro = if (inGlanceWindow && t in 2_401_300L..2_402_000L) 6.0 else kotlin.math.abs(yawRate)
            clf.ingestGyro(yawRate, rawGyro, t)
            val worldZTotal = if (inGlanceWindow) {
                9.81 + 4.2 * sin(oscPhase) + impactAmp * sin(strikePhase)
            } else {
                9.81 + impactAmp * sin(strikePhase)
            }
            ingestWorldVerticalAccel(clf, q, worldZTotal, t)
            if (t % 200L == 0L) {
                clf.ingestBarometerAltitude(450.0 + baroAmp * sin(PI * sec), t)
            }
            val stepIntervalMs = (1000.0 / stepHz).toLong()
            if (t - lastStepMs >= stepIntervalMs) {
                clf.ingestStepEvent(t)
                lastStepMs = t
            }
            if (t % 1000L == 0L) {
                clf.ingestGnssSpeed(speedMps, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                val mode = clf.classify(t)
                if (mode != prevMode && prevMode != PhoneCarriageMode.UNKNOWN) {
                    transitions++
                    if (in8sBurst) switchesDuring8sBurst++
                    if (inNarrowCorner) switchesDuringNarrowCorner++
                }
                prevMode = mode
                if (mode.isCyclingMode()) bikeSec++
                if (inObstacleWalk && mode == PhoneCarriageMode.WALKING_TRANSITION) sawObstacleWalk = true
                if (inGlanceWindow && mode == PhoneCarriageMode.RUN_HANDHELD) sawGlanceHandheld = true
                if (isSteadyRun) {
                    steadyRunSec++
                    if (mode == PhoneCarriageMode.RUN_WAIST_HIP) steadyWaistSec++
                }
            }
        }

        val waistRatio = steadyWaistSec.toDouble() / steadyRunSec.toDouble()
        assertEquals("BIKE_* must record 0 s (0%) throughout the 45-min run", 0, bikeSec)
        assertTrue(
            "Steady front-hip belt running must classify >= 85% as RUN_WAIST_HIP (got ${"%.1f".format(waistRatio * 100)}% = $steadyWaistSec/$steadyRunSec s)",
            waistRatio >= 0.85
        )
        assertTrue(
            "45-min front-hip belt run must have drastically reduced transitions << 111 (got $transitions)",
            transitions <= 10
        )
        assertEquals("Steady-state narrow BICEP vs WAIST corner must produce 0 switches (SCORE_MARGIN=0.85)", 0, switchesDuringNarrowCorner)
        assertEquals("8 s non-glance bounce burst must produce 0 switches (10 s WAIST->HANDHELD dwell)", 0, switchesDuring8sBurst)
        assertTrue("Genuine slow obstacle walk must enter WALKING_TRANSITION", sawObstacleWalk)
        assertTrue("Genuine wrist glance must enter RUN_HANDHELD", sawGlanceHandheld)

        // 2. Cold-warmup starting directly inside the narrow BICEP vs WAIST corner recovers cleanly to RUN_WAIST_HIP
        val warmupCornerClf = PhoneCarriageClassifier()
        warmupCornerClf.setSportContext(SportContextHint.RUNNING)
        warmupCornerClf.setStepDetectorRegistered(true)
        var wStepMs = -400L
        for (t in 0L..16_000L step 20L) {
            val sec = t / 1000.0
            val oscPhase = 2.0 * PI * 1.35 * sec
            val strikePhase = 2.0 * PI * 2.70 * sec
            // First 4 s inside narrow corner (swingSd ~16.5, yawRms ~0.55, baro ~0.30), then typical lively belt (yawRms ~0.78, baro ~0.42)
            val yawAmp = if (t < 4_000L) 0.78 else 1.10
            val baroAmp = if (t < 4_000L) 0.23 else 0.33
            val q = quaternionFromEulerXDeg(78.0 + 23.3 * sin(oscPhase))
            warmupCornerClf.ingestRotationVector(q, t)
            warmupCornerClf.ingestGyro(yawAmp * sin(oscPhase), yawAmp, t)
            ingestWorldVerticalAccel(warmupCornerClf, q, 9.81 + 3.5 * sin(strikePhase), t)
            if (t % 200L == 0L) warmupCornerClf.ingestBarometerAltitude(450.0 + baroAmp * sin(PI * sec), t)
            if (t - wStepMs >= 370L) { warmupCornerClf.ingestStepEvent(t); wStepMs = t }
            if (t % 1000L == 0L) {
                warmupCornerClf.ingestGnssSpeed(2.9, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                warmupCornerClf.classify(t)
            }
        }
        assertEquals(
            "Cold-warmup inside narrow BICEP vs WAIST corner must recover cleanly to RUN_WAIST_HIP",
            PhoneCarriageMode.RUN_WAIST_HIP,
            warmupCornerClf.currentMode
        )

        // 3. Sustained 12 s non-glance handheld transition (> 10 s dwell) DOES commit RUN_HANDHELD
        val sustainedHandClf = PhoneCarriageClassifier()
        sustainedHandClf.setSportContext(SportContextHint.RUNNING)
        sustainedHandClf.setStepDetectorRegistered(true)
        var sStepMs = -400L
        for (t in 0L..5_000L step 20L) {
            val sec = t / 1000.0
            sustainedHandClf.ingestRotationVector(quaternionFromEulerXDeg(78.0 + 16.0 * sin(2.0 * PI * 1.35 * sec)), t)
            sustainedHandClf.ingestGyro(0.75 * sin(2.0 * PI * 1.35 * sec), 0.75, t)
            if (t % 200L == 0L) sustainedHandClf.ingestBarometerAltitude(450.0 + 0.25 * sin(PI * sec), t)
            if (t - sStepMs >= 370L) { sustainedHandClf.ingestStepEvent(t); sStepMs = t }
            if (t % 1000L == 0L) {
                sustainedHandClf.ingestGnssSpeed(2.9, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                sustainedHandClf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, sustainedHandClf.currentMode)
        for (t in 5_020L..21_000L step 20L) {
            val sec = t / 1000.0
            sustainedHandClf.ingestRotationVector(quaternionFromEulerXDeg(70.0 + 27.0 * sin(2.0 * PI * 1.4 * sec)), t)
            sustainedHandClf.ingestGyro(1.15 * sin(2.0 * PI * 1.4 * sec), 1.15, t)
            if (t % 200L == 0L) sustainedHandClf.ingestBarometerAltitude(450.0 + 0.65 * sin(PI * sec), t)
            if (t - sStepMs >= 360L) { sustainedHandClf.ingestStepEvent(t); sStepMs = t }
            if (t % 1000L == 0L) {
                sustainedHandClf.ingestGnssSpeed(3.1, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                sustainedHandClf.classify(t)
            }
        }
        assertEquals(
            "Sustained > 10 s non-glance handheld running must transition RUN_WAIST_HIP -> RUN_HANDHELD",
            PhoneCarriageMode.RUN_HANDHELD,
            sustainedHandClf.currentMode
        )
    }

    // REQ-FIL-042.3 / TST-FIL-042.3: Out-of-order lagged classify() / GNSS timestamps must never seed
    // candidateSinceMs in the past relative to lastEventTimestampMs or bypass dismountHysteresisMs (2.0 s).
    @Test
    fun testOutOfOrderLaggedClassifyAndGnss_preservesFullDismountDwellWithoutBypass_TST_FIL_042_3() {
        val clf = PhoneCarriageClassifier()
        clf.setSportContext(SportContextHint.CYCLING)

        // 1. Establish steady BIKE_FRONT_POCKET over t = 0..5_000 ms (no steps, 6.0 m/s, 1.35 Hz thigh swing)
        for (t in 0L..5_000L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 1.35 * sec
            clf.ingestRotationVector(quaternionFromEulerXDeg(60.0 + 20.0 * sin(phase)), t)
            clf.ingestGyro(0.75 * sin(phase), 0.75, t)
            if (t % 200L == 0L) clf.ingestBarometerAltitude(430.0 + 0.55 * sin(phase), t)
            if (t % 1000L == 0L) {
                clf.ingestGnssSpeed(6.0, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                clf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, clf.currentMode)

        // 2. Feed walking-speed cue at t = 5_400 ms, then invoke classify() with a -2,182 ms lagged timestamp (3_218 ms)
        //    followed 450 ms later by IMU classify(5_850 ms). Without the monotonic guard, 5_850 - 3_218 = 2_632 >= 2_000 ms
        //    would immediately bypass dismountHysteresisMs!
        clf.ingestGnssSpeed(1.2, bearingDeg = 90.0, accuracyMeters = 5.0, timestampMs = 5_400L)
        for (stepT in listOf(5_050L, 5_600L, 6_150L)) {
            if (stepT <= 5_400L) clf.ingestStepEvent(stepT)
        }
        assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, clf.classify(5_400L - 2_182L))

        // Out-of-order older GNSS fix (3_218 ms) must not overwrite newer 5_400 ms GNSS speed
        clf.ingestGnssSpeed(0.0, bearingDeg = 0.0, accuracyMeters = 5.0, timestampMs = 3_218L)

        // Advance only 450 ms (to 5_850 ms) and 1_400 ms (to 6_800 ms) — BOTH < 2_000 ms dwell -> MUST stay BIKE_FRONT_POCKET
        for (t in 5_420L..6_800L step 20L) {
            val sec = t / 1000.0
            clf.ingestRotationVector(quaternionFromEulerXDeg(72.0 + 8.0 * sin(2.0 * PI * 0.9 * sec)), t)
            clf.ingestGyro(0.22 * sin(2.0 * PI * 0.9 * sec), 0.22, t)
            if (t % 550L == 0L) clf.ingestStepEvent(t)
            if (t == 5_850L || t == 6_800L) {
                assertEquals(
                    "Full 2.0 s dismount dwell must hold at t=$t despite earlier -2.18 s lagged classify()",
                    PhoneCarriageMode.BIKE_FRONT_POCKET,
                    clf.classify(t)
                )
            }
        }

        // Advance past full 2.0 s dwell (to 7_600 ms = +2.2 s from 5_400 ms) -> now commits WALKING_TRANSITION cleanly
        for (t in 6_820L..7_600L step 20L) {
            val sec = t / 1000.0
            clf.ingestRotationVector(quaternionFromEulerXDeg(72.0 + 8.0 * sin(2.0 * PI * 0.9 * sec)), t)
            clf.ingestGyro(0.22 * sin(2.0 * PI * 0.9 * sec), 0.22, t)
            if (t % 550L == 0L) clf.ingestStepEvent(t)
        }
        assertEquals(
            "Genuine sustained >= 2.0 s walking dismount must commit WALKING_TRANSITION",
            PhoneCarriageMode.WALKING_TRANSITION,
            clf.classify(7_600L)
        )
    }

    // REQ-FIL-043.1, REQ-FIL-043.2 / TST-FIL-043.1: Bank-stop departure continuous non-stationary dwell,
    // <= 1.0 s fast exit across shifting subclasses (WALK -> BIKE_JERSEY -> BIKE_FRONT_POCKET), post-exit
    // candidate sync, and brief fidget reset on return to STATIONARY.
    @Test
    fun testBankStopDeparture_continuousNonStationaryDwellAndFastExitWithinOneSecond_TST_FIL_043_1() {
        val clf = PhoneCarriageClassifier()
        clf.setSportContext(SportContextHint.CYCLING)
        val baseLat = 48.7800
        val baseLon = 9.1800
        val degLatPerMeter = 1.0 / 111_195.0

        // 1. Establish steady STATIONARY at Bank stop (t = 0..6_000 ms)
        for (t in 0L..6_000L step 20L) {
            clf.ingestRotationVector(quaternionFromEulerXDeg(80.0), t)
            clf.ingestGyro(0.01, 0.02, t)
            if (t % 1_000L == 0L) {
                clf.ingestGnssSpeed(0.0, bearingDeg = 90.0, accuracyMeters = 16.0, timestampMs = t, latitude = baseLat, longitude = baseLon)
                clf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.STATIONARY, clf.currentMode)

        // 2. Accelerate out of stop mirroring 2026-11-21_081228 rows 404..409:
        //    t=6..7s: pushing off (1.6 m/s -> WALKING_TRANSITION)
        //    t=7..8s: accelerating (2.42 m/s, acc=15.8 m -> BIKE_JERSEY_BACK)
        //    t=8..9s: crossing 3.2 m/s (3.88 m/s, acc=13.7 m -> BIKE_FRONT_POCKET)
        //    t=9..11s: 4.60 -> 5.50 -> 6.10 m/s (acc=12.2 m, > 38 m displacement)
        val gnssProfile = mapOf(
            7_000L to Triple(1.60, 15.8, 3.0),
            8_000L to Triple(2.42, 15.8, 8.0),
            9_000L to Triple(3.88, 13.7, 15.0),
            10_000L to Triple(4.60, 12.2, 24.0),
            11_000L to Triple(5.50, 12.2, 34.0),
            12_000L to Triple(6.10, 12.2, 42.0)
        )
        var firstExitedAtMs: Long? = null
        var stationaryAbove5MpsSeconds = 0
        for (t in 6_020L..12_000L step 20L) {
            val sec = t / 1000.0
            when {
                t <= 7_000L -> {
                    // Pushing off: slow walking pendulum
                    val phase = 2.0 * PI * 0.9 * sec
                    clf.ingestRotationVector(quaternionFromEulerXDeg(74.0 + 8.0 * sin(phase)), t)
                    clf.ingestGyro(0.25 * sin(phase), 0.25, t)
                }
                t <= 8_000L -> {
                    // Jersey back moderate torso tilt
                    val phase = 2.0 * PI * 1.1 * sec
                    clf.ingestRotationVector(quaternionFromEulerXDeg(50.0 + 5.0 * sin(phase)), t)
                    clf.ingestGyro(0.28 * sin(phase), 0.28, t)
                }
                else -> {
                    // Front pocket thigh pedaling 1.3 Hz
                    val phase = 2.0 * PI * 1.3 * sec
                    clf.ingestRotationVector(quaternionFromEulerXDeg(60.0 + 20.0 * sin(phase)), t)
                    clf.ingestGyro(0.75 * sin(phase), 0.75, t)
                }
            }
            val fix = gnssProfile[t]
            if (fix != null) {
                val (speed, acc, distM) = fix
                clf.ingestGnssSpeed(
                    speedMps = speed,
                    bearingDeg = 0.0,
                    accuracyMeters = acc,
                    timestampMs = t,
                    latitude = baseLat + distM * degLatPerMeter,
                    longitude = baseLon
                )
                val mode = clf.classify(t)
                if (firstExitedAtMs == null && mode != PhoneCarriageMode.STATIONARY) {
                    firstExitedAtMs = t
                }
                if (speed > 5.0 && mode == PhoneCarriageMode.STATIONARY) {
                    stationaryAbove5MpsSeconds++
                }
            }
        }
        assertTrue(
            "Must exit STATIONARY within <= 1 s of crossing 3.2 m/s (at 9_000 ms), got exit at $firstExitedAtMs",
            firstExitedAtMs != null && firstExitedAtMs <= 10_000L
        )
        assertEquals("0 seconds above 5.0 m/s may remain STATIONARY", 0, stationaryAbove5MpsSeconds)
        assertTrue("Final committed mode must be active cycling, got ${clf.currentMode}", clf.currentMode.isCyclingMode())

        // 3. Verify post-exit state sync: immediate 1.0 s non-matching candidate after STATIONARY exit
        //    must NOT inherit old nonStationarySinceMs and bypass 2.0 s dismountHysteresisMs
        val syncClf = PhoneCarriageClassifier()
        syncClf.setSportContext(SportContextHint.CYCLING)
        for (t in 0L..5_000L step 20L) {
            syncClf.ingestRotationVector(quaternionFromEulerXDeg(80.0), t)
            syncClf.ingestGyro(0.01, 0.02, t)
            if (t % 1_000L == 0L) {
                syncClf.ingestGnssSpeed(0.0, bearingDeg = 0.0, accuracyMeters = 8.0, timestampMs = t, latitude = baseLat, longitude = baseLon)
                syncClf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.STATIONARY, syncClf.currentMode)
        // Cold launch straight to >= 3.2 m/s with subclass flip (t=6s JERSEY -> t=7s FRONT_POCKET):
        // 0 ms dwell at t=6_000 stays STATIONARY; 1_000 ms dwell at t=7_000 exits despite subclass flip!
        for (t in 5_020L..7_000L step 20L) {
            val sec = t / 1000.0
            if (t <= 6_000L) {
                syncClf.ingestRotationVector(quaternionFromEulerXDeg(50.0 + 5.0 * sin(2.0 * PI * 1.1 * sec)), t)
                syncClf.ingestGyro(0.28 * sin(2.0 * PI * 1.1 * sec), 0.28, t)
            } else {
                syncClf.ingestRotationVector(quaternionFromEulerXDeg(60.0 + 20.0 * sin(2.0 * PI * 1.35 * sec)), t)
                syncClf.ingestGyro(0.75 * sin(2.0 * PI * 1.35 * sec), 0.75, t)
            }
            if (t == 6_000L) {
                syncClf.ingestGnssSpeed(3.88, bearingDeg = 0.0, accuracyMeters = 10.0, timestampMs = t, latitude = baseLat + 12.0 * degLatPerMeter, longitude = baseLon)
                assertEquals("Single-sample launch must hold 1.0 s fast-exit dwell", PhoneCarriageMode.STATIONARY, syncClf.classify(t))
            } else if (t == 7_000L) {
                syncClf.ingestGnssSpeed(5.50, bearingDeg = 0.0, accuracyMeters = 10.0, timestampMs = t, latitude = baseLat + 20.0 * degLatPerMeter, longitude = baseLon)
                assertTrue("Continuous 1.0 s fast exit across subclass flip must commit cycling", syncClf.classify(t).isCyclingMode())
            }
        }
        val exitedMode = syncClf.currentMode
        // Feed 1.0 s of walking cues (< 2.0 s dismountHysteresisMs) immediately post-exit -> must stay in exitedMode
        for (t in 7_020L..8_000L step 20L) {
            val sec = t / 1000.0
            syncClf.ingestRotationVector(quaternionFromEulerXDeg(74.0 + 8.0 * sin(2.0 * PI * 0.9 * sec)), t)
            syncClf.ingestGyro(0.25 * sin(2.0 * PI * 0.9 * sec), 0.25, t)
            if (t % 550L == 0L) syncClf.ingestStepEvent(t)
        }
        syncClf.ingestGnssSpeed(1.2, bearingDeg = 0.0, accuracyMeters = 6.0, timestampMs = 8_000L)
        assertEquals(
            "Post-exit candidateMode/candidateSinceMs sync must preserve full 2.0 s dismount dwell",
            exitedMode,
            syncClf.classify(8_000L)
        )

        // 4. Brief 1 s standstill fidget returning to STATIONARY clears nonStationarySinceMs (no accumulation)
        val fidgetClf = PhoneCarriageClassifier()
        for (t in 0L..5_000L step 20L) {
            fidgetClf.ingestRotationVector(quaternionFromEulerXDeg(80.0), t)
            fidgetClf.ingestGyro(0.01, 0.02, t)
            if (t % 1_000L == 0L) {
                fidgetClf.ingestGnssSpeed(0.0, accuracyMeters = 8.0, timestampMs = t)
                fidgetClf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.STATIONARY, fidgetClf.currentMode)
        // Fidget #1 (1.0 s at 1.2 m/s) -> still STATIONARY
        for (t in 5_020L..6_000L step 20L) {
            fidgetClf.ingestRotationVector(quaternionFromEulerXDeg(74.0 + 8.0 * sin(2.0 * PI * 0.9 * t / 1000.0)), t)
            fidgetClf.ingestGyro(0.25, 0.25, t)
        }
        fidgetClf.ingestGnssSpeed(1.2, accuracyMeters = 8.0, timestampMs = 6_000L)
        assertEquals(PhoneCarriageMode.STATIONARY, fidgetClf.classify(6_000L))
        // Return to STATIONARY at t = 7_000 ms -> clears nonStationarySinceMs
        for (t in 6_020L..7_000L step 20L) {
            fidgetClf.ingestRotationVector(quaternionFromEulerXDeg(80.0), t)
            fidgetClf.ingestGyro(0.01, 0.02, t)
        }
        fidgetClf.ingestGnssSpeed(0.0, accuracyMeters = 8.0, timestampMs = 7_000L)
        assertEquals(PhoneCarriageMode.STATIONARY, fidgetClf.classify(7_000L))
        // Fidget #2 (1.0 s at 1.2 m/s at t = 8_000 ms) -> must still stay STATIONARY (timer was cleared!)
        for (t in 7_020L..8_000L step 20L) {
            fidgetClf.ingestRotationVector(quaternionFromEulerXDeg(74.0 + 8.0 * sin(2.0 * PI * 0.9 * t / 1000.0)), t)
            fidgetClf.ingestGyro(0.25, 0.25, t)
        }
        fidgetClf.ingestGnssSpeed(1.2, accuracyMeters = 8.0, timestampMs = 8_000L)
        assertEquals(
            "Returning to STATIONARY must clear nonStationarySinceMs so disjoint 1 s fidgets never accumulate",
            PhoneCarriageMode.STATIONARY,
            fidgetClf.classify(8_000L)
        )
    }

    // REQ-FIL-043.1, REQ-FIL-043.2 / TST-FIL-043.2: Cross-device portability — barometer-free/wheel-free/
    // permission-denied cycling & running (incl. omitted null accuracy & empty positionSamples), wheel-active
    // launch, rigid handlebar empty/stale vs >= 10 m fresh displacement, and slow-walk continuous 2.0 s exit.
    @Test
    fun testCrossDeviceStationaryFastExit_baroFreeWheelFreeWheelActiveAndRigidHandlebar_TST_FIL_043_2() {
        val baseLat = 48.7800
        val baseLon = 9.1800
        val degLatPerMeter = 1.0 / 111_195.0

        // (a1) Barometer-free, wheel-free, stepDetectorRegistered=false cycling with omitted accuracyMeters=null & empty positionSamples
        val bikeClf = PhoneCarriageClassifier()
        bikeClf.setSportContext(SportContextHint.CYCLING)
        bikeClf.setStepDetectorRegistered(false)
        for (t in 0L..4_000L step 20L) {
            bikeClf.ingestRotationVector(quaternionFromEulerXDeg(80.0), t)
            bikeClf.ingestGyro(0.01, 0.02, t)
            if (t % 1_000L == 0L) {
                bikeClf.ingestGnssSpeed(0.0, accuracyMeters = null, timestampMs = t)
                bikeClf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.STATIONARY, bikeClf.currentMode)
        for (t in 4_020L..6_000L step 20L) {
            val phase = 2.0 * PI * 1.35 * (t / 1000.0)
            bikeClf.ingestRotationVector(quaternionFromEulerXDeg(60.0 + 20.0 * sin(phase)), t)
            bikeClf.ingestGyro(0.75 * sin(phase), 0.75, t)
            if (t == 5_000L || t == 6_000L) {
                bikeClf.ingestGnssSpeed(4.2, bearingDeg = 90.0, accuracyMeters = null, timestampMs = t)
                bikeClf.classify(t)
            }
        }
        assertTrue(
            "Baro-free/wheel-free cycling with omitted null accuracy & empty positionSamples must fast-exit <= 1 s",
            bikeClf.currentMode.isCyclingMode()
        )

        // (a2) Barometer-free, wheel-free, permission-denied running acceleration >= 3.2 m/s
        val runClf = PhoneCarriageClassifier()
        runClf.setSportContext(SportContextHint.RUNNING)
        runClf.setStepDetectorRegistered(false)
        for (t in 0L..4_000L step 20L) {
            runClf.ingestRotationVector(quaternionFromEulerXDeg(80.0), t)
            runClf.ingestGyro(0.01, 0.02, t)
            if (t % 1_000L == 0L) {
                runClf.ingestGnssSpeed(0.0, accuracyMeters = 8.0, timestampMs = t)
                runClf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.STATIONARY, runClf.currentMode)
        for (t in 4_020L..6_000L step 20L) {
            val sec = t / 1000.0
            val osc = 2.0 * PI * 1.4 * sec
            val strike = 2.0 * PI * 2.8 * sec
            runClf.ingestRotationVector(quaternionFromEulerXDeg(76.0 + 18.0 * sin(osc)), t)
            runClf.ingestGyro(0.85 * sin(osc), 0.85, t)
            runClf.ingestAccelerometer(0.4 * sin(strike), 0.3 * cos(strike), 9.81 + 3.6 * sin(strike), t)
            if (t == 5_000L || t == 6_000L) {
                runClf.ingestGnssSpeed(3.5, bearingDeg = 90.0, accuracyMeters = 8.0, timestampMs = t)
                runClf.classify(t)
            }
        }
        assertTrue(
            "Baro-free/wheel-free/permission-denied running >= 3.2 m/s must fast-exit <= 1 s",
            runClf.currentMode.isRunningMode()
        )

        // (b) wheelActiveMoving cycling launch exits <= 1 s even with quiet handlebar IMU & coarse GNSS
        val wheelClf = PhoneCarriageClassifier()
        wheelClf.setSportContext(SportContextHint.CYCLING)
        for (t in 0L..4_000L step 20L) {
            wheelClf.ingestRotationVector(quaternionFromEulerXDeg(20.0), t)
            wheelClf.ingestGyro(0.01, 0.02, t)
            if (t % 1_000L == 0L) {
                wheelClf.ingestWheelSpeed(0.0, t)
                wheelClf.ingestGnssSpeed(0.0, accuracyMeters = 45.0, timestampMs = t)
                wheelClf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.STATIONARY, wheelClf.currentMode)
        for (t in 4_020L..6_000L step 20L) {
            wheelClf.ingestRotationVector(quaternionFromEulerXDeg(20.0), t)
            wheelClf.ingestGyro(0.01, 0.02, t)
            if (t == 5_000L || t == 6_000L) {
                wheelClf.ingestWheelSpeed(4.5, t)
                wheelClf.classify(t)
            }
        }
        assertEquals(
            "wheelActiveMoving launch must exit STATIONARY within <= 1 s into BIKE_HANDLEBAR",
            PhoneCarriageMode.BIKE_HANDLEBAR,
            wheelClf.currentMode
        )

        // (c1) Rigid handlebar (quietImu=true, no wheel/baro): empty positionSamples blocks 1.0 s fast exit
        val emptyPosBarClf = PhoneCarriageClassifier()
        emptyPosBarClf.setSportContext(SportContextHint.CYCLING)
        for (t in 0L..4_000L step 20L) {
            emptyPosBarClf.ingestRotationVector(quaternionFromEulerXDeg(20.0), t)
            emptyPosBarClf.ingestGyro(0.01, 0.02, t)
            if (t % 1_000L == 0L) {
                emptyPosBarClf.ingestGnssSpeed(0.0, accuracyMeters = 6.0, timestampMs = t)
                emptyPosBarClf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.STATIONARY, emptyPosBarClf.currentMode)
        for (t in 4_020L..6_000L step 20L) {
            emptyPosBarClf.ingestRotationVector(quaternionFromEulerXDeg(20.0), t)
            emptyPosBarClf.ingestGyro(0.01, 0.02, t)
            if (t == 5_000L || t == 6_000L) {
                emptyPosBarClf.ingestGnssSpeed(5.0, bearingDeg = 0.0, accuracyMeters = 6.0, timestampMs = t)
                emptyPosBarClf.classify(t)
            }
        }
        assertEquals(
            "Quiet-IMU rigid handlebar with empty positionSamples must NOT fast-exit at 1.0 s",
            PhoneCarriageMode.STATIONARY,
            emptyPosBarClf.currentMode
        )

        // (c2) Rigid handlebar (quietImu=true, no wheel/baro): fresh >= 10 m trusted displacement DOES fast-exit <= 1.0 s
        val dispBarClf = PhoneCarriageClassifier()
        dispBarClf.setSportContext(SportContextHint.CYCLING)
        for (t in 0L..4_000L step 20L) {
            dispBarClf.ingestRotationVector(quaternionFromEulerXDeg(20.0), t)
            dispBarClf.ingestGyro(0.01, 0.02, t)
            if (t % 1_000L == 0L) {
                dispBarClf.ingestGnssSpeed(0.0, accuracyMeters = 6.0, timestampMs = t, latitude = baseLat, longitude = baseLon)
                dispBarClf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.STATIONARY, dispBarClf.currentMode)
        for (t in 4_020L..6_000L step 20L) {
            dispBarClf.ingestRotationVector(quaternionFromEulerXDeg(20.0), t)
            dispBarClf.ingestGyro(0.01, 0.02, t)
            if (t == 5_000L) {
                dispBarClf.ingestGnssSpeed(4.5, bearingDeg = 0.0, accuracyMeters = 6.0, timestampMs = t, latitude = baseLat + 6.0 * degLatPerMeter, longitude = baseLon)
                assertEquals(PhoneCarriageMode.STATIONARY, dispBarClf.classify(t))
            } else if (t == 6_000L) {
                dispBarClf.ingestGnssSpeed(5.0, bearingDeg = 0.0, accuracyMeters = 6.0, timestampMs = t, latitude = baseLat + 14.0 * degLatPerMeter, longitude = baseLon)
                assertEquals(
                    "Rigid handlebar with fresh >= 10 m trusted displacement must fast-exit <= 1.0 s",
                    PhoneCarriageMode.BIKE_HANDLEBAR,
                    dispBarClf.classify(t)
                )
            }
        }

        // (d) Slow non-stationary walk (1.2 m/s -> 2.6 m/s < 3.2 m/s) shifting subclasses exits at 2.0 s (not 1.0 s, not reset!)
        val walkClf = PhoneCarriageClassifier()
        walkClf.setSportContext(SportContextHint.CYCLING)
        for (t in 0L..4_000L step 20L) {
            walkClf.ingestRotationVector(quaternionFromEulerXDeg(80.0), t)
            walkClf.ingestGyro(0.01, 0.02, t)
            if (t % 1_000L == 0L) {
                walkClf.ingestGnssSpeed(0.0, accuracyMeters = 6.0, timestampMs = t)
                walkClf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.STATIONARY, walkClf.currentMode)
        for (t in 4_020L..7_000L step 20L) {
            val sec = t / 1000.0
            if (t <= 6_000L) {
                walkClf.ingestRotationVector(quaternionFromEulerXDeg(74.0 + 8.0 * sin(2.0 * PI * 0.9 * sec)), t)
                walkClf.ingestGyro(0.25 * sin(2.0 * PI * 0.9 * sec), 0.25, t)
            } else {
                walkClf.ingestRotationVector(quaternionFromEulerXDeg(50.0 + 5.0 * sin(2.0 * PI * 1.1 * sec)), t)
                walkClf.ingestGyro(0.28 * sin(2.0 * PI * 1.1 * sec), 0.28, t)
            }
            if (t == 5_000L) {
                walkClf.ingestGnssSpeed(1.2, accuracyMeters = 6.0, timestampMs = t)
                assertEquals(PhoneCarriageMode.STATIONARY, walkClf.classify(t))
            } else if (t == 6_000L) {
                walkClf.ingestGnssSpeed(1.3, accuracyMeters = 6.0, timestampMs = t)
                assertEquals("Sub-3.2 m/s walk must still hold 2.0 s dwell at +1.0 s", PhoneCarriageMode.STATIONARY, walkClf.classify(t))
            } else if (t == 7_000L) {
                walkClf.ingestGnssSpeed(2.6, accuracyMeters = 6.0, timestampMs = t)
                assertTrue(
                    "Continuous 2.0 s dwell across shifting sub-3.2 m/s subclasses must exit STATIONARY at +2.0 s",
                    walkClf.classify(t) != PhoneCarriageMode.STATIONARY
                )
            }
        }
    }

    // REQ-FIL-043.1, REQ-FIL-043.3, REQ-FIL-042.3 / TST-FIL-043.3: Indoor coarse (> 20 m) & invalid
    // (NaN, Infinity, 0.0, < 0.0) GNSS spikes never poison isPositionStagnant or exit STATIONARY,
    // stagnant optimistic-accuracy spikes stay STATIONARY, UNKNOWN dropout gap resets nonStationarySinceMs,
    // and lagged timestamps & reset() preserve monotonic hygiene.
    @Test
    fun testStationaryIndoorMultipathSpikeAndLaggedTimestamp_preservesStationaryImmunity_TST_FIL_043_3() {
        val baseLat = 48.7800
        val baseLon = 9.1800
        val degLatPerMeter = 1.0 / 111_195.0

        // 1. Coarse (> 20 m) & invalid (NaN, +Inf, 0.0, -1.0) accuracy spikes with +50 m jumps must NOT
        //    poison positionSamples / isPositionStagnant or trigger false exit from STATIONARY
        val untrustedAccuracies = listOf(25.0, 45.0, Double.NaN, Double.POSITIVE_INFINITY, 0.0, -1.0)
        for (badAcc in untrustedAccuracies) {
            val clf = PhoneCarriageClassifier()
            clf.setSportContext(SportContextHint.CYCLING)
            for (t in 0L..5_000L step 20L) {
                clf.ingestRotationVector(quaternionFromEulerXDeg(80.0), t)
                clf.ingestGyro(0.01, 0.02, t)
                if (t % 1_000L == 0L) {
                    clf.ingestGnssSpeed(0.0, accuracyMeters = 8.0, timestampMs = t, latitude = baseLat, longitude = baseLon)
                    clf.classify(t)
                }
            }
            assertEquals("Baseline must be STATIONARY for acc=$badAcc", PhoneCarriageMode.STATIONARY, clf.currentMode)

            // Inject 2.0 s multipath spike (6.5 m/s + 50 m coordinate jump) with untrusted accuracy
            for (t in 5_020L..7_000L step 20L) {
                clf.ingestRotationVector(quaternionFromEulerXDeg(80.0), t)
                clf.ingestGyro(0.01, 0.02, t)
                if (t == 6_000L || t == 7_000L) {
                    clf.ingestGnssSpeed(
                        speedMps = 6.5,
                        bearingDeg = 0.0,
                        accuracyMeters = badAcc,
                        timestampMs = t,
                        latitude = baseLat + 50.0 * degLatPerMeter,
                        longitude = baseLon
                    )
                    assertEquals(
                        "Untrusted accuracy=$badAcc multipath spike must stay STATIONARY at t=$t",
                        PhoneCarriageMode.STATIONARY,
                        clf.classify(t)
                    )
                }
            }

            // Follow with optimistic-accuracy stagnant coordinate (same baseLat/baseLon) at 6.0 m/s for 2 s:
            // if the +50 m jump had poisoned positionSamples, isPositionStagnant() would return false and break STATIONARY!
            for (t in 7_020L..9_000L step 20L) {
                clf.ingestRotationVector(quaternionFromEulerXDeg(80.0), t)
                clf.ingestGyro(0.01, 0.02, t)
                if (t == 8_000L || t == 9_000L) {
                    clf.ingestGnssSpeed(
                        speedMps = 6.0,
                        bearingDeg = 0.0,
                        accuracyMeters = 5.0,
                        timestampMs = t,
                        latitude = baseLat,
                        longitude = baseLon
                    )
                    assertEquals(
                        "Untrusted acc=$badAcc jump must NOT poison isPositionStagnant at t=$t",
                        PhoneCarriageMode.STATIONARY,
                        clf.classify(t)
                    )
                }
            }
        }

        // 2. UNKNOWN dropout gap clears nonStationarySinceMs so later motion starts a fresh 1.0 s dwell
        val gapClf = PhoneCarriageClassifier()
        gapClf.setSportContext(SportContextHint.CYCLING)
        for (t in 0L..4_000L step 20L) {
            gapClf.ingestRotationVector(quaternionFromEulerXDeg(80.0), t)
            gapClf.ingestGyro(0.01, 0.02, t)
            if (t % 1_000L == 0L) {
                gapClf.ingestGnssSpeed(0.0, accuracyMeters = 6.0, timestampMs = t)
                gapClf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.STATIONARY, gapClf.currentMode)
        // Brief non-stationary blip at t=5_000 ms (0 ms dwell -> seeds nonStationarySinceMs = 5_000)
        for (t in 4_020L..5_000L step 20L) {
            val phase = 2.0 * PI * 1.3 * (t / 1000.0)
            gapClf.ingestRotationVector(quaternionFromEulerXDeg(60.0 + 20.0 * sin(phase)), t)
            gapClf.ingestGyro(0.75 * sin(phase), 0.75, t)
        }
        gapClf.ingestGnssSpeed(4.0, accuracyMeters = 6.0, timestampMs = 5_000L)
        assertEquals(PhoneCarriageMode.STATIONARY, gapClf.classify(5_000L))
        // Induce UNKNOWN gap at t = 12_000 ms (> STALENESS_MS = 6_000 ms with non-quiet IMU & no GNSS/steps)
        for (t in 11_020L..12_000L step 20L) {
            val phase = 2.0 * PI * 1.3 * (t / 1000.0)
            gapClf.ingestRotationVector(quaternionFromEulerXDeg(60.0 + 20.0 * sin(phase)), t)
            gapClf.ingestGyro(0.75 * sin(phase), 0.75, t)
        }
        assertEquals(PhoneCarriageMode.STATIONARY, gapClf.classify(12_000L))
        // Resume high speed at t = 12_500 ms (0 ms fresh dwell): MUST stay STATIONARY (UNKNOWN cleared old 5_000 ms timer!)
        for (t in 12_020L..12_500L step 20L) {
            val phase = 2.0 * PI * 1.3 * (t / 1000.0)
            gapClf.ingestRotationVector(quaternionFromEulerXDeg(60.0 + 20.0 * sin(phase)), t)
            gapClf.ingestGyro(0.75 * sin(phase), 0.75, t)
        }
        gapClf.ingestGnssSpeed(5.0, accuracyMeters = 6.0, timestampMs = 12_500L)
        assertEquals(
            "UNKNOWN gap must clear nonStationarySinceMs so resumed motion requires fresh 1.0 s dwell",
            PhoneCarriageMode.STATIONARY,
            gapClf.classify(12_500L)
        )
        // After full fresh 1.0 s dwell at t = 13_500 ms -> now exits cleanly
        for (t in 12_520L..13_500L step 20L) {
            val phase = 2.0 * PI * 1.3 * (t / 1000.0)
            gapClf.ingestRotationVector(quaternionFromEulerXDeg(60.0 + 20.0 * sin(phase)), t)
            gapClf.ingestGyro(0.75 * sin(phase), 0.75, t)
        }
        gapClf.ingestGnssSpeed(5.2, accuracyMeters = 6.0, timestampMs = 13_500L)
        assertTrue("Fresh 1.0 s dwell after UNKNOWN gap must exit STATIONARY", gapClf.classify(13_500L).isCyclingMode())

        // 3. Out-of-order lagged classify()/ingestGnssSpeed() monotonic dwell & reset() state cleanup
        val monoClf = PhoneCarriageClassifier()
        monoClf.setSportContext(SportContextHint.CYCLING)
        for (t in 0L..5_000L step 20L) {
            monoClf.ingestRotationVector(quaternionFromEulerXDeg(80.0), t)
            monoClf.ingestGyro(0.01, 0.02, t)
            if (t % 1_000L == 0L) {
                monoClf.ingestGnssSpeed(0.0, accuracyMeters = 8.0, timestampMs = t)
                monoClf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.STATIONARY, monoClf.currentMode)
        for (t in 5_020L..6_000L step 20L) {
            val phase = 2.0 * PI * 1.3 * (t / 1000.0)
            monoClf.ingestRotationVector(quaternionFromEulerXDeg(60.0 + 20.0 * sin(phase)), t)
            monoClf.ingestGyro(0.75 * sin(phase), 0.75, t)
        }
        monoClf.ingestGnssSpeed(5.0, accuracyMeters = 6.0, timestampMs = 6_000L)
        // Lagged classify(3_800 ms) must clamp to effectiveNowMs = 6_000 ms (never seeding 3_800 ms in the past!)
        assertEquals(PhoneCarriageMode.STATIONARY, monoClf.classify(3_800L))
        // Lagged older poor-accuracy fix (3_800 ms) must not overwrite newer 6_000 ms accuracy/speed
        monoClf.ingestGnssSpeed(5.0, accuracyMeters = 50.0, timestampMs = 3_800L)
        for (t in 6_020L..6_500L step 20L) {
            val phase = 2.0 * PI * 1.3 * (t / 1000.0)
            monoClf.ingestRotationVector(quaternionFromEulerXDeg(60.0 + 20.0 * sin(phase)), t)
            monoClf.ingestGyro(0.75 * sin(phase), 0.75, t)
        }
        assertEquals(
            "At +500 ms (< 1_000 ms monotonic dwell), lagged classify must not bypass fast-exit dwell",
            PhoneCarriageMode.STATIONARY,
            monoClf.classify(6_500L)
        )
        for (t in 6_520L..7_000L step 20L) {
            val phase = 2.0 * PI * 1.3 * (t / 1000.0)
            monoClf.ingestRotationVector(quaternionFromEulerXDeg(60.0 + 20.0 * sin(phase)), t)
            monoClf.ingestGyro(0.75 * sin(phase), 0.75, t)
        }
        assertTrue(
            "At +1_000 ms monotonic dwell (uncorrupted by older 50 m accuracy fix), must exit STATIONARY",
            monoClf.classify(7_000L).isCyclingMode()
        )

        // reset() clears committedMode, nonStationarySinceMs, and lastGnssAccuracyMeters
        monoClf.reset()
        assertEquals(PhoneCarriageMode.UNKNOWN, monoClf.currentMode)
    }

    // REQ-FIL-044.1, REQ-FIL-044.2 / TST-FIL-044.1: Cycling start phone handling / bike-pushing (2026-11-21_081228 rows 1..25),
    // zero-stride Metzger->Bank errand roll (rows 310..340), <2s cold-start glance, and fresh/reset/Long.MIN_VALUE footstrike guard.
    @Test
    fun testCyclingStartPhoneHandlingAndZeroStrideErrandRoll_neverEmitRunHandheld_TST_FIL_044_1() {
        // 0. Fresh, post-reset, and Long.MIN_VALUE underflow guard on hasActiveRunFootstrike()
        val guardClf = PhoneCarriageClassifier()
        assertFalse("Fresh classifier must return false for hasActiveRunFootstrike()", guardClf.hasActiveRunFootstrike())
        assertFalse("Fresh classifier with Long.MIN_VALUE must return false without underflow", guardClf.hasActiveRunFootstrike(Long.MIN_VALUE))
        assertFalse("Fresh classifier with 0L must return false without underflow", guardClf.hasActiveRunFootstrike(0L))
        guardClf.ingestStepEvent(1_000L)
        guardClf.ingestStepEvent(1_380L)
        guardClf.ingestStepEvent(1_760L)
        guardClf.ingestStepEvent(2_140L)
        assertTrue("Active 2.63 Hz steps must report hasActiveRunFootstrike == true", guardClf.hasActiveRunFootstrike(2_200L))
        assertFalse("Explicit Long.MIN_VALUE must still return false even after samples", guardClf.hasActiveRunFootstrike(Long.MIN_VALUE))
        guardClf.reset()
        assertFalse("Post-reset classifier must return false for hasActiveRunFootstrike()", guardClf.hasActiveRunFootstrike())

        // 1. Window 1 (2026-11-21_081228 rows 1..25): start of ride with phone handling + glance +
        //    acc>15m GNSS spike (5.71->7.46->5.89 m/s) + 0.32..0.75 m/s bike-pushing with 0 strides.
        for (stepRegistered in listOf(true, false)) {
            for (includeBaro in listOf(true, false)) {
                val startClf = PhoneCarriageClassifier()
                startClf.setSportContext(SportContextHint.UNKNOWN)
                startClf.setStepDetectorRegistered(stepRegistered)
                for (t in 0L..25_000L step 20L) {
                    val sec = t / 1000.0
                    // Pull phone out & glance at t=3..4.2s, then irregular non-pendulum handling (~0.4 Hz)
                    val pitch = when {
                        t in 3_000L..4_200L -> 20.0
                        t < 3_000L -> 76.0 + 22.0 * sin(2.0 * PI * 0.45 * sec)
                        else -> 68.0 + 24.0 * sin(2.0 * PI * 0.42 * sec)
                    }
                    startClf.ingestRotationVector(quaternionFromEulerXDeg(pitch), t)
                    startClf.ingestGyro(0.90 * sin(2.0 * PI * 0.45 * sec), 0.90, t)
                    // Smooth bike-pushing / pocket-handling accel with zero 2.4-3.6 Hz running footstrikes
                    startClf.ingestAccelerometer(0.35 * sin(2.0 * PI * 0.8 * sec), -0.25 * cos(2.0 * PI * 0.8 * sec), 9.81 + 0.45 * sin(2.0 * PI * 0.8 * sec), t)
                    if (includeBaro && t % 200L == 0L) {
                        startClf.ingestBarometerAltitude(438.0 + 0.65 * sin(PI * sec), t)
                    }
                    if (t % 1_000L == 0L) {
                        val (spd, acc) = when (t) {
                            in 0L..2_000L -> 0.0 to 27.6
                            3_000L -> 5.71 to 27.6
                            4_000L -> 7.46 to 22.0
                            5_000L -> 5.89 to 17.3
                            in 6_000L..15_000L -> (0.32 + 0.03 * ((t - 6_000L) / 1_000L)) to 12.0
                            else -> 0.55 to 8.0
                        }
                        startClf.ingestGnssSpeed(spd, bearingDeg = 90.0, accuracyMeters = acc, timestampMs = t)
                        val mode = startClf.classify(t)
                        assertFalse(
                            "Window 1 start (stepReg=$stepRegistered, baro=$includeBaro) must never emit RUN_* at t=$t (was $mode)",
                            mode.isRunningMode()
                        )
                        assertFalse(startClf.hasActiveRunFootstrike(t))
                    }
                }
                assertEquals(
                    "Low-speed bike pushing (0.32..0.62 m/s, stepReg=$stepRegistered, baro=$includeBaro) must settle in WALKING_TRANSITION",
                    PhoneCarriageMode.WALKING_TRANSITION,
                    startClf.currentMode
                )
            }
        }

        // 2. Window 2 (2026-11-21_081228 rows 310..340, Metzger -> Bank): established BIKE resumes
        //    from stop and rolls 48 m at 2.0..4.0 m/s for 19 s with phone glance, 0 steps across rows 315..332
        //    and 1 isolated step at row 333 (0.70 m/s).
        for (stepRegistered in listOf(true, false)) {
            for (includeBaro in listOf(true, false)) {
                val rollClf = PhoneCarriageClassifier()
                rollClf.setSportContext(SportContextHint.UNKNOWN)
                rollClf.setStepDetectorRegistered(stepRegistered)
                // Establish BIKE_FRONT_POCKET first (t = 0..6s)
                for (t in 0L..6_000L step 20L) {
                    val sec = t / 1000.0
                    val phase = 2.0 * PI * 1.3 * sec
                    rollClf.ingestRotationVector(quaternionFromEulerXDeg(60.0 + 20.0 * sin(phase)), t)
                    rollClf.ingestGyro(0.75 * sin(phase), 0.75, t)
                    rollClf.ingestAccelerometer(0.3 * sin(phase), -0.2 * cos(phase), 9.81 + 0.4 * sin(phase), t)
                    if (includeBaro && t % 200L == 0L) rollClf.ingestBarometerAltitude(438.0 + 0.50 * sin(PI * sec), t)
                    if (t % 1_000L == 0L) {
                        rollClf.ingestGnssSpeed(6.5, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                        rollClf.classify(t)
                    }
                }
                assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, rollClf.currentMode)

                // Stationary stop (t = 6..12s)
                for (t in 6_020L..12_000L step 20L) {
                    rollClf.ingestRotationVector(quaternionFromEulerXDeg(78.0), t)
                    rollClf.ingestGyro(0.01, 0.01, t)
                    rollClf.ingestAccelerometer(0.0, 0.0, 9.81, t)
                    if (t % 1_000L == 0L) {
                        rollClf.ingestGnssSpeed(0.0, bearingDeg = 90.0, accuracyMeters = 6.0, timestampMs = t)
                        rollClf.classify(t)
                    }
                }
                assertEquals(PhoneCarriageMode.STATIONARY, rollClf.currentMode)

                // 19 s roll-out (t = 12..31s, 2.71..3.98..0.70 m/s) with phone glance at t = 13..14s + 1 isolated step at t = 30s
                for (t in 12_020L..31_000L step 20L) {
                    val sec = t / 1000.0
                    val phase = 2.0 * PI * 1.35 * sec
                    val pitch = if (t in 13_000L..14_200L) 22.0 else 64.0 + 25.0 * sin(phase)
                    rollClf.ingestRotationVector(quaternionFromEulerXDeg(pitch), t)
                    rollClf.ingestGyro(0.95 * sin(phase), 0.95, t)
                    rollClf.ingestAccelerometer(0.35 * sin(phase), -0.25 * cos(phase), 9.81 + 0.45 * sin(phase), t)
                    if (includeBaro && t % 200L == 0L) rollClf.ingestBarometerAltitude(438.0 + 0.65 * sin(PI * sec), t)
                    if (stepRegistered && t == 30_000L) rollClf.ingestStepEvent(t)
                    if (t % 1_000L == 0L) {
                        val rollSec = (t - 12_000L) / 1_000L
                        val speed = when {
                            rollSec <= 4L -> 2.71 + 0.25 * rollSec
                            rollSec <= 14L -> 3.98 - 0.12 * (rollSec - 4L)
                            else -> 0.70
                        }
                        rollClf.ingestGnssSpeed(speed, bearingDeg = 90.0, accuracyMeters = 6.0, timestampMs = t)
                        val mode = rollClf.classify(t)
                        assertFalse(
                            "Window 2 zero-stride roll (stepReg=$stepRegistered, baro=$includeBaro) must never emit RUN_* at t=$t (was $mode)",
                            mode.isRunningMode()
                        )
                        assertFalse(rollClf.hasActiveRunFootstrike(t))
                    }
                }
            }
        }

        // 3. Cold-start < 2 s phone glance without accel warmup or step detector must never beat BIKE_FRONT_POCKET
        for (includeBaro in listOf(true, false)) {
            val coldGlanceClf = PhoneCarriageClassifier()
            coldGlanceClf.setSportContext(SportContextHint.UNKNOWN)
            coldGlanceClf.setStepDetectorRegistered(false)
            for (t in 0L..4_500L step 20L) {
                val sec = t / 1000.0
                val pitch = if (t >= 3_200L) 20.0 else 65.0 + 24.0 * sin(2.0 * PI * 1.3 * sec)
                coldGlanceClf.ingestRotationVector(quaternionFromEulerXDeg(pitch), t)
                coldGlanceClf.ingestGyro(0.95 * sin(2.0 * PI * 1.3 * sec), 0.95, t)
                if (includeBaro && t % 200L == 0L) coldGlanceClf.ingestBarometerAltitude(438.0 + 0.65 * sin(PI * sec), t)
                if (t % 1_000L == 0L) {
                    coldGlanceClf.ingestGnssSpeed(3.2, bearingDeg = 90.0, accuracyMeters = 5.0, timestampMs = t)
                    val mode = coldGlanceClf.classify(t)
                    assertFalse(
                        "Cold-start non-running glance (baro=$includeBaro) must not emit RUN_HANDHELD at t=$t (was $mode)",
                        mode == PhoneCarriageMode.RUN_HANDHELD
                    )
                }
            }
            assertTrue(
                "Cold-start non-running glance (baro=$includeBaro) must settle in BIKE_* (was ${coldGlanceClf.currentMode})",
                coldGlanceClf.currentMode.isCyclingMode()
            )
        }
    }

    // REQ-FIL-044.1, REQ-FIL-044.2 / TST-FIL-044.2: Genuine triathlon T2 slow jogger (2.0 m/s, 153 spm)
    // with handheld wrist glance across all 4 sensor profiles (hardware steps vs 50-Hz accel, with/without barometer).
    @Test
    fun testTriathlonT2SlowJoggerWithHandheldGlance_crossDeviceHardwareAndAccelFootstrikes_TST_FIL_044_2() {
        for (useHardwareSteps in listOf(true, false)) {
            for (includeBaro in listOf(true, false)) {
                for (hint in listOf(SportContextHint.UNKNOWN, SportContextHint.CYCLING)) {
                    val clf = PhoneCarriageClassifier()
                    clf.setSportContext(hint)
                    clf.setStepDetectorRegistered(useHardwareSteps)
                    // Phase 1: Cycling leg (0..5s)
                    for (t in 0L..5_000L step 20L) {
                        val sec = t / 1000.0
                        val phase = 2.0 * PI * 1.3 * sec
                        clf.ingestRotationVector(quaternionFromEulerXDeg(60.0 + 20.0 * sin(phase)), t)
                        clf.ingestGyro(0.75 * sin(phase), 0.75, t)
                        clf.ingestAccelerometer(0.3 * sin(phase), -0.2 * cos(phase), 9.81 + 0.4 * sin(phase), t)
                        if (includeBaro && t % 200L == 0L) clf.ingestBarometerAltitude(438.0 + 0.50 * sin(PI * sec), t)
                        if (t % 1_000L == 0L) {
                            clf.ingestGnssSpeed(7.5, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                            clf.classify(t)
                        }
                    }
                    assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, clf.currentMode)

                    // Phase 2: T2 walking dismount (5..10s, 1.1 m/s)
                    for (t in 5_020L..10_000L step 20L) {
                        val sec = t / 1000.0
                        val phase = 2.0 * PI * 0.9 * sec
                        clf.ingestRotationVector(quaternionFromEulerXDeg(74.0 + 8.0 * sin(phase)), t)
                        clf.ingestGyro(0.22 * sin(phase), 0.22, t)
                        clf.ingestAccelerometer(0.2 * sin(phase), 0.1 * cos(phase), 9.81 + 0.5 * sin(2.0 * phase), t)
                        if (t % 1_000L == 0L) {
                            clf.ingestGnssSpeed(1.1, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                            clf.classify(t)
                        }
                    }
                    assertEquals(PhoneCarriageMode.WALKING_TRANSITION, clf.currentMode)

                    // Phase 3: T2 slow jogger (10..20s, 2.0 m/s, 2.55 Hz = 153 spm) with handheld wrist glance at t=17..18.2s
                    var lastStepMs = 9_500L
                    val stepPeriodMs = (1000.0 / 2.55).toLong() // ~392 ms
                    for (t in 10_020L..20_000L step 20L) {
                        val sec = t / 1000.0
                        val armPhase = 2.0 * PI * 1.28 * sec
                        val strikePhase = 2.0 * PI * 2.55 * sec
                        val pitch = if (t in 17_000L..18_200L) 20.0 else 72.0 + 25.0 * sin(armPhase)
                        val rawGyro = if (t in 17_000L..17_300L) 6.0 else 2.4
                        val q = quaternionFromEulerXDeg(pitch)
                        clf.ingestRotationVector(q, t)
                        clf.ingestGyro(1.25 * sin(armPhase), rawGyro, t)
                        if (!useHardwareSteps) {
                            ingestWorldVerticalAccel(clf, q, 9.81 + 4.2 * sin(armPhase) + 4.2 * sin(strikePhase), t)
                        }
                        if (useHardwareSteps && t - lastStepMs >= stepPeriodMs) {
                            clf.ingestStepEvent(t)
                            lastStepMs = t
                        }
                        if (includeBaro && t % 200L == 0L) clf.ingestBarometerAltitude(438.0 + 0.12 * sin(PI * sec), t)
                        if (t % 1_000L == 0L) {
                            clf.ingestGnssSpeed(2.0, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                            clf.classify(t)
                        }
                    }
                    assertTrue(
                        "T2 slow 2.0 m/s jogger (hwStep=$useHardwareSteps, baro=$includeBaro, hint=$hint) must report hasActiveRunFootstrike == true",
                        clf.hasActiveRunFootstrike(20_000L)
                    )
                    assertEquals(
                        "T2 slow 2.0 m/s jogger glancing at handheld phone (hwStep=$useHardwareSteps, baro=$includeBaro, hint=$hint) must commit RUN_HANDHELD",
                        PhoneCarriageMode.RUN_HANDHELD,
                        clf.currentMode
                    )
                }
            }
        }
    }

    // REQ-FIL-047.2 / TST-FIL-047.2: Walking-speed BIKE_* suppression (< bikeLowSpeedFloorMps without wheel),
    // zero all-(-Infinity) RUN_WAIST_HIP leak, custom SportSpeedPriors bounds, wheel/established-climb continuity & sprint mask.
    @Test
    fun testWalkingSpeedBikeSuppressionAndBoundedSportSpeedPriors_tstFil047_2() {
        // 1. Brisk walking at 1.75–1.95 m/s with pocket swing & confirmedNoFootstrikes == true (zero STEP events,
        //    low 2.1–4.2 Hz impact RMS) under SportContextHint.UNKNOWN must NEVER emit BIKE_* or RUN_WAIST_HIP!
        for (speedMps in listOf(0.55, 1.44, 1.75, 1.95)) {
            val walker = PhoneCarriageClassifier()
            walker.setSportContext(SportContextHint.UNKNOWN)
            walker.setStepDetectorRegistered(false)
            for (t in 0L..8_000L step 20L) {
                val sec = t / 1000.0
                val phase = 2.0 * PI * 1.25 * sec // cycling-like pocket swing frequency
                walker.ingestRotationVector(quaternionFromEulerXDeg(58.0 + 24.0 * sin(phase)), t)
                walker.ingestGyro(0.75 * sin(phase), 0.75, t)
                walker.ingestAccelerometer(0.2 * sin(phase), 0.2 * cos(phase), 9.81 + 0.4 * sin(phase), t)
                if (t % 200L == 0L) walker.ingestBarometerAltitude(420.0 + 0.45 * sin(PI * sec), t)
                if (t % 1_000L == 0L) {
                    walker.ingestGnssSpeed(speedMps, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                    val mode = walker.classify(t)
                    assertFalse("Walking at $speedMps m/s must never emit BIKE_* (was $mode at t=$t)", mode.isCyclingMode())
                    assertFalse("Walking at $speedMps m/s must never leak to RUN_* (was $mode at t=$t)", mode.isRunningMode())
                }
            }
            assertEquals("Walking at $speedMps m/s must resolve to WALKING_TRANSITION", PhoneCarriageMode.WALKING_TRANSITION, walker.currentMode)
        }

        // 2. Custom user SportSpeedPriors (Spaziergang max=2.2, Einkaufen min=2.78, Run max=6.2):
        //    - Suppresses BIKE_* at 2.15 m/s without wheel, preserves 2.25 m/s steep uphill MTB with confirmedNoFootstrikes,
        //    - Preserves wheelActiveMoving bypass at 1.2 m/s,
        //    - Preserves already-established cycling session slowing to 1.85 m/s on steep climb (confirmedNoFootstrikes),
        //    - Raises Sport=RUN cycling mask up to 6.2 m/s and retains priors across reset().
        val customPriors = SportSpeedPriors(maxWalkSpeedMps = 2.2, minBikeSpeedMps = 2.78, maxRunSpeedMps = 6.2)

        val briskCustom = PhoneCarriageClassifier(sportSpeedPriors = customPriors)
        for (t in 0L..7_000L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 1.2 * sec
            briskCustom.ingestRotationVector(quaternionFromEulerXDeg(58.0 + 22.0 * sin(phase)), t)
            briskCustom.ingestGyro(0.70 * sin(phase), 0.70, t)
            briskCustom.ingestAccelerometer(0.2, 0.2, 9.81 + 0.3 * sin(phase), t)
            if (t % 200L == 0L) briskCustom.ingestBarometerAltitude(420.0 + 0.45 * sin(PI * sec), t)
            if (t % 1_000L == 0L) {
                briskCustom.ingestGnssSpeed(2.15, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                briskCustom.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.WALKING_TRANSITION, briskCustom.currentMode)

        // Wheel sensor bypasses low-speed floor cleanly at 1.2 m/s
        val wheelClimb = PhoneCarriageClassifier(sportSpeedPriors = customPriors)
        feedWindow50Hz(
            classifier = wheelClimb,
            startMs = 0L,
            durationMs = 6_000L,
            basePitchDeg = 55.0,
            pitchAmpDeg = 22.0,
            oscFreqHz = 1.15,
            yawAmpRadPerSec = 0.70,
            baroAmpM = 0.45,
            speedMps = 1.2,
            wheelSpeedMps = 1.2
        )
        assertTrue("Active wheel sensor at 1.2 m/s must still classify BIKE_*", wheelClimb.currentMode.isCyclingMode())

        // Already-established cycling session slowing to 1.85 m/s on steep climb (confirmedNoFootstrikes) stays BIKE_*
        val establishedClimb = PhoneCarriageClassifier(sportSpeedPriors = customPriors)
        for (t in 0L..6_000L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 1.2 * sec
            establishedClimb.ingestRotationVector(quaternionFromEulerXDeg(56.0 + 20.0 * sin(phase)), t)
            establishedClimb.ingestGyro(0.68 * sin(phase), 0.68, t)
            establishedClimb.ingestAccelerometer(0.2, 0.2, 9.81 + 0.3 * sin(phase), t)
            if (t % 200L == 0L) establishedClimb.ingestBarometerAltitude(500.0 + 0.45 * sin(PI * sec), t)
            if (t % 1_000L == 0L) {
                establishedClimb.ingestGnssSpeed(6.0, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                establishedClimb.classify(t)
            }
        }
        assertTrue("Expected established BIKE_* at 6.0 m/s", establishedClimb.currentMode.isCyclingMode())
        for (t in 6_020L..12_000L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 1.0 * sec
            establishedClimb.ingestRotationVector(quaternionFromEulerXDeg(56.0 + 18.0 * sin(phase)), t)
            establishedClimb.ingestGyro(0.62 * sin(phase), 0.62, t)
            establishedClimb.ingestAccelerometer(0.2, 0.2, 9.81 + 0.3 * sin(phase), t)
            if (t % 200L == 0L) establishedClimb.ingestBarometerAltitude(500.0 + 0.45 * sin(PI * sec), t)
            if (t % 1_000L == 0L) {
                establishedClimb.ingestGnssSpeed(1.85, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                establishedClimb.classify(t)
            }
        }
        assertTrue("Established cycling climbing at 1.85 m/s with confirmedNoFootstrikes must hold BIKE_*", establishedClimb.currentMode.isCyclingMode())

        // Fast runner with maxRunSpeedMps = 6.2 masks BIKE_* at 5.8 m/s; low DB avg (4.0) still preserves >= 5.5 mask
        val fastRunMask = PhoneCarriageClassifier(sportSpeedPriors = customPriors)
        fastRunMask.setSportContext(SportContextHint.RUNNING)
        for (t in 0L..6_000L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 1.25 * sec
            fastRunMask.ingestRotationVector(quaternionFromEulerXDeg(58.0 + 24.0 * sin(phase)), t)
            fastRunMask.ingestGyro(0.70 * sin(phase), 0.70, t)
            if (t % 1_000L == 0L) {
                fastRunMask.ingestGnssSpeed(5.8, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                assertFalse("Sport=RUN at 5.8 m/s < maxRunSpeedMps(6.2) must mask BIKE_*", fastRunMask.classify(t).isCyclingMode())
            }
        }
        fastRunMask.reset()
        assertEquals("reset() must retain loaded SportSpeedPriors", customPriors, fastRunMask.currentSportSpeedPriors)
    }

    // REQ-FIL-047.2 / TST-FIL-047.2 (Stage 6 Bounce 1/5 regression): Fresh-install SportTypes.db priors
    // (MTB=[4.0, 5.5] -> clamped minBike=3.5 m/s) must suppress BIKE_* up to 3.49 m/s WITHOUT forcing
    // 2.01-3.49 m/s auto-detect (UNKNOWN) runners into WALKING_TRANSITION when !confirmedNoFootstrikes.
    @Test
    fun testFreshInstallPriors_autoDetectRunnerAtThreeMpsWithAcfDip_classifiesAsRunNotWalking_tstFil047_2() {
        val freshInstallPriors = SportSpeedPriors.fromBands(
            listOf(SportSpeedBand(com.atrainingtracker.banalservice.BSportType.BIKE, 4.0, 5.5, "MTB", "MTB", "mountain_biking"))
        )
        assertEquals(3.5, freshInstallPriors.minBikeSpeedMps, 1e-6)
        assertEquals(2.0, freshInstallPriors.maxWalkSpeedMps, 1e-6)

        // Sub-case 1: Auto-detect (UNKNOWN) runner at 3.0 m/s with stepDetectorRegistered=true entering
        // a 6 s uneven-trail step-batching gap + ACF dip (in-band chirped impact RMS >= 2.2 m/s^2 ->
        // !confirmedNoFootstrikes, !hasActiveRunningCadence, suppressCyclingForLowSpeed=true at 3.0 < 3.5).
        // Must stay RUN_* (never drop to WALKING_TRANSITION or BIKE_*).
        val trailGapClf = PhoneCarriageClassifier(sportSpeedPriors = freshInstallPriors)
        trailGapClf.setSportContext(SportContextHint.UNKNOWN)
        trailGapClf.setStepDetectorRegistered(true)
        var lastStepMs = -400L
        for (t in 0L..5_000L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 1.35 * sec
            trailGapClf.ingestRotationVector(quaternionFromEulerXDeg(76.0 + 16.0 * sin(phase)), t)
            trailGapClf.ingestGyro(0.55 * sin(phase), 0.55, t)
            trailGapClf.ingestAccelerometer(0.3, 0.2, 9.81 + 4.0 * sin(2.0 * PI * 2.7 * sec), t)
            if (t % 200L == 0L) trailGapClf.ingestBarometerAltitude(450.0 + 0.25 * sin(PI * sec), t)
            if (t - lastStepMs >= 370L) { trailGapClf.ingestStepEvent(t); lastStepMs = t }
            if (t % 1_000L == 0L) {
                trailGapClf.ingestGnssSpeed(3.0, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                trailGapClf.classify(t)
            }
        }
        assertTrue("Expected initial RUN_* lock before trail gap, got ${trailGapClf.currentMode}", trailGapClf.currentMode.isRunningMode())
        for (t in 5_020L..11_000L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 1.35 * sec
            trailGapClf.ingestRotationVector(quaternionFromEulerXDeg(76.0 + 16.0 * sin(phase)), t)
            trailGapClf.ingestGyro(0.55 * sin(phase), 0.55, t)
            val trailAccelZ = 9.81 + 3.8 * sin(2.0 * PI * 2.4 * sec + 2.2 * sin(1.7 * sec)) + 2.4 * cos(2.0 * PI * 3.55 * sec)
            trailGapClf.ingestAccelerometer(0.4, -0.3, trailAccelZ, t)
            if (t % 200L == 0L) trailGapClf.ingestBarometerAltitude(450.0 + 0.25 * sin(PI * sec), t)
            if (t % 1_000L == 0L) {
                trailGapClf.ingestGnssSpeed(3.0, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                val mode = trailGapClf.classify(t)
                assertTrue(
                    "Uneven-trail 3.0 m/s runner under minBike=3.5 must remain RUN_* at t=$t (was $mode)",
                    mode.isRunningMode()
                )
            }
        }

        // Sub-case 2: Cold-start auto-detect (UNKNOWN) runner at 3.0 m/s with TYPE_STEP_DETECTOR absent/denied
        // and in-band chirped high-impact accel (!confirmedNoFootstrikes, !hasActiveRunningCadence).
        val noStepClf = PhoneCarriageClassifier(sportSpeedPriors = freshInstallPriors)
        noStepClf.setSportContext(SportContextHint.UNKNOWN)
        noStepClf.setStepDetectorRegistered(false)
        for (t in 0L..7_000L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 1.35 * sec
            noStepClf.ingestRotationVector(quaternionFromEulerXDeg(76.0 + 16.0 * sin(phase)), t)
            noStepClf.ingestGyro(0.55 * sin(phase), 0.55, t)
            val trailAccelZ = 9.81 + 3.8 * sin(2.0 * PI * 2.4 * sec + 2.2 * sin(1.7 * sec)) + 2.4 * cos(2.0 * PI * 3.55 * sec)
            noStepClf.ingestAccelerometer(0.4, -0.3, trailAccelZ, t)
            if (t % 200L == 0L) noStepClf.ingestBarometerAltitude(450.0 + 0.25 * sin(PI * sec), t)
            if (t % 1_000L == 0L) {
                noStepClf.ingestGnssSpeed(3.0, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                val mode = noStepClf.classify(t)
                assertFalse("No-step-detector 3.0 m/s runner must not classify BIKE_* (was $mode at t=$t)", mode.isCyclingMode())
            }
        }
        assertTrue(
            "No-step-detector 3.0 m/s auto-detect runner with minBike=3.5 must resolve to RUN_*, got ${noStepClf.currentMode}",
            noStepClf.currentMode.isRunningMode()
        )

        // Sub-case 3: Brisk walk at 1.8 m/s (<= maxWalk=2.0 m/s) under same fresh-install priors still resolves WALKING_TRANSITION
        val walkClf = PhoneCarriageClassifier(sportSpeedPriors = freshInstallPriors)
        walkClf.setSportContext(SportContextHint.UNKNOWN)
        for (t in 0L..7_000L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 0.90 * sec
            walkClf.ingestRotationVector(quaternionFromEulerXDeg(72.0 + 12.0 * sin(phase)), t)
            walkClf.ingestGyro(0.28 * sin(phase), 0.28, t)
            walkClf.ingestAccelerometer(0.2, 0.2, 9.81 + 0.35 * sin(phase), t)
            if (t % 1_000L == 0L) {
                walkClf.ingestGnssSpeed(1.8, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                assertFalse("1.8 m/s walk must never classify BIKE_*", walkClf.classify(t).isCyclingMode())
            }
        }
        assertEquals(PhoneCarriageMode.WALKING_TRANSITION, walkClf.currentMode)
    }

    // REQ-FIL-050.1 / TST-FIL-050.1: Direction-agnostic handling detector across gyro+gravity, gyro-free,
    // rotvec-free devices, cyclic pedaling immunity, negative/backward timestamp guards & reset().
    @Test
    fun testHandlingDetector_crossDeviceFallbackCyclicImmunityMonotonicGuardsAndReset_tstFil050_1() {
        // 1. Steady cyclic front-pocket pedaling (even with gyro up to 4.8 rad/s) must NOT fire handling event
        val pedalClf = PhoneCarriageClassifier()
        for (t in 0L..8_000L step 20L) {
            val phase = 2.0 * PI * 1.35 * (t / 1000.0)
            pedalClf.ingestRotationVector(quaternionFromEulerXDeg(60.0 + 22.0 * sin(phase)), t)
            pedalClf.ingestGyro(0.75 * sin(phase), 4.8, t)
        }
        assertEquals("Cyclic pedaling must not fire handling event", Long.MIN_VALUE, pedalClf.lastHandlingEventMsForTest())

        // 2. Gyro + gravity stow burst (5 deg handlebar -> 55 deg pocket + 6.2 rad/s gyro) fires handling (0 glances!)
        val gyroGravClf = PhoneCarriageClassifier()
        for (t in 0L..5_500L step 20L) {
            val pitch = if (t < 3_500L) 5.0 else 55.0
            val gyro = if (t in 3_400L..3_800L) 6.2 else 0.05
            gyroGravClf.ingestRotationVector(quaternionFromEulerXDeg(pitch), t)
            gyroGravClf.ingestGyro(0.05, gyro, t)
        }
        assertTrue("Stow handling burst must set lastHandlingEventMs", gyroGravClf.lastHandlingEventMsForTest() >= 3_500L)
        assertFalse("Stow handling burst (5->55 deg) must NOT fire viewing glance", gyroGravClf.isGlanceActive(5_500L))
        // Negative/backward timestamps must not overwrite lastHandlingEventMs
        val recorded = gyroGravClf.lastHandlingEventMsForTest()
        gyroGravClf.ingestRotationVector(quaternionFromEulerXDeg(5.0), -100L)
        gyroGravClf.ingestGyro(0.0, 9.0, recorded - 500L)
        assertEquals("Negative/backward timestamps must keep monotonic lastHandlingEventMs", recorded, gyroGravClf.lastHandlingEventMsForTest())
        gyroGravClf.reset()
        assertEquals("reset() must clear lastHandlingEventMs", Long.MIN_VALUE, gyroGravClf.lastHandlingEventMsForTest())

        // 3. Gyro-free budget phone (!hasSeenGyro): settled >= 45 deg gravity reorientation fires handling
        val gyroFreeClf = PhoneCarriageClassifier()
        for (t in 0L..5_500L step 20L) {
            val pitch = if (t < 3_500L) 10.0 else 62.0 // 52 deg shift, settled recSdDeg == 0
            gyroFreeClf.ingestRotationVector(quaternionFromEulerXDeg(pitch), t)
        }
        assertTrue("Gyro-free >= 45 deg settled reorientation must fire handling", gyroFreeClf.lastHandlingEventMsForTest() >= 3_500L)

        // 4. Rotvec-free gyro-only phone (!hasSeenRotVec): >= 5.5 rad/s burst fires handling
        val rotVecFreeClf = PhoneCarriageClassifier()
        for (t in 0L..2_000L step 20L) {
            val mag = if (t in 1_000L..1_200L) 6.0 else 0.5
            rotVecFreeClf.ingestGyro(0.4, mag, t)
        }
        assertTrue("Rotvec-free >= 5.5 rad/s gyro burst must fire handling", rotVecFreeClf.lastHandlingEventMsForTest() >= 1_000L)
    }

    // REQ-FIL-050.2 / REQ-FIL-050.3 / TST-FIL-050.2: Downhill coasting immunity, pre-accumulated coasting + dismount
    // burst zero instant flash, 4 s post-handling relocation, 6 s intra-run relocation, fast 4 s JERSEY->POCKET
    // startup upgrade, and 60 s silent-relocation recovery.
    @Test
    fun testAsymmetricHandlingGatedTransitions_coastingImmunityPostHandlingDwellStartupUpgradeAndFallback_tstFil050_2() {
        // 1. Downhill coasting past 10 s startup window (25 s smooth BIKE_JERSEY_BACK signature, no handling burst)
        //    must stay BIKE_FRONT_POCKET, and a dismount handling burst at t = 36 s must NOT flash BIKE_JERSEY_BACK!
        val coastClf = PhoneCarriageClassifier()
        coastClf.setSportContext(SportContextHint.CYCLING)
        feedWindow50Hz(
            coastClf, 0L, 11_000L, basePitchDeg = 60.0, pitchAmpDeg = 20.0, oscFreqHz = 1.35,
            yawAmpRadPerSec = 0.78, baroAmpM = 0.55, speedMps = 7.5, wheelSpeedMps = 7.5
        )
        assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, coastClf.currentMode)

        // Coast 25 s (t = 11..36 s) with quiet thigh (BIKE_JERSEY_BACK features)
        val afterCoast = feedWindow50Hz(
            coastClf, 11_020L, 25_000L, basePitchDeg = 48.0, pitchAmpDeg = 3.5, oscFreqHz = 1.1,
            yawAmpRadPerSec = 0.16, baroAmpM = 0.22, speedMps = 8.0, wheelSpeedMps = 8.0
        )
        assertEquals("25 s downhill coasting without handling burst must stay BIKE_FRONT_POCKET", PhoneCarriageMode.BIKE_FRONT_POCKET, afterCoast)

        // Sudden dismount handling burst at t = 36.1..36.6 s (gyro 6.5 rad/s + 50 deg pitch shift) must NOT instantly flip BIKE_JERSEY_BACK
        for (t in 36_040L..37_500L step 20L) {
            val pitch = if (t < 36_300L) 48.0 else 0.0
            val gyro = if (t in 36_100L..36_500L) 6.5 else 0.16
            coastClf.ingestRotationVector(quaternionFromEulerXDeg(pitch), t)
            coastClf.ingestGyro(0.16, gyro, t)
            if (t % 200L == 0L) coastClf.ingestBarometerAltitude(300.0 + 0.22 * sin(PI * (t / 1000.0)), t)
            if (t % 1_000L == 0L) {
                coastClf.ingestGnssSpeed(7.5, 90.0, 4.0, t)
                coastClf.ingestWheelSpeed(7.5, t)
                assertEquals(
                    "Pre-accumulated coasting + handling burst must NOT flash BIKE_JERSEY_BACK before 4 s post-handling dwell",
                    PhoneCarriageMode.BIKE_FRONT_POCKET,
                    coastClf.classify(t)
                )
            }
        }

        // 2. Genuine mid-ride relocation BIKE_FRONT_POCKET -> BIKE_JERSEY_BACK with handling burst transitions after 4 s settled dwell
        val relocClf = PhoneCarriageClassifier()
        relocClf.setSportContext(SportContextHint.CYCLING)
        feedWindow50Hz(
            relocClf, 0L, 11_000L, basePitchDeg = 60.0, pitchAmpDeg = 20.0, oscFreqHz = 1.35,
            yawAmpRadPerSec = 0.78, baroAmpM = 0.55, speedMps = 7.5, wheelSpeedMps = 7.5
        )
        assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, relocClf.currentMode)
        // Handling burst at t = 11.1..11.8 s (rotate from 60 deg to 10 deg -> > 45 deg, gyro 6.5 rad/s), then settle at jersey 48 deg
        for (t in 11_020L..12_500L step 20L) {
            val pitch = if (t < 12_000L) 10.0 else 48.0
            val gyro = if (t in 11_100L..11_600L) 6.5 else 0.18
            relocClf.ingestRotationVector(quaternionFromEulerXDeg(pitch), t)
            relocClf.ingestGyro(0.18, gyro, t)
            if (t % 200L == 0L) relocClf.ingestBarometerAltitude(300.0 + 0.22 * sin(PI * (t / 1000.0)), t)
            if (t % 1_000L == 0L) {
                relocClf.ingestGnssSpeed(7.5, 90.0, 4.0, t)
                relocClf.ingestWheelSpeed(7.5, t)
                relocClf.classify(t)
            }
        }
        assertTrue("Relocation burst must be detected", relocClf.lastHandlingEventMsForTest() >= 11_000L)
        val afterReloc = feedWindow50Hz(
            relocClf, 12_520L, 10_000L, basePitchDeg = 48.0, pitchAmpDeg = 4.0, oscFreqHz = 1.1,
            yawAmpRadPerSec = 0.18, baroAmpM = 0.22, speedMps = 7.5, wheelSpeedMps = 7.5
        )
        assertEquals("Genuine post-handling relocation must commit BIKE_JERSEY_BACK", PhoneCarriageMode.BIKE_JERSEY_BACK, afterReloc)

        // 3. Asymmetric fast startup upgrade (even past 10 s!): BIKE_JERSEY_BACK -> BIKE_FRONT_POCKET upgrades without handling burst
        val startupClf = PhoneCarriageClassifier()
        startupClf.setSportContext(SportContextHint.CYCLING)
        feedWindow50Hz(
            startupClf, 0L, 12_000L, basePitchDeg = 48.0, pitchAmpDeg = 4.5, oscFreqHz = 1.1,
            yawAmpRadPerSec = 0.18, baroAmpM = 0.22, speedMps = 7.5, wheelSpeedMps = 7.5
        )
        assertEquals(PhoneCarriageMode.BIKE_JERSEY_BACK, startupClf.currentMode)
        val upgraded = feedWindow50Hz(
            startupClf, 12_020L, 9_000L, basePitchDeg = 60.0, pitchAmpDeg = 20.0, oscFreqHz = 1.35,
            yawAmpRadPerSec = 0.78, baroAmpM = 0.55, speedMps = 7.5, wheelSpeedMps = 7.5
        )
        assertEquals("Startup refinement must not require handling burst", Long.MIN_VALUE, startupClf.lastHandlingEventMsForTest())
        assertEquals("BIKE_JERSEY_BACK -> BIKE_FRONT_POCKET must upgrade rapidly without handling burst", PhoneCarriageMode.BIKE_FRONT_POCKET, upgraded)

        // 4. Silent gentle relocation (zero handling burst, past 10 s) BIKE_FRONT_POCKET -> BIKE_JERSEY_BACK recovers after >= 60 s fallback
        val silentClf = PhoneCarriageClassifier()
        silentClf.setSportContext(SportContextHint.CYCLING)
        feedWindow50Hz(
            silentClf, 0L, 11_000L, basePitchDeg = 60.0, pitchAmpDeg = 20.0, oscFreqHz = 1.35,
            yawAmpRadPerSec = 0.78, baroAmpM = 0.55, speedMps = 7.5, wheelSpeedMps = 7.5
        )
        assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, silentClf.currentMode)
        val midSilent = feedWindow50Hz(
            silentClf, 11_020L, 45_000L, basePitchDeg = 48.0, pitchAmpDeg = 4.0, oscFreqHz = 1.1,
            yawAmpRadPerSec = 0.18, baroAmpM = 0.22, speedMps = 7.5, wheelSpeedMps = 7.5
        )
        assertEquals("Silent relocation must stay BIKE_FRONT_POCKET at 45 s (< 60 s fallback)", PhoneCarriageMode.BIKE_FRONT_POCKET, midSilent)
        val recoveredSilent = feedWindow50Hz(
            silentClf, 56_040L, 25_000L, basePitchDeg = 48.0, pitchAmpDeg = 4.0, oscFreqHz = 1.1,
            yawAmpRadPerSec = 0.18, baroAmpM = 0.22, speedMps = 7.5, wheelSpeedMps = 7.5
        )
        assertEquals("Silent relocation must recover to BIKE_JERSEY_BACK after >= 60 s fallback dwell", PhoneCarriageMode.BIKE_JERSEY_BACK, recoveredSilent)

        // 5. Intra-run unlikely swap (past 10 s) RUN_WAIST_HIP -> RUN_BICEP_ARM blocked without handling (< 60 s), allowed after handling + 6 s
        val runClf = PhoneCarriageClassifier()
        runClf.setSportContext(SportContextHint.RUNNING)
        feedWindow50Hz(
            runClf, 0L, 11_000L, basePitchDeg = 80.0, pitchAmpDeg = 5.0, oscFreqHz = 2.9,
            yawAmpRadPerSec = 0.30, baroAmpM = 0.25, speedMps = 3.2, stepFreqHz = 2.9
        )
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, runClf.currentMode)
        val noHandleBicep = feedWindow50Hz(
            runClf, 11_020L, 12_000L, basePitchDeg = 65.0, pitchAmpDeg = 24.0, oscFreqHz = 1.45,
            yawAmpRadPerSec = 0.38, baroAmpM = 0.20, speedMps = 3.2, stepFreqHz = 2.9
        )
        assertEquals("RUN_WAIST_HIP -> RUN_BICEP_ARM without handling burst must hold (< 60 s)", PhoneCarriageMode.RUN_WAIST_HIP, noHandleBicep)
        for (t in 23_040L..24_200L step 20L) {
            val pitch = if (t < 23_800L) 15.0 else 65.0
            val gyro = if (t in 23_100L..23_600L) 6.5 else 0.38
            runClf.ingestRotationVector(quaternionFromEulerXDeg(pitch), t)
            runClf.ingestGyro(0.38, gyro, t)
            if (t % 345L == 0L) runClf.ingestStepEvent(t)
        }
        val postHandleBicep = feedWindow50Hz(
            runClf, 24_220L, 12_000L, basePitchDeg = 65.0, pitchAmpDeg = 24.0, oscFreqHz = 1.45,
            yawAmpRadPerSec = 0.38, baroAmpM = 0.20, speedMps = 3.2, stepFreqHz = 2.9
        )
        assertEquals("RUN_WAIST_HIP -> RUN_BICEP_ARM after handling burst + 6 s dwell must transition", PhoneCarriageMode.RUN_BICEP_ARM, postHandleBicep)
    }

    // REQ-FIL-052.1 / REQ-FIL-052.2 / TST-FIL-052.1: Waist-belt tilt drift across 37-60 deg (including
    // uphill torso lean with low gyro < 4.5 rad/s & running bounce recSd > 3.5 deg) triggers 0 false glances
    // and 0 phantom 21 s RUN_HANDHELD bursts, while negative/backward timestamps are ignored cleanly.
    @Test
    fun testWaistBeltTiltDriftRejectedAndMonotonicGlanceGuard_tstFil052_1() {
        val clf = PhoneCarriageClassifier()
        clf.setSportContext(SportContextHint.RUNNING)
        clf.setStepDetectorRegistered(true)

        var lastStepMs = -400L
        var falseGlances = 0
        var handheldSeconds = 0
        // 0..8 s: steady waist belt ~80 deg
        // 8..16 s: belt sag 80 -> 55 deg (delta=25, recIncl=55 > 45)
        // 16..24 s: recover 70 deg -> belt sag 68 -> 48 deg (delta=20 < 24, recIncl=48 > 45)
        // 24..36 s: recover 75 deg -> uphill lean 75 -> 42 deg with +-7 deg bounce (recSd ~5 deg > 3.5) & 3.2 rad/s gyro (< 4.5)
        // 36..48 s: recover 78 deg & confirm zero 21 s phantom bursts
        for (t in 0L..48_000L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 1.38 * sec
            val basePitch = when {
                t < 8_000L -> 80.0
                t < 15_000L -> 55.0
                t < 20_000L -> 68.0
                t < 25_000L -> 48.0
                t < 31_000L -> 75.0
                t < 37_000L -> 42.0
                else -> 78.0
            }
            val pitchAmp = if (t in 31_000L..37_000L) 7.0 else 5.0
            val q = quaternionFromEulerXDeg(basePitch + pitchAmp * sin(phase))
            clf.ingestRotationVector(q, t)
            clf.ingestGyro(0.92 * sin(phase), 3.2, t)
            ingestWorldVerticalAccel(clf, q, 9.81 + 3.8 * sin(2.0 * PI * 2.75 * sec), t)
            if (t % 200L == 0L) clf.ingestBarometerAltitude(450.0 + 0.30 * sin(PI * sec), t)
            if (t - lastStepMs >= 364L) {
                clf.ingestStepEvent(t)
                lastStepMs = t
            }
            if (clf.isGlanceActive(t)) falseGlances++
            if (t % 1_000L == 0L) {
                clf.ingestGnssSpeed(2.8, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                val mode = clf.classify(t)
                if (mode == PhoneCarriageMode.RUN_HANDHELD) handheldSeconds++
            }
        }
        assertEquals("Waist-belt tilt drift & uphill lean must trigger 0 false glances", 0, falseGlances)
        assertEquals("lastGlanceEventMs must remain Long.MIN_VALUE after waist-belt drift", Long.MIN_VALUE, clf.lastGlanceEventMsForTest())
        assertEquals("Waist-belt tilt drift must emit 0 s of phantom RUN_HANDHELD", 0, handheldSeconds)
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, clf.currentMode)

        // Gate 3 Watchpoint 2: Pre-glance negative timestamps (-5000..-100 & Long.MIN_VALUE) and
        // post-glance backward timestamps (< lastGlanceEventMs) must never corrupt lastGlanceEventMs.
        val guardClf = PhoneCarriageClassifier()
        for (t in -5_000L..-100L step 20L) {
            val pitch = if (t < -1_500L) 75.0 else 20.0
            guardClf.ingestRotationVector(quaternionFromEulerXDeg(pitch), t)
            guardClf.ingestGyro(0.5, 6.0, t)
        }
        guardClf.ingestRotationVector(quaternionFromEulerXDeg(20.0), Long.MIN_VALUE)
        assertEquals("Pre-glance negative/Long.MIN_VALUE timestamps must be ignored", Long.MIN_VALUE, guardClf.lastGlanceEventMsForTest())
        assertFalse("Pre-glance negative timestamp must not activate isGlanceActive", guardClf.isGlanceActive(-100L))

        // Establish valid positive glance, then inject post-glance backward timestamp (< recorded)
        guardClf.reset()
        for (t in 0L..4_500L step 20L) {
            val pitch = if (t < 3_200L) 75.0 else 20.0
            guardClf.ingestRotationVector(quaternionFromEulerXDeg(pitch), t)
            guardClf.ingestGyro(0.5, if (t in 3_100L..3_600L) 5.5 else 0.5, t)
        }
        val recorded = guardClf.lastGlanceEventMsForTest()
        assertTrue("Valid positive glance must set lastGlanceEventMs >= 3_200", recorded >= 3_200L)
        guardClf.ingestGyro(0.5, 6.5, recorded - 500L)
        guardClf.ingestRotationVector(quaternionFromEulerXDeg(15.0), recorded - 500L)
        assertEquals("Post-glance backward timestamp must not overwrite lastGlanceEventMs", recorded, guardClf.lastGlanceEventMsForTest())
        guardClf.reset()
        assertEquals("reset() must clear lastGlanceEventMs", Long.MIN_VALUE, guardClf.lastGlanceEventMsForTest())
    }

    // REQ-FIL-052.1 / REQ-FIL-052.2 / REQ-FIL-073.2 / TST-FIL-052.2: Genuine screen glances preserved via BOTH
    // Path A (dynamic wrist-rotation gyro burst >= 4.5 rad/s at <= 45 deg even with recSd > 3.5 deg)
    // and Path B (settled flat viewing hold <= 36 deg, recSd <= 3.5 deg on gyro-equipped & gyro-free phones):
    // 0 ms fast-glance preserved on RUN_BICEP_ARM -> RUN_HANDHELD, while RUN_WAIST_HIP requires Option 4A extraction corroboration.
    @Test
    fun testGenuineWristGlances_gyroBurstAndSettledHoldPathsPreserved_tstFil052_2() {
        // 1. Path A on RUN_BICEP_ARM: Dynamic wrist glance 75 -> 40 deg +- 8 deg bounce (recIncl ~40 > 36, recSd ~5.6 > 3.5)
        //    with deliberate 5.2 rad/s wrist-rotation gyro burst -> fires & switches RUN_HANDHELD in 0 ms.
        val dynClf = PhoneCarriageClassifier()
        dynClf.setSportContext(SportContextHint.RUNNING)
        dynClf.setStepDetectorRegistered(true)
        var stepMs = -400L
        for (t in 0L..5_500L step 20L) {
            val sec = t / 1000.0
            val halfP = 2.0 * PI * 1.4 * sec
            val fullP = 2.0 * PI * 2.8 * sec
            val q = quaternionFromEulerXDeg(75.0 + 18.0 * sin(halfP))
            dynClf.ingestRotationVector(q, t)
            dynClf.ingestGyro(0.38 * sin(halfP), 2.4, t)
            ingestWorldVerticalAccel(dynClf, q, 9.81 + 2.45 * sin(halfP) + 8.0 * sin(fullP), t)
            if (t % 200L == 0L) dynClf.ingestBarometerAltitude(450.0 + 0.16 * sin(PI * sec), t)
            if (t - stepMs >= 365L) { dynClf.ingestStepEvent(t); stepMs = t }
            if (t % 500L == 0L) {
                dynClf.ingestGnssSpeed(2.9, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                dynClf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.RUN_BICEP_ARM, dynClf.currentMode)
        for (t in 5_520L..6_800L step 20L) {
            val sec = t / 1000.0
            dynClf.ingestRotationVector(quaternionFromEulerXDeg(40.0 + 8.0 * sin(2.0 * PI * 1.4 * sec)), t)
            val rawGyro = if (t in 5_520L..5_900L) 5.2 else 2.2
            dynClf.ingestGyro(1.45 * sin(2.0 * PI * 1.4 * sec), rawGyro, t)
            if (t % 200L == 0L) dynClf.ingestBarometerAltitude(450.0 + 0.16 * sin(PI * sec), t)
            if (t - stepMs >= 365L) { dynClf.ingestStepEvent(t); stepMs = t }
            if (t % 200L == 0L) {
                dynClf.ingestGnssSpeed(2.9, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                dynClf.classify(t)
            }
        }
        assertTrue("Path A dynamic wrist-rotation glance (<= 45 deg, gyro >= 4.5) must fire", dynClf.lastGlanceEventMsForTest() >= 5_520L)
        assertEquals("Path A dynamic wrist glance from RUN_BICEP_ARM must switch to RUN_HANDHELD immediately", PhoneCarriageMode.RUN_HANDHELD, dynClf.currentMode)

        // 2. Path B on RUN_BICEP_ARM: Settled flat viewing hold (65 -> 30 deg, recSd <= 2 deg) works on BOTH gyro-equipped & gyro-free phones (0 ms)
        for (withGyro in listOf(true, false)) {
            val calmClf = PhoneCarriageClassifier()
            calmClf.setSportContext(SportContextHint.RUNNING)
            calmClf.setStepDetectorRegistered(true)
            var cStepMs = -400L
            for (t in 0L..5_500L step 20L) {
                val sec = t / 1000.0
                val halfP = 2.0 * PI * 1.4 * sec
                val fullP = 2.0 * PI * 2.8 * sec
                val q = quaternionFromEulerXDeg(75.0 + 23.0 * sin(halfP))
                calmClf.ingestRotationVector(q, t)
                if (withGyro) calmClf.ingestGyro(0.38 * sin(halfP), 2.2, t)
                ingestWorldVerticalAccel(calmClf, q, 9.81 + 2.45 * sin(halfP) + 8.0 * sin(fullP), t)
                if (t % 200L == 0L) calmClf.ingestBarometerAltitude(450.0 + 0.16 * sin(PI * sec), t)
                if (t - cStepMs >= 365L) { calmClf.ingestStepEvent(t); cStepMs = t }
                if (t % 500L == 0L) {
                    calmClf.ingestGnssSpeed(2.9, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                    calmClf.classify(t)
                }
            }
            assertEquals(PhoneCarriageMode.RUN_BICEP_ARM, calmClf.currentMode)
            for (t in 5_520L..7_000L step 20L) {
                val sec = t / 1000.0
                calmClf.ingestRotationVector(quaternionFromEulerXDeg(30.0), t)
                if (withGyro) calmClf.ingestGyro(1.45 * sin(2.0 * PI * 1.4 * sec), 1.0, t)
                if (t % 200L == 0L) calmClf.ingestBarometerAltitude(450.0 + 0.16 * sin(PI * sec), t)
                if (t - cStepMs >= 365L) { calmClf.ingestStepEvent(t); cStepMs = t }
                if (t % 250L == 0L) {
                    calmClf.ingestGnssSpeed(2.9, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                    calmClf.classify(t)
                }
            }
            assertTrue("Path B settled flat viewing hold (withGyro=$withGyro) must fire glance", calmClf.isGlanceActive(7_000L))
            assertEquals(
                "Path B settled flat viewing hold (withGyro=$withGyro) from RUN_BICEP_ARM must switch to RUN_HANDHELD immediately",
                PhoneCarriageMode.RUN_HANDHELD,
                calmClf.currentMode
            )
        }

        // 3. Corroborated extraction from RUN_WAIST_HIP (handling + Path B settled hold -> RUN_HANDHELD in dismountHysteresisMs)
        val waistExtractClf = PhoneCarriageClassifier()
        waistExtractClf.setSportContext(SportContextHint.RUNNING)
        waistExtractClf.setStepDetectorRegistered(true)
        var wStepMs = -400L
        for (t in 0L..5_500L step 20L) {
            val sec = t / 1000.0
            waistExtractClf.ingestRotationVector(quaternionFromEulerXDeg(76.0 + 5.0 * sin(2.0 * PI * 1.4 * sec)), t)
            waistExtractClf.ingestGyro(0.65 * sin(2.0 * PI * 1.4 * sec), 1.5, t)
            if (t % 200L == 0L) waistExtractClf.ingestBarometerAltitude(450.0 + 0.30 * sin(PI * sec), t)
            if (t - wStepMs >= 365L) { waistExtractClf.ingestStepEvent(t); wStepMs = t }
            if (t % 500L == 0L) {
                waistExtractClf.ingestGnssSpeed(2.9, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                waistExtractClf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, waistExtractClf.currentMode)
        for (t in 5_520L..9_250L step 20L) {
            val sec = t / 1000.0
            waistExtractClf.ingestRotationVector(quaternionFromEulerXDeg(26.0), t)
            val rawG = if (t in 5_520L..6_000L) 6.0 else 1.1
            waistExtractClf.ingestGyro(0.95 * sin(2.0 * PI * 1.4 * sec), rawG, t)
            if (t % 200L == 0L) waistExtractClf.ingestBarometerAltitude(450.0 + 0.12 * sin(PI * sec), t)
            if (t - wStepMs >= 365L) { waistExtractClf.ingestStepEvent(t); wStepMs = t }
            if (t % 250L == 0L) {
                waistExtractClf.ingestGnssSpeed(2.9, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                waistExtractClf.classify(t)
            }
        }
        assertTrue("Corroborated extraction from RUN_WAIST_HIP must still fire glance", waistExtractClf.lastGlanceEventMsForTest() >= 5_520L)
        assertEquals(
            "Corroborated extraction (handling + glance) from RUN_WAIST_HIP must switch to RUN_HANDHELD cleanly",
            PhoneCarriageMode.RUN_HANDHELD,
            waistExtractClf.currentMode
        )
    }

    // REQ-FIL-053.1 / REQ-FIL-053.2 / TST-FIL-053.1: Active walks (zero-step & slow doorway steps < 1.15 Hz,
    // UNKNOWN & RUNNING sport hints) entering indoor multipath (> 20 m, 0, < 0, NaN, +Inf) hold WALKING_TRANSITION,
    // clear stale gnssSpeedSamples so < 2 s trusted 1.5-1.65 m/s walk resumption does not blend 2.98 m/s, and
    // transition cleanly to STATIONARY once quietImu holds.
    @Test
    fun testIndoorUntrustedGnssSpeedSpikes_excludedFromSpeedBufferAndHoldWalking_tstFil053_1() {
        val untrustedSpikes = listOf(
            2.18 to 29.1,
            3.66 to 39.8,
            4.31 to 65.3,
            4.45 to 55.1,
            4.20 to 0.0,
            4.10 to -1.0,
            4.50 to Double.NaN,
            4.60 to Double.POSITIVE_INFINITY
        )

        // (a) Zero-step active walk (both UNKNOWN & RUNNING) preceded by 19.9 m 2.98 m/s fix -> untrusted indoor spikes -> stop
        for (hint in listOf(SportContextHint.UNKNOWN, SportContextHint.RUNNING)) {
            val clf = PhoneCarriageClassifier()
            clf.setSportContext(hint)
            for (t in 0L..6_000L step 20L) {
                val sec = t / 1000.0
                val phase = 2.0 * PI * 0.90 * sec
                clf.ingestRotationVector(quaternionFromEulerXDeg(72.0 + 12.0 * sin(phase)), t)
                clf.ingestGyro(0.70 * sin(phase), 1.30, t)
                clf.ingestAccelerometer(0.2, 0.2, 9.81 + 0.35 * sin(phase), t)
                if (t % 200L == 0L) clf.ingestBarometerAltitude(450.0 + 0.45 * sin(PI * sec), t)
                if (t % 1_000L == 0L) {
                    val (spd, acc) = when (t) {
                        5_000L -> 2.07 to 17.3
                        6_000L -> 2.98 to 19.9
                        else -> 1.10 to 12.0
                    }
                    clf.ingestGnssSpeed(spd, bearingDeg = 90.0, accuracyMeters = acc, timestampMs = t)
                    clf.classify(t)
                }
            }
            assertEquals("Baseline must be WALKING_TRANSITION for hint=$hint", PhoneCarriageMode.WALKING_TRANSITION, clf.currentMode)

            for ((idx, pair) in untrustedSpikes.withIndex()) {
                val endT = 7_000L + idx * 1_000L
                val startT = endT - 980L
                for (t in startT..endT step 20L) {
                    val sec = t / 1000.0
                    val phase = 2.0 * PI * 0.90 * sec
                    clf.ingestRotationVector(quaternionFromEulerXDeg(76.0 + 15.0 * sin(phase)), t)
                    clf.ingestGyro(0.75 * sin(phase), 1.35, t)
                    clf.ingestAccelerometer(0.2, 0.2, 9.81 + 0.35 * sin(phase), t)
                    if (t % 200L == 0L) clf.ingestBarometerAltitude(450.0 + 0.45 * sin(PI * sec), t)
                }
                clf.ingestGnssSpeed(pair.first, bearingDeg = 90.0, accuracyMeters = pair.second, timestampMs = endT)
                val mode = clf.classify(endT)
                assertEquals(
                    "Untrusted multipath (spd=${pair.first}, acc=${pair.second}, hint=$hint) must hold WALKING_TRANSITION",
                    PhoneCarriageMode.WALKING_TRANSITION,
                    mode
                )
            }

            // Once stopped indoors (quietImu = true), transitions cleanly to STATIONARY
            val stopStart = 7_000L + untrustedSpikes.size * 1_000L
            for (t in stopStart..(stopStart + 9_000L) step 20L) {
                clf.ingestRotationVector(quaternionFromEulerXDeg(80.0), t)
                clf.ingestGyro(0.01, 0.02, t)
                if (t % 1_000L == 0L) {
                    clf.ingestGnssSpeed(4.0, bearingDeg = 90.0, accuracyMeters = 45.0, timestampMs = t)
                    clf.classify(t)
                }
            }
            assertEquals("Stopped indoor walk must settle to STATIONARY for hint=$hint", PhoneCarriageMode.STATIONARY, clf.currentMode)
        }

        // (b) Active TYPE_STEP_DETECTOR slow doorway steps (~0.80 Hz < 1.15 Hz) under acc = 39.8 m (UNKNOWN & RUNNING)
        for (hint in listOf(SportContextHint.UNKNOWN, SportContextHint.RUNNING)) {
            val stepClf = PhoneCarriageClassifier()
            stepClf.setSportContext(hint)
            stepClf.setStepDetectorRegistered(true)
            var lastStepMs = -1_000L
            for (t in 0L..5_000L step 20L) {
                val sec = t / 1000.0
                val phase = 2.0 * PI * 0.90 * sec
                stepClf.ingestRotationVector(quaternionFromEulerXDeg(72.0 + 12.0 * sin(phase)), t)
                stepClf.ingestGyro(0.65 * sin(phase), 1.25, t)
                if (t % 200L == 0L) stepClf.ingestBarometerAltitude(450.0 + 0.45 * sin(PI * sec), t)
                if (t - lastStepMs >= 580L) { stepClf.ingestStepEvent(t); lastStepMs = t }
                if (t % 1_000L == 0L) {
                    stepClf.ingestGnssSpeed(1.25, bearingDeg = 90.0, accuracyMeters = 5.0, timestampMs = t)
                    stepClf.classify(t)
                }
            }
            assertEquals(PhoneCarriageMode.WALKING_TRANSITION, stepClf.currentMode)

            // Slow indoor doorway steps at 0.80 Hz (every 1_250 ms) while untrusted acc=39.8 m arrives for 6 s
            for (t in 5_020L..12_000L step 20L) {
                val sec = t / 1000.0
                val phase = 2.0 * PI * 1.10 * sec
                stepClf.ingestRotationVector(quaternionFromEulerXDeg(65.0 + 16.0 * sin(phase)), t)
                stepClf.ingestGyro(0.72 * sin(phase), 1.35, t)
                if (t % 200L == 0L) stepClf.ingestBarometerAltitude(450.0 + 0.45 * sin(PI * sec), t)
                if (t - lastStepMs >= 1_250L) { stepClf.ingestStepEvent(t); lastStepMs = t }
                if (t % 1_000L == 0L) {
                    stepClf.ingestGnssSpeed(3.95, bearingDeg = 90.0, accuracyMeters = 39.8, timestampMs = t)
                    val mode = stepClf.classify(t)
                    assertEquals(
                        "Slow doorway steps (~0.80 Hz < 1.15 Hz) under acc=39.8 m (hint=$hint) must hold WALKING_TRANSITION at t=$t",
                        PhoneCarriageMode.WALKING_TRANSITION,
                        mode
                    )
                }
            }
        }

        // (c) < 2 s post-multipath trusted walk resumption (1.55-1.65 m/s) after 19.9 m 2.98 m/s + 29.1 m blip
        //     must NOT blend stale 2.98 m/s with 1.65 m/s into BIKE_FRONT_POCKET (proving gnssSpeedSamples.clear()).
        val resumeClf = PhoneCarriageClassifier()
        resumeClf.setSportContext(SportContextHint.UNKNOWN)
        for (t in 0L..6_000L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 1.15 * sec
            resumeClf.ingestRotationVector(quaternionFromEulerXDeg(62.0 + 18.0 * sin(phase)), t)
            resumeClf.ingestGyro(0.75 * sin(phase), 1.30, t)
            resumeClf.ingestAccelerometer(0.2, 0.2, 9.81 + 0.30 * sin(phase), t)
            if (t % 200L == 0L) resumeClf.ingestBarometerAltitude(450.0 + 0.45 * sin(PI * sec), t)
            if (t % 1_000L == 0L) {
                val (spd, acc) = if (t == 6_000L) 2.98 to 19.9 else 1.20 to 8.0
                resumeClf.ingestGnssSpeed(spd, bearingDeg = 90.0, accuracyMeters = acc, timestampMs = t)
                resumeClf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.WALKING_TRANSITION, resumeClf.currentMode)
        // Single untrusted multipath blip at t=6_500 ms clears stale 2.98 m/s from gnssSpeedSamples
        for (t in 6_020L..6_500L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 1.15 * sec
            resumeClf.ingestRotationVector(quaternionFromEulerXDeg(62.0 + 18.0 * sin(phase)), t)
            resumeClf.ingestGyro(0.75 * sin(phase), 1.30, t)
            resumeClf.ingestAccelerometer(0.2, 0.2, 9.81 + 0.30 * sin(phase), t)
        }
        resumeClf.ingestGnssSpeed(3.80, bearingDeg = 90.0, accuracyMeters = 29.1, timestampMs = 6_500L)
        assertEquals(PhoneCarriageMode.WALKING_TRANSITION, resumeClf.classify(6_500L))
        // Immediately resume trusted 1.65 m/s walking within < 1.2 s (7_200..9_500 ms): without clear(),
        // mean(2.98, 1.65) = 2.315 >= 2.0 + hasRecentHighSpeedSample(2.98) would flip to BIKE_FRONT_POCKET!
        for (t in 6_520L..9_500L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 1.15 * sec
            resumeClf.ingestRotationVector(quaternionFromEulerXDeg(62.0 + 18.0 * sin(phase)), t)
            resumeClf.ingestGyro(0.75 * sin(phase), 1.30, t)
            resumeClf.ingestAccelerometer(0.2, 0.2, 9.81 + 0.30 * sin(phase), t)
            if (t % 200L == 0L) resumeClf.ingestBarometerAltitude(450.0 + 0.45 * sin(PI * sec), t)
            if (t in listOf(7_200L, 8_000L, 8_800L, 9_500L)) {
                resumeClf.ingestGnssSpeed(1.65, bearingDeg = 90.0, accuracyMeters = 5.0, timestampMs = t)
                assertEquals(
                    "Post-blip trusted 1.65 m/s walk must stay WALKING_TRANSITION without stale 2.98 m/s blending at t=$t",
                    PhoneCarriageMode.WALKING_TRANSITION,
                    resumeClf.classify(t)
                )
            }
        }

        // (d) Interleaved untrusted blip must preserve prior trusted walking baseline (< 1.8 m/s)
        //     so a subsequent cold-start 2.26 m/s spike (2026-11-23_171814) averages < 2.0 m/s -> WALKING_TRANSITION.
        val coldStartClf = PhoneCarriageClassifier()
        coldStartClf.setSportContext(SportContextHint.UNKNOWN)
        for (t in 0L..2_700L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 1.15 * sec
            coldStartClf.ingestRotationVector(quaternionFromEulerXDeg(62.0 + 18.0 * sin(phase)), t)
            coldStartClf.ingestGyro(0.75 * sin(phase), 1.30, t)
            coldStartClf.ingestAccelerometer(0.2, 0.2, 9.81 + 0.30 * sin(phase), t)
            if (t % 200L == 0L) coldStartClf.ingestBarometerAltitude(450.0 + 0.45 * sin(PI * sec), t)
            when (t) {
                700L -> coldStartClf.ingestGnssSpeed(1.14, bearingDeg = 90.0, accuracyMeters = 42.35, timestampMs = t)
                1_700L -> {
                    coldStartClf.ingestGnssSpeed(1.64, bearingDeg = 90.0, accuracyMeters = 15.31, timestampMs = t)
                    coldStartClf.ingestGnssSpeed(1.62, bearingDeg = 90.0, accuracyMeters = 31.39, timestampMs = t)
                }
                2_700L -> {
                    coldStartClf.ingestGnssSpeed(2.26, bearingDeg = 90.0, accuracyMeters = 11.22, timestampMs = t)
                    assertEquals(
                        "Cold-start 2.26 m/s after preserved 1.64 m/s walking baseline must classify WALKING_TRANSITION",
                        PhoneCarriageMode.WALKING_TRANSITION,
                        coldStartClf.classify(t)
                    )
                }
            }
        }
    }

    // REQ-FIL-053.1 / REQ-FIL-053.2 / TST-FIL-053.2: Untrusted-GNSS UNKNOWN gap resets candidateSinceMs,
    // BIKE_FRONT_POCKET holds across 6 s acc=35 m canopy, active wheel bypasses acc=45 m GNSS,
    // accuracyMeters=null stays trusted, and lagged older untrusted fix is ignored without clearing buffer.
    @Test
    fun testUntrustedGnssUnknownGap_resetsCandidateDwellAndPreservesCanopyWheelAndNullAccuracy_tstFil053_2() {
        // 1. UNKNOWN gap resets candidateSinceMs so stale pre-gap candidate cannot instant-commit after gap
        val dwellClf = PhoneCarriageClassifier()
        dwellClf.setSportContext(SportContextHint.UNKNOWN)
        for (t in 0L..5_000L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 0.90 * sec
            dwellClf.ingestRotationVector(quaternionFromEulerXDeg(72.0 + 10.0 * sin(phase)), t)
            dwellClf.ingestGyro(0.55 * sin(phase), 1.0, t)
            dwellClf.ingestAccelerometer(0.2, 0.2, 9.81 + 0.30 * sin(phase), t)
            if (t % 1_000L == 0L) {
                dwellClf.ingestGnssSpeed(1.2, bearingDeg = 90.0, accuracyMeters = 5.0, timestampMs = t)
                dwellClf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.WALKING_TRANSITION, dwellClf.currentMode)
        // Partial dwell: 1.0 s of trusted 4.2 m/s seeds candidateMode = BIKE_FRONT_POCKET at t = 6_000..7_000
        for (t in 5_020L..7_000L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 1.30 * sec
            dwellClf.ingestRotationVector(quaternionFromEulerXDeg(60.0 + 20.0 * sin(phase)), t)
            dwellClf.ingestGyro(0.75 * sin(phase), 1.30, t)
            dwellClf.ingestAccelerometer(0.2, 0.2, 9.81 + 0.30 * sin(phase), t)
            if (t % 200L == 0L) dwellClf.ingestBarometerAltitude(450.0 + 0.50 * sin(PI * sec), t)
            if (t == 6_000L || t == 7_000L) {
                dwellClf.ingestGnssSpeed(4.2, bearingDeg = 90.0, accuracyMeters = 5.0, timestampMs = t)
                dwellClf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.WALKING_TRANSITION, dwellClf.currentMode)
        // 2.0 s untrusted-GNSS UNKNOWN gap resets candidateSinceMs
        for (t in 7_020L..9_000L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 1.30 * sec
            dwellClf.ingestRotationVector(quaternionFromEulerXDeg(60.0 + 20.0 * sin(phase)), t)
            dwellClf.ingestGyro(0.75 * sin(phase), 1.30, t)
            dwellClf.ingestAccelerometer(0.2, 0.2, 9.81 + 0.30 * sin(phase), t)
            if (t == 8_000L || t == 9_000L) {
                dwellClf.ingestGnssSpeed(4.5, bearingDeg = 90.0, accuracyMeters = 35.0, timestampMs = t)
                assertEquals(PhoneCarriageMode.WALKING_TRANSITION, dwellClf.classify(t))
            }
        }
        // Single post-gap trusted fix at t = 10_000 MUST NOT instant-commit (requires fresh 2.0 s dwell)
        for (t in 9_020L..10_000L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 1.30 * sec
            dwellClf.ingestRotationVector(quaternionFromEulerXDeg(60.0 + 20.0 * sin(phase)), t)
            dwellClf.ingestGyro(0.75 * sin(phase), 1.30, t)
            dwellClf.ingestAccelerometer(0.2, 0.2, 9.81 + 0.30 * sin(phase), t)
            if (t % 200L == 0L) dwellClf.ingestBarometerAltitude(450.0 + 0.50 * sin(PI * sec), t)
        }
        dwellClf.ingestGnssSpeed(4.5, bearingDeg = 90.0, accuracyMeters = 5.0, timestampMs = 10_000L)
        assertEquals("UNKNOWN gap must reset candidateSinceMs so single post-gap fix cannot instant-commit", PhoneCarriageMode.WALKING_TRANSITION, dwellClf.classify(10_000L))
        // Fresh 2.0 s dwell (10_000 -> 12_000 ms) commits cleanly
        for (t in 10_020L..12_000L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 1.30 * sec
            dwellClf.ingestRotationVector(quaternionFromEulerXDeg(60.0 + 20.0 * sin(phase)), t)
            dwellClf.ingestGyro(0.75 * sin(phase), 1.30, t)
            dwellClf.ingestAccelerometer(0.2, 0.2, 9.81 + 0.30 * sin(phase), t)
            if (t % 200L == 0L) dwellClf.ingestBarometerAltitude(450.0 + 0.50 * sin(PI * sec), t)
            if (t == 11_000L || t == 12_000L) {
                dwellClf.ingestGnssSpeed(4.5, bearingDeg = 90.0, accuracyMeters = 5.0, timestampMs = t)
                dwellClf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, dwellClf.currentMode)

        // 2. BIKE_FRONT_POCKET holds across 6 s acc=35 m canopy (non-quiet pedaling IMU)
        for (t in 12_020L..18_000L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 1.30 * sec
            dwellClf.ingestRotationVector(quaternionFromEulerXDeg(60.0 + 20.0 * sin(phase)), t)
            dwellClf.ingestGyro(0.75 * sin(phase), 1.30, t)
            dwellClf.ingestAccelerometer(0.2, 0.2, 9.81 + 0.30 * sin(phase), t)
            if (t % 1_000L == 0L) {
                dwellClf.ingestGnssSpeed(6.0, bearingDeg = 90.0, accuracyMeters = 35.0, timestampMs = t)
                assertEquals("BIKE_FRONT_POCKET must hold across 6 s canopy at t=$t", PhoneCarriageMode.BIKE_FRONT_POCKET, dwellClf.classify(t))
            }
        }

        // 3. Active wheel speed (4.5 m/s) bypasses acc=45 m GNSS
        val wheelClf = PhoneCarriageClassifier()
        wheelClf.setSportContext(SportContextHint.CYCLING)
        for (t in 0L..5_000L step 20L) {
            wheelClf.ingestRotationVector(quaternionFromEulerXDeg(18.0), t)
            wheelClf.ingestGyro(0.02, 0.03, t)
            if (t % 1_000L == 0L) {
                wheelClf.ingestWheelSpeed(4.5, t)
                wheelClf.ingestGnssSpeed(0.5, bearingDeg = 90.0, accuracyMeters = 45.0, timestampMs = t)
                wheelClf.classify(t)
            }
        }
        assertEquals("Active wheel speed must bypass untrusted acc=45 m GNSS", PhoneCarriageMode.BIKE_HANDLEBAR, wheelClf.currentMode)

        // 4. accuracyMeters = null (triggerDecayTick 0.0 m/s) remains trusted & lagged older untrusted fix ignored
        val decayClf = PhoneCarriageClassifier()
        for (t in 0L..4_000L step 20L) {
            decayClf.ingestRotationVector(quaternionFromEulerXDeg(75.0), t)
            decayClf.ingestGyro(0.01, 0.02, t)
            if (t % 1_000L == 0L) {
                decayClf.ingestGnssSpeed(5.0, bearingDeg = 90.0, accuracyMeters = 5.0, timestampMs = t)
                decayClf.classify(t)
            }
        }
        // Lagged older untrusted fix (t=2_000 < 4_000) must NOT clear trusted buffer or overwrite state
        decayClf.ingestGnssSpeed(5.0, bearingDeg = 90.0, accuracyMeters = 50.0, timestampMs = 2_000L)
        assertTrue("Lagged older untrusted fix must leave trusted cycling mode intact", decayClf.classify(4_000L).isCyclingMode())
        // Now triggerDecayTick (speed=0.0, accuracyMeters=null) transitions to STATIONARY
        for (t in 4_020L..7_000L step 20L) {
            decayClf.ingestRotationVector(quaternionFromEulerXDeg(75.0), t)
            decayClf.ingestGyro(0.01, 0.02, t)
            if (t % 1_000L == 0L) {
                decayClf.ingestGnssSpeed(0.0, bearingDeg = null, accuracyMeters = null, timestampMs = t)
                decayClf.classify(t)
            }
        }
        assertEquals("accuracyMeters=null 0.0 m/s decay tick must remain trusted and commit STATIONARY", PhoneCarriageMode.STATIONARY, decayClf.currentMode)
    }

    private data class BikeMountEnvelope(
        val name: String,
        val basePitchDeg: Double,
        val pitchAmpDeg: Double,
        val yawAmpRadPerSec: Double,
        val baroAmpM: Double
    )

    private fun assertFlatHandlebarLegSuppressesCadence(leg: BikeMountEnvelope) {
        val clf = PhoneCarriageClassifier()
        clf.setSportContext(SportContextHint.CYCLING)
        val emittedCadence = mutableListOf<Double?>()
        val cadenceEst = SmartphoneImuCadenceEstimator(onCadence = { emittedCadence.add(it) })
        var postWarmupTicks = 0
        var handlebarTicks = 0
        var jerseyTicks = 0

        for (t in 0L..20_000L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * 1.0 * sec
            clf.ingestRotationVector(quaternionFromEulerXDeg(leg.basePitchDeg + leg.pitchAmpDeg * sin(phase)), t)
            val yawRate = leg.yawAmpRadPerSec * sin(phase)
            clf.ingestGyro(yawRate, kotlin.math.abs(yawRate), t)
            if (t % 200L == 0L) {
                clf.ingestBarometerAltitude(440.0 + leg.baroAmpM * sin(PI * sec), t)
            }
            if (t % 1_000L == 0L) {
                clf.ingestGnssSpeed(6.2, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                val mode = clf.classify(t)
                if (t >= 3_000L) postWarmupTicks++
                if (t >= 3_000L && mode == PhoneCarriageMode.BIKE_HANDLEBAR) handlebarTicks++
                if (t >= 3_000L && mode == PhoneCarriageMode.BIKE_JERSEY_BACK) jerseyTicks++
            }
            cadenceEst.onGyroSample(
                gxRadPerSec = 0.25 * sin(phase) + 0.15 * sin(2.0 * PI * 12.0 * sec),
                gyRadPerSec = 0.18 * cos(phase),
                gzRadPerSec = yawRate,
                timestampMs = t,
                mode = clf.currentMode,
                sportContext = SportContextHint.CYCLING
            )
        }

        val hbPct = 100.0 * handlebarTicks / postWarmupTicks.coerceAtLeast(1)
        assertEquals("Flat handlebar ${leg.name} must emit 0 BIKE_JERSEY_BACK ticks", 0, jerseyTicks)
        assertTrue("Flat handlebar ${leg.name} must classify > 95% BIKE_HANDLEBAR (was $hbPct%)", hbPct > 95.0)
        assertEquals(PhoneCarriageMode.BIKE_HANDLEBAR, clf.currentMode)
        assertTrue(
            "Flat handlebar ${leg.name} must emit 0 non-null phantom cadence samples (got $emittedCadence)",
            emittedCadence.all { it == null }
        )
        assertEquals(null, cadenceEst.latestCadence)
    }

    // REQ-FIL-056.1 / REQ-FIL-056.2 / TST-FIL-056.1: Flat handlebar mount matching Zum Baecker #63
    // outbound & return envelopes reliably classifies BIKE_HANDLEBAR (> 95%, 0% BIKE_JERSEY_BACK)
    // and suppresses phantom cadence in SmartphoneImuCadenceEstimator.
    @Test
    fun testFlatHandlebarZumBaecker63Envelope_classifiesHandlebarAndSuppressesPhantomCadence_tstFil056_1() {
        // Sine amplitude A yields RMS = A / sqrt(2); baro 1-Hz step RMS ~ 0.974 * baroAmpM
        val legs = listOf(
            BikeMountEnvelope("outbound_3.4deg", 3.4, 4.0, 0.31, 0.21),
            BikeMountEnvelope("return_3.6deg", 3.6, 4.9, 0.39, 0.23),
            BikeMountEnvelope("rough_4.4deg", 4.4, 5.3, 0.39, 0.25)
        )
        for (leg in legs) {
            assertFlatHandlebarLegSuppressesCadence(leg)
        }
    }

    private fun assertCyclingMountClassifies(
        env: BikeMountEnvelope,
        oscFreqHz: Double,
        speedMps: Double,
        expected: PhoneCarriageMode,
        label: String
    ) {
        val clf = PhoneCarriageClassifier()
        clf.setSportContext(SportContextHint.CYCLING)
        val mode = feedWindow50Hz(
            clf, 0L, 6_000L, basePitchDeg = env.basePitchDeg, pitchAmpDeg = env.pitchAmpDeg,
            oscFreqHz = oscFreqHz, yawAmpRadPerSec = env.yawAmpRadPerSec, baroAmpM = env.baroAmpM, speedMps = speedMps
        )
        assertEquals(label, expected, mode)
    }

    // REQ-FIL-056.1 / REQ-FIL-056.2 / TST-FIL-056.2: Angled stem (20 deg), flat corner/wind gust,
    // upright BIKE_JERSEY_BACK (35-65 deg), and BIKE_FRONT_POCKET (50-55 deg, high baro) separation matrix.
    @Test
    fun testCyclingMountSeparation_angledStemJerseyBackFrontPocketAndFlatGust_tstFil056_2() {
        // 1. Angled stem/out-front mount (inc = 20 deg, swingSd ~ 2.0 deg, yawResRms ~ 0.18, baroStepRms ~ 0.22)
        assertCyclingMountClassifies(
            BikeMountEnvelope("stem_20", 20.0, 2.8, 0.25, 0.17),
            oscFreqHz = 1.0,
            speedMps = 7.0,
            expected = PhoneCarriageMode.BIKE_HANDLEBAR,
            label = "Angled 20 deg stem mount must classify BIKE_HANDLEBAR"
        )

        // 2. Flat handlebar corner/wind gust (inc = 5 deg, swingSd ~ 4.5 deg, yawResRms ~ 0.40, baroStepRms ~ 0.50)
        assertCyclingMountClassifies(
            BikeMountEnvelope("flat_gust", 5.0, 6.3, 0.56, 0.39),
            oscFreqHz = 1.0,
            speedMps = 6.5,
            expected = PhoneCarriageMode.BIKE_HANDLEBAR,
            label = "Flat handlebar turn/wind gust must stay BIKE_HANDLEBAR"
        )

        // 3. True upright/leaning BIKE_JERSEY_BACK (inc = 35..65 deg, sd = 3.0..6.5 deg, yaw = 0.15..0.25)
        val jerseyEnvelopes = listOf(
            BikeMountEnvelope("jb_35", 35.0, 4.2, 0.21, 0.19),
            BikeMountEnvelope("jb_45", 45.0, 5.0, 0.22, 0.20),
            BikeMountEnvelope("jb_65", 65.0, 9.0, 0.35, 0.24)
        )
        for (env in jerseyEnvelopes) {
            assertCyclingMountClassifies(
                env,
                oscFreqHz = 1.1,
                speedMps = 7.0,
                expected = PhoneCarriageMode.BIKE_JERSEY_BACK,
                label = "True BIKE_JERSEY_BACK at inc=${env.basePitchDeg} deg must classify BIKE_JERSEY_BACK"
            )
        }

        // 4. True BIKE_FRONT_POCKET (inc = 50-55 deg, thigh swingSd >= 11 deg & 3D gyro >= 1.5 rad/s, baro = 0.9-2.5 m/s)
        val pocketEnvelopes = listOf(
            BikeMountEnvelope("fp_50", 50.0, 16.0, 0.52, 0.90),
            BikeMountEnvelope("fp_55", 55.0, 14.5, 0.72, 1.90)
        )
        for (env in pocketEnvelopes) {
            assertCyclingMountClassifies(
                env,
                oscFreqHz = 1.30,
                speedMps = 7.0,
                expected = PhoneCarriageMode.BIKE_FRONT_POCKET,
                label = "True BIKE_FRONT_POCKET at inc=${env.basePitchDeg} deg must classify BIKE_FRONT_POCKET"
            )
        }
    }

    private fun feedFrontPocketStep(
        clf: PhoneCarriageClassifier,
        tMs: Long,
        accelZ: Double,
        speedMps: Double,
        cadenceEst: SmartphoneImuCadenceEstimator? = null
    ) {
        val sec = tMs / 1000.0
        val phase = 2.0 * PI * 1.15 * sec
        val q = quaternionFromEulerXDeg(55.0 + 16.0 * sin(phase))
        clf.ingestRotationVector(q, tMs)
        val yaw = 0.65 * sin(phase)
        val pitchRate = 2.0 * PI * 1.15 * Math.toRadians(16.0) * cos(phase)
        clf.ingestGyro(yaw, hypot(pitchRate, yaw), tMs)
        ingestWorldVerticalAccel(clf, q, accelZ, tMs)
        if (tMs % 200L == 0L) clf.ingestBarometerAltitude(440.0 + 0.85 * sin(PI * sec), tMs)
        if (tMs % 1_000L == 0L) {
            clf.ingestGnssSpeed(speedMps, bearingDeg = 90.0, accuracyMeters = 6.0, timestampMs = tMs)
            clf.classify(tMs)
        }
        cadenceEst?.onGyroSample(
            0.65 * sin(phase), 0.35 * cos(phase), yaw, tMs, clf.currentMode, SportContextHint.CYCLING
        )
    }

    private fun assertBikeFrontPocketSurvivesRoadVibration(stepDetectorRegistered: Boolean) {
        val clf = PhoneCarriageClassifier()
        clf.setSportContext(SportContextHint.CYCLING)
        clf.setStepDetectorRegistered(stepDetectorRegistered)
        val emitted = mutableListOf<Double?>()
        val cadenceEst = SmartphoneImuCadenceEstimator(onCadence = { emitted.add(it) })
        for (t in 0L..6_000L step 20L) {
            feedFrontPocketStep(clf, t, 9.81 + 0.5 * sin(2.0 * PI * 1.15 * t / 1000.0), 5.4, cadenceEst)
        }
        assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, clf.currentMode)

        var runTicks = 0
        var jerseyTicks = 0
        for (t in 6_020L..12_500L step 20L) {
            val sec = t / 1000.0
            val speed = if ((t / 1_000L) % 2L == 0L) 5.15 else 5.55
            feedFrontPocketStep(clf, t, 9.81 + 3.6 * sin(2.0 * PI * 3.45 * sec), speed, cadenceEst)
            if (t % 1_000L == 0L && clf.currentMode.isRunningMode()) runTicks++
            if (t % 1_000L == 0L && clf.currentMode == PhoneCarriageMode.BIKE_JERSEY_BACK) jerseyTicks++
        }
        assertEquals("Road vibration (stepReg=$stepDetectorRegistered) must emit 0 RUN_* ticks", 0, runTicks)
        assertEquals("Road vibration (stepReg=$stepDetectorRegistered) must emit 0 JB ticks", 0, jerseyTicks)
        assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, clf.currentMode)
        assertFalse("Road vibration must not report active run footstrike", clf.hasActiveRunFootstrike(12_500L))
        assertTrue("No phantom >90 spm running cadence spike", emitted.none { (it ?: 0.0) > 90.0 })
    }

    // REQ-FIL-057.1 / REQ-FIL-057.2 / TST-FIL-057.1: Norma #10 cycling road-vibration accel ACF bursts
    // must not suppress BIKE_FRONT_POCKET or trigger RUN_WAIST_HIP (both live stepReg=true and replay false).
    @Test
    fun testCyclingRoadVibrationAccelAcf_doesNotSuppressBikeFrontPocketOrFlipToRun_tstFil057_1() {
        assertBikeFrontPocketSurvivesRoadVibration(stepDetectorRegistered = true)
        assertBikeFrontPocketSurvivesRoadVibration(stepDetectorRegistered = false)

        val coldClf = PhoneCarriageClassifier()
        coldClf.setSportContext(SportContextHint.UNKNOWN)
        coldClf.setStepDetectorRegistered(true)
        for (t in 0L..7_000L step 20L) {
            val sec = t / 1000.0
            feedFrontPocketStep(coldClf, t, 9.81 + 3.6 * sin(2.0 * PI * 3.5 * sec), 5.8)
        }
        assertTrue("Cold-start 5.8 m/s cyclist with 0 HW steps must stay BIKE_*", coldClf.currentMode.isCyclingMode())
        assertFalse(coldClf.hasActiveRunFootstrike(7_000L))
    }

    private fun assertDeniedPermissionRunnerClassifiesRun(speedMps: Double, stepHz: Double) {
        val clf = PhoneCarriageClassifier()
        clf.setSportContext(SportContextHint.UNKNOWN)
        clf.setStepDetectorRegistered(false)
        for (t in 0L..6_000L step 20L) {
            val sec = t / 1000.0
            val phase = 2.0 * PI * stepHz * sec
            clf.ingestRotationVector(quaternionFromEulerXDeg(76.0 + 12.0 * sin(phase * 0.5)), t)
            clf.ingestGyro(0.32 * sin(phase * 0.5), 0.32, t)
            clf.ingestAccelerometer(0.5 * sin(phase), -0.4 * cos(phase), 9.81 + 4.4 * sin(phase), t)
            if (t % 1_000L == 0L) {
                clf.ingestGnssSpeed(speedMps, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                clf.classify(t)
            }
        }
        assertTrue("Denied-perm runner at $speedMps m/s must classify RUN_*", clf.currentMode.isRunningMode())
        assertTrue("Denied-perm runner at $speedMps m/s must report footstrike", clf.hasActiveRunFootstrike(6_000L))
    }

    // REQ-FIL-057.2 / TST-FIL-057.2: Preserve denied-permission runners (3.2 & 5.6 m/s), authentic
    // hardware TYPE_STEP_DETECTOR authority during CYCLING, and Triathlon T2 dismount jogger.
    @Test
    fun testAccelFootstrikeGuard_preservesDeniedPermRunnersHardwareStepsAndT2Dismount_tstFil057_2() {
        assertDeniedPermissionRunnerClassifiesRun(speedMps = 3.2, stepHz = 2.8)
        assertDeniedPermissionRunnerClassifiesRun(speedMps = 5.6, stepHz = 3.0)

        // Authentic hardware TYPE_STEP_DETECTOR steps override CYCLING even from BIKE_FRONT_POCKET
        val hwClf = PhoneCarriageClassifier()
        hwClf.setSportContext(SportContextHint.CYCLING)
        hwClf.setStepDetectorRegistered(true)
        for (t in 0L..5_000L step 20L) feedFrontPocketStep(hwClf, t, 9.81 + 0.4 * sin(t / 150.0), 6.0)
        assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, hwClf.currentMode)
        var lastStepMs = 5_000L
        for (t in 5_020L..12_000L step 20L) {
            val sec = t / 1000.0
            val q = quaternionFromEulerXDeg(78.0 + 10.0 * sin(2.0 * PI * 1.4 * sec))
            hwClf.ingestRotationVector(q, t)
            hwClf.ingestGyro(0.35 * sin(2.0 * PI * 1.4 * sec), 0.35, t)
            ingestWorldVerticalAccel(hwClf, q, 9.81 + 4.0 * sin(2.0 * PI * 2.8 * sec), t)
            if (t - lastStepMs >= 357L) { hwClf.ingestStepEvent(t); lastStepMs = t }
            if (t % 1_000L == 0L) { hwClf.ingestGnssSpeed(3.4, 90.0, 4.0, t); hwClf.classify(t) }
        }
        assertTrue("Hardware steps must classify RUN_*", hwClf.currentMode.isRunningMode())
        assertTrue(hwClf.hasActiveRunFootstrike(12_000L))

        // T2 dismount (BIKE_FRONT_POCKET -> WALKING_TRANSITION -> 2.8 m/s accel-only jog, hint=CYCLING)
        val t2Clf = PhoneCarriageClassifier()
        t2Clf.setSportContext(SportContextHint.CYCLING)
        t2Clf.setStepDetectorRegistered(false)
        for (t in 0L..5_000L step 20L) feedFrontPocketStep(t2Clf, t, 9.81 + 0.4 * sin(t / 150.0), 6.5)
        for (t in 5_020L..10_000L step 20L) {
            val sec = t / 1000.0
            t2Clf.ingestRotationVector(quaternionFromEulerXDeg(74.0 + 8.0 * sin(2.0 * PI * 0.9 * sec)), t)
            t2Clf.ingestGyro(0.22 * sin(2.0 * PI * 0.9 * sec), 0.22, t)
            t2Clf.ingestAccelerometer(0.2, 0.1, 9.81 + 0.4 * sin(2.0 * PI * 1.8 * sec), t)
            if (t % 1_000L == 0L) { t2Clf.ingestGnssSpeed(1.1, 90.0, 4.0, t); t2Clf.classify(t) }
        }
        assertEquals(PhoneCarriageMode.WALKING_TRANSITION, t2Clf.currentMode)
        for (t in 10_020L..17_000L step 20L) {
            val sec = t / 1000.0
            t2Clf.ingestRotationVector(quaternionFromEulerXDeg(76.0 + 12.0 * sin(2.0 * PI * 1.35 * sec)), t)
            t2Clf.ingestGyro(0.35 * sin(2.0 * PI * 1.35 * sec), 0.35, t)
            t2Clf.ingestAccelerometer(0.5, -0.4, 9.81 + 4.2 * sin(2.0 * PI * 2.7 * sec), t)
            if (t % 1_000L == 0L) { t2Clf.ingestGnssSpeed(2.8, 90.0, 4.0, t); t2Clf.classify(t) }
        }
        assertTrue("T2 dismount accel-only jog must classify RUN_*", t2Clf.currentMode.isRunningMode())
        assertTrue(t2Clf.hasActiveRunFootstrike(17_000L))
    }

    // REQ-FIL-061.1 / REQ-FIL-061.2 / TST-FIL-061.1: Jacket back pocket under 1.7-3.5 m/s clothing baro noise,
    // post-stop mount-up refinement within 15 s, 4 s cornering bump immunity, backward-timestamp & reset() guards.
    @Test
    fun testJacketBackPocketClothingBaroPostMountRefinementAndCornerBumpImmunity_tstFil061_1() {
        val jacketEnvelopes = listOf(
            BikeMountEnvelope("jb_114905_leg1", 50.0, 3.7, 0.31, 2.20),
            BikeMountEnvelope("jb_114905_leg5", 55.1, 5.0, 0.38, 3.55),
            BikeMountEnvelope("jb_090621_leg1", 50.9, 4.2, 0.31, 1.75),
            BikeMountEnvelope("jb_202109_norma", 54.0, 5.8, 0.38, 2.95)
        )
        for (env in jacketEnvelopes) {
            assertCyclingMountClassifies(
                env,
                oscFreqHz = 1.0,
                speedMps = 6.2,
                expected = PhoneCarriageMode.BIKE_JERSEY_BACK,
                label = "Jacket back pocket ${env.name} with clothing baro noise must classify BIKE_JERSEY_BACK"
            )
        }

        // Multi-stop timeline past global 10 s startup window: WALKING -> mount swing (FP) -> refine JB -> 4 s bump
        val clf = PhoneCarriageClassifier()
        clf.setSportContext(SportContextHint.CYCLING)
        feedWindow50Hz(
            clf, 0L, 20_000L, basePitchDeg = 72.0, pitchAmpDeg = 8.0, oscFreqHz = 0.9,
            yawAmpRadPerSec = 0.25, baroAmpM = 0.30, speedMps = 1.2, stepFreqHz = 1.7
        )
        assertEquals(PhoneCarriageMode.WALKING_TRANSITION, clf.currentMode)

        // Mount-up transient (5 s): initially enters cycling as BIKE_FRONT_POCKET past global 10 s startup window
        val mounted = feedWindow50Hz(
            clf, 20_020L, 5_000L, basePitchDeg = 58.0, pitchAmpDeg = 18.0, oscFreqHz = 1.15,
            yawAmpRadPerSec = 0.72, baroAmpM = 2.80, speedMps = 5.5
        )
        assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, mounted)

        // Settle into steady jacket back pocket kinematics (12 s): must refine to BIKE_JERSEY_BACK within 15 s window
        val refined = feedWindow50Hz(
            clf, 25_040L, 12_000L, basePitchDeg = 54.0, pitchAmpDeg = 4.6, oscFreqHz = 1.0,
            yawAmpRadPerSec = 0.34, baroAmpM = 2.80, speedMps = 6.3
        )
        assertEquals(
            "Post-stop mount swing must refine FP -> BIKE_JERSEY_BACK within 15 s",
            PhoneCarriageMode.BIKE_JERSEY_BACK,
            refined
        )

        // Mid-leg 4 s cornering/road bump (< 6 s JB->FP dwell) must NOT flip out of BIKE_JERSEY_BACK
        val afterBump = feedWindow50Hz(
            clf, 37_060L, 4_000L, basePitchDeg = 56.0, pitchAmpDeg = 16.0, oscFreqHz = 1.25,
            yawAmpRadPerSec = 0.68, baroAmpM = 3.20, speedMps = 6.0
        )
        assertEquals(
            "Mid-leg 4 s cornering bump must not flip BIKE_JERSEY_BACK -> FP",
            PhoneCarriageMode.BIKE_JERSEY_BACK,
            afterBump
        )

        // Watchpoint 1: Lagged/backward timestamp & reset() preserve monotonic non-negative post-mount delta guard
        assertPostMountResetAndBackwardTimestampGuard(clf)
    }

    private fun assertPostMountResetAndBackwardTimestampGuard(clf: PhoneCarriageClassifier) {
        assertEquals(PhoneCarriageMode.BIKE_JERSEY_BACK, clf.classify(15_000L))
        clf.reset()
        assertEquals(PhoneCarriageMode.UNKNOWN, clf.currentMode)
        feedWindow50Hz(
            clf, 0L, 12_000L, basePitchDeg = 60.0, pitchAmpDeg = 20.0, oscFreqHz = 1.35,
            yawAmpRadPerSec = 0.78, baroAmpM = 1.80, speedMps = 7.0
        )
        assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, clf.currentMode)
        val postResetCoast = feedWindow50Hz(
            clf, 12_020L, 18_000L, basePitchDeg = 52.0, pitchAmpDeg = 4.0, oscFreqHz = 1.0,
            yawAmpRadPerSec = 0.28, baroAmpM = 2.00, speedMps = 7.5
        )
        assertEquals(
            "reset() must clear cyclingRegimeSinceMs so cold coasting stays FP",
            PhoneCarriageMode.BIKE_FRONT_POCKET,
            postResetCoast
        )
    }

    // REQ-FIL-061.1 / REQ-FIL-061.3 / TST-FIL-061.2: True trouser front pocket classification preserved
    // and BIKE_JERSEY_BACK.profile aligned for 1.5-3.5 m/s jacket-pocket baro pumping.
    @Test
    fun testTrueFrontPocketAndBikeJerseyBackBaroProfileAlignment_tstFil061_2() {
        val frontPocketCases = listOf(
            BikeMountEnvelope("fp_moderate", 54.0, 14.5, 0.58, 1.20),
            BikeMountEnvelope("fp_vigorous", 58.0, 24.0, 0.90, 2.50)
        )
        for (env in frontPocketCases) {
            assertCyclingMountClassifies(
                env,
                oscFreqHz = 1.30,
                speedMps = 6.8,
                expected = PhoneCarriageMode.BIKE_FRONT_POCKET,
                label = "True front pocket ${env.name} must classify BIKE_FRONT_POCKET"
            )
        }

        val jb = PhoneCarriageMode.BIKE_JERSEY_BACK.profile
        val hb = PhoneCarriageMode.BIKE_HANDLEBAR.profile
        val fp = PhoneCarriageMode.BIKE_FRONT_POCKET.profile
        assertEquals(3, PhoneCarriageMode.BIKE_JERSEY_BACK.code)
        assertEquals(7, jb.baroMedianWindowSize)
        assertEquals(0.85, jb.baroMaxSlewRateMps, 1e-9)
        assertEquals(1.5, jb.rBaroM2, 1e-9)
        assertEquals(1.5, jb.ertsBaroVarianceM2, 1e-9)
        // REQ-FIL-093.3 / TST-FIL-093.3: BIKE_HANDLEBAR wind-turbulence profile preserves hb < jb < fp ordering
        assertEquals(5, hb.baroMedianWindowSize)
        assertEquals(1.2, hb.baroMaxSlewRateMps, 1e-9)
        assertEquals(0.75, hb.rBaroM2, 1e-9)
        assertEquals(0.75, hb.ertsBaroVarianceM2, 1e-9)
        assertTrue(jb.rBaroM2 > hb.rBaroM2 && jb.rBaroM2 < fp.rBaroM2)
        assertEquals(4.0, jb.gyroNoiseScale, 1e-9)
        assertEquals(8.0, jb.ertsGyroNoiseScale, 1e-9)
    }

    private fun runPostPauseWalkingRemount(
        hint: SportContextHint,
        stepDetectorRegistered: Boolean,
        startSpeedMps: Double,
        endSpeedMps: Double,
        priors: SportSpeedPriors = SportSpeedPriors.DEFAULT
    ): Pair<List<PhoneCarriageMode>, Boolean> {
        val clf = PhoneCarriageClassifier()
        clf.setSportContext(hint)
        clf.setStepDetectorRegistered(stepDetectorRegistered)
        clf.setSportSpeedPriors(priors)
        feedWindow50Hz(
            clf, 0L, 6_000L, basePitchDeg = 74.0, pitchAmpDeg = 8.0, oscFreqHz = 0.9,
            yawAmpRadPerSec = 0.24, baroAmpM = 0.25, speedMps = 1.2
        )
        assertEquals(PhoneCarriageMode.WALKING_TRANSITION, clf.currentMode)

        // Advance past 230 s shop pause (resetting accResampler/impactRing) and feed 9 s (>= 2 s / 100 samples)
        // of 3.7 Hz bumpy-pavement accel bursts during post-pause acceleration with 0 hardware steps.
        val pauseEndMs = 236_000L
        val remountDurationMs = 9_000L
        val emitted = mutableListOf<PhoneCarriageMode>()
        var sawFootstrike = false
        for (t in (pauseEndMs + 20L)..(pauseEndMs + remountDurationMs) step 20L) {
            val dtSec = (t - pauseEndMs) / 1000.0
            val phase = 2.0 * PI * 1.05 * dtSec
            val bumpPhase = 2.0 * PI * 3.7 * dtSec
            clf.ingestRotationVector(quaternionFromEulerXDeg(53.0 + 4.5 * sin(phase)), t)
            clf.ingestGyro(0.30 * sin(phase), 0.30, t)
            clf.ingestAccelerometer(0.4 * sin(bumpPhase), -0.3 * cos(bumpPhase), 9.81 + 3.2 * sin(bumpPhase), t)
            if (t % 200L == 0L) clf.ingestBarometerAltitude(480.0 + 2.0 * sin(PI * dtSec), t)
            if (t % 1_000L == 0L) {
                val frac = (t - pauseEndMs).toDouble() / remountDurationMs.toDouble()
                val spd = startSpeedMps + (endSpeedMps - startSpeedMps) * frac
                clf.ingestGnssSpeed(spd, bearingDeg = 295.0, accuracyMeters = 10.0, timestampMs = t)
                emitted.add(clf.classify(t))
                if (clf.hasActiveRunFootstrike(t)) sawFootstrike = true
            }
        }
        return emitted to sawFootstrike
    }

    // REQ-FIL-062.1 / TST-FIL-062.1: Post-pause WALKING_TRANSITION cycling remounts (2026-11-28_090621 TT 874..883)
    // block bumpy road-vibration accel-ACF spikes instead of flipping to RUN_WAIST_HIP.
    @Test
    fun testPostPauseWalkingTransitionCyclingRemount_blocksRoadVibrationAccelAcf_tstFil062_1() {
        // Non-vacuous control: identical 230 s post-pause 3.7 Hz accel burst under UNKNOWN triggers footstrike & RUN_*.
        val (controlModes, controlFootstrike) = runPostPauseWalkingRemount(
            SportContextHint.UNKNOWN, stepDetectorRegistered = false, startSpeedMps = 3.4, endSpeedMps = 4.2
        )
        assertTrue("Control burst after 230 s pause must trigger accel footstrike", controlFootstrike)
        assertTrue("Control UNKNOWN remount must emit RUN_*", controlModes.any { it.isRunningMode() })

        // Subcase A: stepDetectorRegistered = true, 0 HW steps, 3.4 -> 5.4 m/s on SportSpeedPriors.DEFAULT.
        val (modesA, footstrikeA) = runPostPauseWalkingRemount(
            SportContextHint.CYCLING, stepDetectorRegistered = true, startSpeedMps = 3.4, endSpeedMps = 5.4
        )
        assertFalse("CYCLING remount (stepReg=true, 0 HW steps) must block accel footstrike", footstrikeA)
        assertTrue("Subcase A must never emit RUN_* (was $modesA)", modesA.none { it.isRunningMode() })
        assertTrue("Subcase A must commit BIKE_* (was ${modesA.last()})", modesA.last().isCyclingMode())

        // Subcase B: stepDetectorRegistered = false, cycling-band 4.65 -> 5.43 m/s (>= 4.5 m/s & >= 3.5 m/s priors).
        val freshPriors = SportSpeedPriors(maxWalkSpeedMps = 2.0, minBikeSpeedMps = 3.5, maxRunSpeedMps = 5.5)
        for (priors in listOf(SportSpeedPriors.DEFAULT, freshPriors)) {
            val (modesB, footstrikeB) = runPostPauseWalkingRemount(
                SportContextHint.CYCLING, stepDetectorRegistered = false,
                startSpeedMps = 4.65, endSpeedMps = 5.43, priors = priors
            )
            assertFalse("Subcase B (priors=$priors) must block accel footstrike >= 4.5 m/s", footstrikeB)
            assertTrue("Subcase B (priors=$priors) must never emit RUN_*", modesB.none { it.isRunningMode() })
            assertTrue("Subcase B (priors=$priors) must commit BIKE_*", modesB.last().isCyclingMode())
        }
    }

    private fun assertWalkingTransitionAcceleratesToRun(
        hint: SportContextHint,
        stepDetectorRegistered: Boolean,
        emitHardwareSteps: Boolean
    ) {
        val clf = PhoneCarriageClassifier()
        clf.setSportContext(hint)
        clf.setStepDetectorRegistered(stepDetectorRegistered)
        feedWindow50Hz(
            clf, 0L, 6_000L, basePitchDeg = 74.0, pitchAmpDeg = 8.0, oscFreqHz = 0.9,
            yawAmpRadPerSec = 0.24, baroAmpM = 0.25, speedMps = 1.2
        )
        assertEquals(PhoneCarriageMode.WALKING_TRANSITION, clf.currentMode)

        var lastStepMs = 6_000L
        for (t in 6_020L..14_000L step 20L) {
            val sec = t / 1000.0
            val stridePhase = 2.0 * PI * 1.375 * sec
            val strikePhase = 2.0 * PI * 2.75 * sec
            clf.ingestRotationVector(quaternionFromEulerXDeg(76.0 + 11.0 * sin(stridePhase)), t)
            clf.ingestGyro(0.34 * sin(stridePhase), 0.34, t)
            clf.ingestAccelerometer(0.5 * sin(strikePhase), -0.4 * cos(strikePhase), 9.81 + 4.2 * sin(strikePhase), t)
            if (emitHardwareSteps && t - lastStepMs >= 364L) {
                clf.ingestStepEvent(t)
                lastStepMs = t
            }
            if (t % 1_000L == 0L) {
                val spd = 2.8 + 1.0 * ((t - 6_000L) / 8_000.0)
                clf.ingestGnssSpeed(spd, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                clf.classify(t)
            }
        }
        val tag = "hint=$hint, stepReg=$stepDetectorRegistered, hwSteps=$emitHardwareSteps"
        assertTrue(
            "WALKING_TRANSITION -> RUN_* must work ($tag, was ${clf.currentMode})",
            clf.currentMode.isRunningMode()
        )
        assertTrue("hasActiveRunFootstrike must be true ($tag)", clf.hasActiveRunFootstrike(14_000L))
    }

    // REQ-FIL-062.2 / TST-FIL-062.2: WALKING_TRANSITION -> RUN_* stays intact for RUNNING/UNKNOWN
    // (with or without step detector) and for CYCLING when genuine hardware TYPE_STEP_DETECTOR events exist.
    @Test
    fun testWalkingTransitionToRun_preservedForRunningUnknownAndCyclingWithHardwareSteps_tstFil062_2() {
        assertWalkingTransitionAcceleratesToRun(SportContextHint.RUNNING, false, false)
        assertWalkingTransitionAcceleratesToRun(SportContextHint.RUNNING, true, false)
        assertWalkingTransitionAcceleratesToRun(SportContextHint.UNKNOWN, false, false)
        assertWalkingTransitionAcceleratesToRun(SportContextHint.UNKNOWN, true, false)
        assertWalkingTransitionAcceleratesToRun(SportContextHint.CYCLING, true, true)
    }

    private fun feedExplicit3dGyroWindow(
        clf: PhoneCarriageClassifier,
        startMs: Long,
        durationMs: Long,
        basePitchDeg: Double,
        pitchAmpDeg: Double,
        oscFreqHz: Double,
        yawAmpRadPerSec: Double,
        rawGyro3dRmsTarget: Double,
        baroAmpM: Double,
        speedMps: Double
    ): List<PhoneCarriageMode> {
        val emitted = mutableListOf<PhoneCarriageMode>()
        for (t in startMs..(startMs + durationMs) step 20L) {
            val sec = (t - startMs) / 1000.0
            val phase = 2.0 * PI * oscFreqHz * sec
            clf.ingestRotationVector(quaternionFromEulerXDeg(basePitchDeg + pitchAmpDeg * sin(phase)), t)
            clf.ingestGyro(yawAmpRadPerSec * sin(phase), rawGyro3dRmsTarget, t)
            if (t % 200L == 0L) clf.ingestBarometerAltitude(320.0 + baroAmpM * sin(PI * (t / 1000.0)), t)
            if (t % 1_000L == 0L) {
                clf.ingestGnssSpeed(speedMps, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                emitted.add(clf.classify(t))
            }
        }
        return emitted
    }

    // REQ-FIL-068.1 / TST-FIL-068.1: Sustained 10 s jersey-back torso sway/turns (swingSd 8.5-11.3 deg,
    // low 3D rawGyroRms 0.40-0.89 rad/s) hold BIKE_JERSEY_BACK with 0 swaps to BIKE_FRONT_POCKET, and
    // flat-handlebar hard turns (inc 5-9 deg, swingSd 7-10 deg) stay BIKE_HANDLEBAR.
    @Test
    @Tst("TST-FIL-068.1")
    fun testJerseyBackTorsoSwayLow3dGyroAndFlatHandlebarTurnImmunity_tstFil068_1() {
        val jbClf = PhoneCarriageClassifier()
        jbClf.setSportContext(SportContextHint.CYCLING)
        feedExplicit3dGyroWindow(
            jbClf, 0L, 6_000L, basePitchDeg = 53.0, pitchAmpDeg = 5.0, oscFreqHz = 0.8,
            yawAmpRadPerSec = 0.35, rawGyro3dRmsTarget = 0.39, baroAmpM = 2.50, speedMps = 5.5
        )
        assertEquals(PhoneCarriageMode.BIKE_JERSEY_BACK, jbClf.currentMode)

        // Sustained 10 s (> 6 s JB->FP dwell) torso sway/climb/turns: swingSd ~10.6 deg, yaw ~0.55, raw3D 0.78
        val bumpModes = feedExplicit3dGyroWindow(
            jbClf, 6_020L, 10_000L, basePitchDeg = 53.4, pitchAmpDeg = 15.0, oscFreqHz = 0.45,
            yawAmpRadPerSec = 0.78, rawGyro3dRmsTarget = 0.78, baroAmpM = 4.50, speedMps = 3.8
        )
        assertTrue(
            "Sustained 10 s jersey torso sway at low 3D gyro must emit 0 BIKE_FRONT_POCKET (was $bumpModes)",
            bumpModes.none { it == PhoneCarriageMode.BIKE_FRONT_POCKET }
        )
        assertEquals(PhoneCarriageMode.BIKE_JERSEY_BACK, jbClf.currentMode)

        // Flat handlebar hard cornering (inc 6 deg, swingSd ~8.5 deg, yaw ~0.48, raw3D 0.55) must stay BIKE_HANDLEBAR
        val hbClf = PhoneCarriageClassifier()
        hbClf.setSportContext(SportContextHint.CYCLING)
        feedExplicit3dGyroWindow(
            hbClf, 0L, 6_000L, basePitchDeg = 4.0, pitchAmpDeg = 3.5, oscFreqHz = 0.8,
            yawAmpRadPerSec = 0.32, rawGyro3dRmsTarget = 0.33, baroAmpM = 0.18, speedMps = 6.5
        )
        assertEquals(PhoneCarriageMode.BIKE_HANDLEBAR, hbClf.currentMode)
        val turnModes = feedExplicit3dGyroWindow(
            hbClf, 6_020L, 6_000L, basePitchDeg = 6.0, pitchAmpDeg = 11.5, oscFreqHz = 0.5,
            yawAmpRadPerSec = 0.68, rawGyro3dRmsTarget = 0.55, baroAmpM = 0.21, speedMps = 5.2
        )
        assertTrue("Flat-handlebar turn must never leak into BIKE_JERSEY_BACK (was $turnModes)",
            turnModes.none { it == PhoneCarriageMode.BIKE_JERSEY_BACK })
        assertEquals(PhoneCarriageMode.BIKE_HANDLEBAR, hbClf.currentMode)
    }

    // REQ-FIL-068.1 / REQ-FIL-068.2 / TST-FIL-068.2: True trouser front pocket (161214/081402 envelopes),
    // graceful gyro-free fallback (includeGyro=false), and non-finite rawGyroMag rejection.
    @Test
    @Tst("TST-FIL-068.2")
    fun testTrueFrontPocketGyroFreeFallbackAndNonFiniteRawGyroGuard_tstFil068_2() {
        // 1. Companion 2026-12-01_161214 / 2026-11-22_081402 front-pocket envelopes
        val fpClf = PhoneCarriageClassifier()
        fpClf.setSportContext(SportContextHint.CYCLING)
        feedExplicit3dGyroWindow(
            fpClf, 0L, 6_000L, basePitchDeg = 58.0, pitchAmpDeg = 24.0, oscFreqHz = 1.25,
            yawAmpRadPerSec = 0.98, rawGyro3dRmsTarget = 2.15, baroAmpM = 1.80, speedMps = 5.8
        )
        assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, fpClf.currentMode)

        // 2. Graceful gyro-free fallback (rawGyroRms == null, yawResidualRms == null)
        val jbGyroFree = PhoneCarriageClassifier().also { it.setSportContext(SportContextHint.CYCLING) }
        val jbMode = feedWindow50Hz(
            jbGyroFree, 0L, 6_000L, basePitchDeg = 53.0, pitchAmpDeg = 14.5, oscFreqHz = 0.8,
            yawAmpRadPerSec = 0.0, baroAmpM = 3.00, speedMps = 5.5, includeGyro = false
        )
        assertEquals("Gyro-free torso sway (sd ~10.3 deg) must classify BIKE_JERSEY_BACK",
            PhoneCarriageMode.BIKE_JERSEY_BACK, jbMode)

        val fpGyroFree = PhoneCarriageClassifier().also { it.setSportContext(SportContextHint.CYCLING) }
        val fpMode = feedWindow50Hz(
            fpGyroFree, 0L, 6_000L, basePitchDeg = 58.0, pitchAmpDeg = 23.5, oscFreqHz = 1.25,
            yawAmpRadPerSec = 0.0, baroAmpM = 1.50, speedMps = 5.8, includeGyro = false
        )
        assertEquals("Gyro-free thigh pedaling (sd ~16.6 deg) must classify BIKE_FRONT_POCKET",
            PhoneCarriageMode.BIKE_FRONT_POCKET, fpMode)

        // 3. Non-finite rawGyroMag samples are ignored without poisoning state
        jbClfGuardNonFiniteRawGyro()
    }

    private fun jbClfGuardNonFiniteRawGyro() {
        val clf = PhoneCarriageClassifier().also { it.setSportContext(SportContextHint.CYCLING) }
        feedExplicit3dGyroWindow(
            clf, 0L, 5_000L, basePitchDeg = 52.0, pitchAmpDeg = 5.0, oscFreqHz = 0.9,
            yawAmpRadPerSec = 0.30, rawGyro3dRmsTarget = 0.38, baroAmpM = 2.00, speedMps = 6.0
        )
        clf.ingestGyro(0.30, Double.NaN, 5_020L)
        clf.ingestGyro(0.30, Double.POSITIVE_INFINITY, 5_040L)
        assertEquals(PhoneCarriageMode.BIKE_JERSEY_BACK, clf.classify(5_100L))
    }

    // REQ-FIL-073.1 / REQ-FIL-073.3 / TST-FIL-073.1: Wrapped DoubleRingBuffer chronological iteration,
    // DC-subtracted Hann coherent-gain DFT accuracy (n=150 with 9.81 m/s^2 offset), >500 ms gap & backward-ts
    // phase-splice clearing, 4-position running separation, and ROTVEC/GYRO-free graceful fallbacks.
    @Test
    @Tst("TST-FIL-073.1")
    fun testWorldZArmSwingDftWrappedRingGapHygieneAndFourPositions_tstFil073_1() {
        // 1. Wrapped DoubleRingBuffer.forEachChronologicalIndexed (size == capacity && head > 0)
        val ring = DoubleRingBuffer(capacity = 8)
        for (v in 0 until 13) ring.add(v.toDouble())
        assertEquals(8, ring.size)
        val visited = ArrayList<Pair<Int, Double>>()
        ring.forEachChronologicalIndexed { idx, value -> visited.add(idx to value) }
        assertEquals((0 until 8).map { it to (it + 5).toDouble() }, visited)

        // 2. DC-subtracted Hann coherent-gain DFT accuracy at n = 150 with 9.81 m/s^2 gravity offset
        val dftRing = DoubleRingBuffer(ImuCadenceDspConstants.WINDOW_SAMPLES)
        val fStep = 2.80
        for (k in 0 until 149) {
            dftRing.add(9.81 + 5.0 * sin(2.0 * PI * (0.5 * fStep) * (k * 0.02)))
        }
        assertEquals("n < 150 must return null", null, PhoneCarriageModeScorer.computeWorldZArmSwing(dftRing, fStep))
        dftRing.add(9.81 + 5.0 * sin(2.0 * PI * (0.5 * fStep) * (149 * 0.02)))
        val n150 = PhoneCarriageModeScorer.computeWorldZArmSwing(dftRing, fStep)!!
        assertEquals("Exact Hann coherent-gain 0.5*f_step amp at n=150", 5.0, n150.armSwingAmpMps2, 0.25)
        assertTrue("Expected arm-swing corroborated", n150.isArmSwingCorroborated)

        val pelvisRing = DoubleRingBuffer(ImuCadenceDspConstants.WINDOW_SAMPLES)
        for (k in 0 until 250) {
            val tSec = k * 0.02
            pelvisRing.add(9.81 + 0.35 * sin(2.0 * PI * (0.5 * fStep) * tSec) + 11.5 * sin(2.0 * PI * fStep * tSec))
        }
        val pFeat = PhoneCarriageModeScorer.computeWorldZArmSwing(pelvisRing, fStep)!!
        assertEquals("Pelvis 0.5*f_step amp", 0.35, pFeat.armSwingAmpMps2, 0.15)
        assertEquals("Pelvis 1.0*f_step amp", 11.5, pFeat.stepAmpMps2, 0.35)
        assertTrue("Pelvis must be pelvis-locked", pFeat.isPelvisLocked)
        assertFalse("Pelvis must not be arm-swing corroborated", pFeat.isArmSwingCorroborated)
        // Edge guard: NaN / out-of-range stepFreqHz safely uses bounded/default f_eval
        val nanFallback = PhoneCarriageModeScorer.computeWorldZArmSwing(pelvisRing, Double.NaN)
        assertTrue("NaN stepFreqHz must degrade cleanly to finite features", nanFallback != null && nanFallback.subHarmonicRatio.isFinite())

        // 3. 4-Position running separation (Front Hip, Rear Hip w/ high yaw/gyro, Upper Arm, Steady Handheld)
        fun runPlacement(
            basePitch: Double, pitchAmp: Double, yawAmp: Double, rawGyro: Double,
            zHalfAmp: Double, zFullAmp: Double, baroAmp: Double,
            durationMs: Long = 14_000L, includeRotVec: Boolean = true, includeGyro: Boolean = true
        ): PhoneCarriageMode {
            val clf = PhoneCarriageClassifier()
            clf.setSportContext(SportContextHint.RUNNING)
            clf.setStepDetectorRegistered(true)
            var lastStepMs = -400L
            for (t in 0L..durationMs step 20L) {
                val sec = t / 1000.0
                val halfP = 2.0 * PI * 1.40 * sec
                val fullP = 2.0 * PI * 2.80 * sec
                val q = quaternionFromEulerXDeg(basePitch + pitchAmp * sin(halfP))
                if (includeRotVec) clf.ingestRotationVector(q, t)
                if (includeGyro) clf.ingestGyro(yawAmp * sin(halfP), rawGyro, t)
                val wz = 9.81 + zHalfAmp * sin(halfP) + zFullAmp * sin(fullP)
                if (includeRotVec) ingestWorldVerticalAccel(clf, q, wz, t) else clf.ingestAccelerometer(0.0, 0.0, wz, t)
                if (t % 200L == 0L) clf.ingestBarometerAltitude(450.0 + baroAmp * sin(PI * sec), t)
                if (t - lastStepMs >= 357L) { clf.ingestStepEvent(t); lastStepMs = t }
                if (t % 1_000L == 0L) {
                    clf.ingestGnssSpeed(2.9, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                    clf.classify(t)
                }
            }
            return clf.classify(durationMs)
        }
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, runPlacement(74.0, 8.0, 1.05, 1.58, 0.35, 11.3, 1.25))
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, runPlacement(54.0, 21.0, 2.50, 2.82, 0.55, 12.2, 0.90))
        assertEquals(PhoneCarriageMode.RUN_BICEP_ARM, runPlacement(65.0, 19.0, 0.45, 2.50, 2.45, 8.0, 0.16))
        assertEquals(PhoneCarriageMode.RUN_HANDHELD, runPlacement(81.0, 25.0, 1.58, 2.78, 5.40, 11.9, 0.09, durationMs = 28_000L))
        // Graceful sensor-absence fallbacks (GYRO-free & ROTVEC-free)
        assertEquals(PhoneCarriageMode.RUN_HANDHELD, runPlacement(81.0, 25.0, 0.0, 0.0, 5.40, 11.9, 0.09, includeGyro = false))
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, runPlacement(54.0, 15.0, 0.0, 0.0, 0.55, 12.2, 0.90, includeGyro = false))
        assertEquals(PhoneCarriageMode.RUN_HANDHELD, runPlacement(81.0, 25.0, 1.58, 2.78, 5.40, 11.9, 0.09, includeRotVec = false))
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, runPlacement(74.0, 8.0, 1.05, 1.58, 0.35, 11.3, 1.25, includeRotVec = false))

        // 4. >500 ms gap & backward-ts phase-splice clearing + Long.MIN_VALUE safety
        val gapClf = PhoneCarriageClassifier()
        gapClf.setSportContext(SportContextHint.RUNNING)
        gapClf.setStepDetectorRegistered(true)
        for (t in 0L..4_000L step 20L) {
            val q = quaternionFromEulerXDeg(74.0)
            gapClf.ingestRotationVector(q, t)
            ingestWorldVerticalAccel(gapClf, q, 9.81 + 5.2 * sin(2.0 * PI * 1.40 * (t / 1000.0)), t)
        }
        // Inject 800 ms accel gap (> MAX_GAP_MS = 500 ms) followed by clean pelvis signal -> old handheld samples must clear
        var gStep = 4_800L
        for (t in 4_800L..8_000L step 20L) {
            val sec = t / 1000.0
            val q = quaternionFromEulerXDeg(54.0 + 14.0 * sin(2.0 * PI * 1.40 * sec))
            gapClf.ingestRotationVector(q, t)
            gapClf.ingestGyro(2.40 * sin(2.0 * PI * 1.40 * sec), 2.80, t)
            ingestWorldVerticalAccel(gapClf, q, 9.81 + 0.40 * sin(2.0 * PI * 1.40 * sec) + 12.0 * sin(2.0 * PI * 2.80 * sec), t)
            if (t - gStep >= 357L) { gapClf.ingestStepEvent(t); gStep = t }
            if (t % 1_000L == 0L) gapClf.ingestGnssSpeed(2.9, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
        }
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, gapClf.classify(8_000L))

        // 5. Bounce 1/5 (REQ-FIL-073.1): 2.3 s ROTVEC dropout while 50-Hz ACC keeps arriving (WORLD_Z_ROTVEC_STALENESS_MS = 2_000 ms
        //    advances lastWorldZTimestampMs to t0+2000, skips 320 ms <= MAX_GAP_MS, then resumes -> GRID_STEP_MS guard MUST clear worldZRing).
        val rotDropClf = PhoneCarriageClassifier()
        rotDropClf.setSportContext(SportContextHint.RUNNING)
        rotDropClf.setStepDetectorRegistered(true)
        var rStep = -400L
        for (t in 0L..8_340L step 20L) {
            val sec = t / 1000.0
            val halfP = 2.0 * PI * 1.40 * sec
            val fullP = 2.0 * PI * 2.80 * sec
            val inRotDropout = t in 3_020L..5_320L
            val postDropout = t >= 5_340L
            val q = if (postDropout) {
                quaternionFromEulerXDeg(54.0 + 14.0 * sin(halfP))
            } else {
                quaternionFromEulerXDeg(74.0)
            }
            if (!inRotDropout) rotDropClf.ingestRotationVector(q, t)
            if (postDropout) {
                rotDropClf.ingestGyro(2.40 * sin(halfP), 2.80, t)
                ingestWorldVerticalAccel(rotDropClf, q, 9.81 + 0.35 * sin(halfP) + 12.0 * sin(fullP), t)
            } else {
                ingestWorldVerticalAccel(rotDropClf, quaternionFromEulerXDeg(74.0), 9.81 + 5.4 * sin(halfP) + 11.8 * sin(fullP), t)
            }
            if (t - rStep >= 357L) { rotDropClf.ingestStepEvent(t); rStep = t }
            if (t % 1_000L == 0L) rotDropClf.ingestGnssSpeed(2.9, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
        }
        assertEquals(
            "2.3 s ROTVEC dropout (320 ms skipped ticks <= 500 ms) must clear worldZRing without phase-splicing pre-dropout handheld samples",
            PhoneCarriageMode.RUN_WAIST_HIP,
            rotDropClf.classify(8_340L)
        )
    }

    // REQ-FIL-073.2 / TST-FIL-073.2: Option 4A rear-hip forward-lean glance immunity (no 0 ms bypass,
    // effectiveGlanceCount=0 while pelvis-locked) + genuine extraction transition to RUN_HANDHELD.
    @Test
    @Tst("TST-FIL-073.2")
    fun testOption4ARearHipGlanceGuardAndGenuineExtraction_tstFil073_2() {
        val clf = PhoneCarriageClassifier()
        clf.setSportContext(SportContextHint.RUNNING)
        clf.setStepDetectorRegistered(true)
        var lastStepMs = -400L
        var sawGlanceFired = false
        var falseHandheldTicks = 0

        // 0..10 s: establish rear-hip RUN_WAIST_HIP (yaw=1.8, gyro=2.8, pelvis-locked worldZ)
        for (t in 0L..10_000L step 20L) {
            val sec = t / 1000.0
            val halfP = 2.0 * PI * 1.40 * sec
            val fullP = 2.0 * PI * 2.80 * sec
            val q = quaternionFromEulerXDeg(60.0 + 10.0 * sin(halfP))
            clf.ingestRotationVector(q, t)
            clf.ingestGyro(2.50 * sin(halfP), 2.8, t)
            ingestWorldVerticalAccel(clf, q, 9.81 + 0.50 * sin(halfP) + 12.2 * sin(fullP), t)
            if (t % 200L == 0L) clf.ingestBarometerAltitude(450.0 + 0.85 * sin(PI * sec), t)
            if (t - lastStepMs >= 357L) { clf.ingestStepEvent(t); lastStepMs = t }
            if (t % 500L == 0L) {
                clf.ingestGnssSpeed(2.9, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                clf.classify(t)
            }
        }
        assertEquals("Rear-hip baseline must settle into RUN_WAIST_HIP", PhoneCarriageMode.RUN_WAIST_HIP, clf.currentMode)

        // 10..26 s: repeated forward-lean tilts (60 -> 26 deg w/ 6.8 rad/s lumbar stride gyro) while pelvis-locked -> 0 RUN_HANDHELD flips!
        for (t in 10_020L..26_000L step 20L) {
            val sec = t / 1000.0
            val halfP = 2.0 * PI * 1.40 * sec
            val fullP = 2.0 * PI * 2.80 * sec
            val inForwardLean = (t in 11_000L..14_000L) || (t in 19_000L..22_000L)
            val basePitch = if (inForwardLean) 26.0 else 60.0
            val rawGyro = if (t in 11_000L..11_500L || t in 19_000L..19_500L) 6.8 else 2.8
            val q = quaternionFromEulerXDeg(basePitch + 10.0 * sin(halfP))
            clf.ingestRotationVector(q, t)
            clf.ingestGyro(2.50 * sin(halfP), rawGyro, t)
            ingestWorldVerticalAccel(clf, q, 9.81 + 0.50 * sin(halfP) + 12.2 * sin(fullP), t)
            if (t % 200L == 0L) clf.ingestBarometerAltitude(450.0 + 0.85 * sin(PI * sec), t)
            if (t - lastStepMs >= 357L) { clf.ingestStepEvent(t); lastStepMs = t }
            if (clf.isGlanceActive(t)) sawGlanceFired = true
            if (t % 500L == 0L) {
                clf.ingestGnssSpeed(2.9, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                val mode = clf.classify(t)
                if (mode == PhoneCarriageMode.RUN_HANDHELD) falseHandheldTicks++
            }
        }
        assertTrue("Forward-lean rear-hip tilt must still exercise detectGlanceShift()", sawGlanceFired)
        assertEquals("Option 4A must suppress all uncorroborated rear-hip forward-lean flips", 0, falseHandheldTicks)
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, clf.currentMode)

        // 26..52 s: genuine phone extraction (handling >= 5.5 rad/s + 52 deg shift + 0.5*f_step arm swing) -> RUN_HANDHELD & stays > 21 s!
        for (t in 26_020L..52_000L step 20L) {
            val sec = t / 1000.0
            val halfP = 2.0 * PI * 1.40 * sec
            val fullP = 2.0 * PI * 2.80 * sec
            val pitch = if (t in 26_200L..28_000L) 20.0 else 80.0 + 25.0 * sin(halfP)
            val rawGyro = if (t in 26_020L..26_500L) 6.5 else 2.8
            val q = quaternionFromEulerXDeg(pitch)
            clf.ingestRotationVector(q, t)
            clf.ingestGyro(1.60 * sin(halfP), rawGyro, t)
            ingestWorldVerticalAccel(clf, q, 9.81 + 5.2 * sin(halfP) + 11.8 * sin(fullP), t)
            if (t % 200L == 0L) clf.ingestBarometerAltitude(450.0 + 0.09 * sin(PI * sec), t)
            if (t - lastStepMs >= 357L) { clf.ingestStepEvent(t); lastStepMs = t }
            if (t % 500L == 0L) {
                clf.ingestGnssSpeed(2.9, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                clf.classify(t)
            }
        }
        assertEquals("Genuine extraction + arm swing must stay in RUN_HANDHELD past 21 s glance memory", PhoneCarriageMode.RUN_HANDHELD, clf.currentMode)
    }

    // REQ-FIL-079.3 / TST-FIL-079.3: Gravity-verified worldZ (Schmitt 0.86..0.92 hysteresis, outer freshness gate,
    // gap/!rotFresh LPF resets) & pelvis-locked amplitude guard prevent false RUN_HANDHELD excursions under drifted
    // ROTVEC while preserving prompt genuine extraction to RUN_HANDHELD.
    @Test
    @Tst("TST-FIL-079.3")
    fun driftedRotVecWorldZAndPelvisLockedRatioGuard_preventsFalseRunHandheldExcursionsWhilePreservingExtraction_tstFil079_3() {
        // 1. Drifted ROTVEC (0 -> 110 deg inverted off vertical) + high rear-hip yaw/gyro + handling spikes -> 0 false RUN_HANDHELD
        val driftClf = PhoneCarriageClassifier()
        driftClf.setSportContext(SportContextHint.RUNNING)
        driftClf.setStepDetectorRegistered(true)
        var lastStepMs = -400L
        var falseHandheldTicks = 0
        for (t in 0L..36_000L step 20L) {
            val sec = t / 1000.0
            val halfP = 2.0 * PI * 1.40 * sec
            val fullP = 2.0 * PI * 2.80 * sec
            val truePitch = 65.0 + 8.0 * sin(halfP)
            val driftOffsetDeg = when {
                t < 10_000L -> 0.0 // initially aligned
                t < 24_000L -> 110.0 * ((t - 10_000L) / 14_000.0) // realistic ~8 deg/s AHRS drift to 110 deg off vertical
                else -> 110.0 // sustained 110 deg inverted AHRS
            }
            val qTrue = quaternionFromEulerXDeg(truePitch)
            val rawGyro = if (t in 16_000L..16_400L || t in 28_000L..28_400L) 6.4 else 3.1
            driftClf.ingestRotationVector(quaternionFromEulerXDeg(truePitch + driftOffsetDeg), t)
            driftClf.ingestGyro(2.30 * sin(halfP), rawGyro, t)
            ingestWorldVerticalAccel(driftClf, qTrue, 9.81 + 0.45 * sin(halfP) + 12.0 * sin(fullP), t)
            if (t % 200L == 0L) driftClf.ingestBarometerAltitude(450.0 + 0.85 * sin(PI * sec), t)
            if (t - lastStepMs >= 357L) { driftClf.ingestStepEvent(t); lastStepMs = t }
            if (t % 500L == 0L) {
                driftClf.ingestGnssSpeed(2.9, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                val mode = driftClf.classify(t)
                if (t == 10_000L) {
                    assertEquals("Rear-hip baseline must settle into RUN_WAIST_HIP before drift", PhoneCarriageMode.RUN_WAIST_HIP, mode)
                }
                if (t >= 10_000L && mode == PhoneCarriageMode.RUN_HANDHELD) falseHandheldTicks++
            }
        }
        assertFalse("110 deg drifted ROTVEC must unlatch worldZUseRotVec to 3D accGrav fallback", driftClf.isWorldZUsingRotVecForTest())
        assertEquals("Drifted ROTVEC + high yaw/gyro must cause 0 false RUN_HANDHELD flips", 0, falseHandheldTicks)
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, driftClf.currentMode)

        // 2. Schmitt deadband (0.86..0.92) zero chatter when ROTVEC offset ripples between 25..28 deg (cos 0.883..0.906)
        val schmittClf = PhoneCarriageClassifier()
        var latchFlips = 0
        var prevLatch = false
        for (t in 0L..10_000L step 20L) {
            val sec = t / 1000.0
            val offsetDeg = if (t < 3_000L) 0.0 else 26.5 + 1.5 * sin(2.0 * PI * 1.40 * sec)
            schmittClf.ingestRotationVector(quaternionFromEulerXDeg(offsetDeg), t)
            schmittClf.ingestAccelerometer(0.0, 0.0, 9.81 + 8.0 * sin(2.0 * PI * 2.80 * sec), t)
            val curr = schmittClf.isWorldZUsingRotVecForTest()
            if (t >= 3_500L && curr != prevLatch) latchFlips++
            prevLatch = curr
        }
        assertTrue("Aligned worldZUseRotVec must stay latched inside 0.86..0.92 deadband", schmittClf.isWorldZUsingRotVecForTest())
        assertEquals("worldZUseRotVec Schmitt deadband must have 0 chatter flips", 0, latchFlips)

        // 3. Outer WORLD_Z_ROTVEC_STALENESS_MS gate (ROTVEC-free stays false), > 2 s !rotFresh & > 500 ms gap LPF reset
        val rotFreeClf = PhoneCarriageClassifier()
        for (t in 0L..4_000L step 20L) {
            rotFreeClf.ingestAccelerometer(0.0, 0.0, 9.81 + 6.0 * sin(2.0 * PI * 2.80 * (t / 1000.0)), t)
        }
        assertFalse("ROTVEC-free stream must keep worldZUseRotVec false", rotFreeClf.isWorldZUsingRotVecForTest())

        // > 2 s ROTVEC dropout clears worldZUseRotVec; > 500 ms accel gap + 180 deg flip cleanly re-anchors accGrav/rotGrav
        for (t in 10_020L..12_600L step 20L) {
            schmittClf.ingestAccelerometer(0.0, 0.0, 9.81, t)
        }
        assertFalse("> 2 s !rotFresh dropout must clear worldZUseRotVec", schmittClf.isWorldZUsingRotVecForTest())
        val qFlip = quaternionFromEulerXDeg(180.0)
        for (t in 13_400L..16_000L step 20L) { // 800 ms > MAX_GAP_MS accel gap triggers LPF reset
            schmittClf.ingestRotationVector(qFlip, t)
            ingestWorldVerticalAccel(schmittClf, qFlip, 9.81, t)
        }
        assertTrue("> 500 ms accel gap + 180 deg re-orientation must reset LPFs and re-latch cleanly", schmittClf.isWorldZUsingRotVecForTest())

        // 4. PhoneCarriageModeScorer amplitude guard on subHarmonicRatio >= 0.30 + genuine extraction transition
        val lowAmpHighRatio = WorldZArmSwingFeatures(armSwingAmpMps2 = 1.10, stepAmpMps2 = 3.05, subHarmonicRatio = 0.36)
        val trueHandheldArm = WorldZArmSwingFeatures(armSwingAmpMps2 = 2.00, stepAmpMps2 = 5.55, subHarmonicRatio = 0.36)
        val scoreLowAmp = PhoneCarriageModeScorer.scoreRunWaistHip(
            o = null, yawResidualRms = 0.80, rawGyroRms = 1.6, baroStepRms = 0.6,
            stepFreqHz = 2.8, worldZArmSwing = lowAmpHighRatio, glanceCount = 0, allowGlanceTerm = true
        )
        val scoreHandheld = PhoneCarriageModeScorer.scoreRunWaistHip(
            o = null, yawResidualRms = 0.80, rawGyroRms = 1.6, baroStepRms = 0.6,
            stepFreqHz = 2.8, worldZArmSwing = trueHandheldArm, glanceCount = 0, allowGlanceTerm = true
        )
        assertTrue(
            "Low-amp (< 1.35 m/s^2) high-ratio worldZ must avoid -3.6 penalty (low=$scoreLowAmp vs hh=$scoreHandheld)",
            scoreLowAmp - scoreHandheld >= 1.9
        )

        // Genuine phone extraction after drifted waist-hip run transitions promptly to RUN_HANDHELD
        for (t in 36_020L..46_000L step 20L) {
            val sec = t / 1000.0
            val halfP = 2.0 * PI * 1.40 * sec
            val fullP = 2.0 * PI * 2.80 * sec
            val pitch = if (t in 36_200L..38_000L) 20.0 else 80.0 + 25.0 * sin(halfP)
            val rawGyro = if (t in 36_020L..36_500L) 6.5 else 2.8
            val q = quaternionFromEulerXDeg(pitch)
            driftClf.ingestRotationVector(q, t)
            driftClf.ingestGyro(1.60 * sin(halfP), rawGyro, t)
            ingestWorldVerticalAccel(driftClf, q, 9.81 + 5.2 * sin(halfP) + 11.8 * sin(fullP), t)
            if (t % 200L == 0L) driftClf.ingestBarometerAltitude(450.0 + 0.09 * sin(PI * sec), t)
            if (t - lastStepMs >= 357L) { driftClf.ingestStepEvent(t); lastStepMs = t }
            if (t % 500L == 0L) {
                driftClf.ingestGnssSpeed(2.9, bearingDeg = 90.0, accuracyMeters = 4.0, timestampMs = t)
                driftClf.classify(t)
            }
        }
        assertEquals("Genuine phone extraction must still transition promptly to RUN_HANDHELD", PhoneCarriageMode.RUN_HANDHELD, driftClf.currentMode)
    }

    // REQ-FIL-098.1 / TST-FIL-098.1: RUN_WAIST_HIP & RUN_BICEP_ARM barometric profile regularization and hierarchy
    @Tst("TST-FIL-098.1")
    @Test
    fun testRunningCarriageBaroProfileRegularizationAndHierarchy_tstFil098_1() {
        val wh = PhoneCarriageMode.RUN_WAIST_HIP.profile
        val ba = PhoneCarriageMode.RUN_BICEP_ARM.profile
        val hh = PhoneCarriageMode.RUN_HANDHELD.profile
        val hb = PhoneCarriageMode.BIKE_HANDLEBAR.profile
        val jb = PhoneCarriageMode.BIKE_JERSEY_BACK.profile
        val fp = PhoneCarriageMode.BIKE_FRONT_POCKET.profile

        // RUN_WAIST_HIP regularized baro parameters (7 s 1-Hz median atop BarometricBucketDispersion stride bucket)
        assertEquals(5, PhoneCarriageMode.RUN_WAIST_HIP.code)
        assertEquals(7, wh.baroMedianWindowSize)
        assertEquals(0.85, wh.baroMaxSlewRateMps, 1e-9)
        assertEquals(2.0, wh.rBaroM2, 1e-9)
        assertEquals(2.5, wh.ertsBaroVarianceM2, 1e-9)
        assertEquals(6.0, wh.gyroNoiseScale, 1e-9)
        assertEquals(1.25, wh.yawWindowSec, 1e-9)

        // RUN_BICEP_ARM regularized baro parameters
        assertEquals(6, PhoneCarriageMode.RUN_BICEP_ARM.code)
        assertEquals(7, ba.baroMedianWindowSize)
        assertEquals(0.85, ba.baroMaxSlewRateMps, 1e-9)
        assertEquals(1.5, ba.rBaroM2, 1e-9)
        assertEquals(1.5, ba.ertsBaroVarianceM2, 1e-9)
        assertEquals(25.0, ba.gyroNoiseScale, 1e-9)
        assertEquals(1.35, ba.yawWindowSec, 1e-9)

        // RUN_HANDHELD preserved
        assertEquals(7, PhoneCarriageMode.RUN_HANDHELD.code)
        assertEquals(7, hh.baroMedianWindowSize)
        assertEquals(0.8, hh.baroMaxSlewRateMps, 1e-9)
        assertEquals(1.5, hh.rBaroM2, 1e-9)
        assertEquals(1.5, hh.ertsBaroVarianceM2, 1e-9)

        // Physical variance hierarchy across exposed cycling vs body-mounted running vs cycling pockets
        assertTrue(hb.rBaroM2 < ba.rBaroM2 && ba.rBaroM2 <= hh.rBaroM2 && hh.rBaroM2 < wh.rBaroM2)
        assertTrue(hb.rBaroM2 < jb.rBaroM2 && jb.rBaroM2 < fp.rBaroM2)
        assertTrue(hb.ertsBaroVarianceM2 < jb.ertsBaroVarianceM2 && jb.ertsBaroVarianceM2 < fp.ertsBaroVarianceM2)
        assertEquals((-1..7).toList(), PhoneCarriageMode.entries.map { it.code })
    }

    @Tst("TST-FIL-103.1")
    @Test
    fun testSingleSpikeAndStaleGnssSilence_neverCommitUnestablishedBikeCarriage_tstFil103_1() {
        // 1. Single 4.5 m/s spike + 5 s GNSS silence on unestablished session never commits BIKE_*
        val singleClf = PhoneCarriageClassifier()
        singleClf.setSportContext(SportContextHint.UNKNOWN)
        singleClf.setStepDetectorRegistered(true)
        singleClf.ingestGnssSpeed(4.5, bearingDeg = 90.0, accuracyMeters = 10.0, timestampMs = 1_000L)
        for (t in 1_000L..6_000L step 100L) {
            singleClf.ingestRotationVector(quaternionFromEulerXDeg(5.0), t)
            singleClf.ingestGyro(0.05, 0.05, t)
            if (t % 500L == 0L) {
                val m = singleClf.classify(t)
                assertFalse("Single GNSS spike + silence must never commit BIKE_* at t=$t (was $m)", m.isCyclingMode())
            }
        }

        // 2. Mixed (0.5 m/s walking + single 5.5 m/s spike) -> mean=3.0 >= 2.0 but qualifyingCount=1 < 2 -> stays non-BIKE
        val mixedClf = PhoneCarriageClassifier()
        mixedClf.setSportContext(SportContextHint.UNKNOWN)
        mixedClf.setStepDetectorRegistered(true)
        for (t in 0L..5_000L step 100L) {
            val sec = t / 1000.0
            mixedClf.ingestRotationVector(quaternionFromEulerXDeg(76.0 + 18.0 * sin(2.0 * PI * 0.9 * sec)), t)
            mixedClf.ingestGyro(0.65 * sin(2.0 * PI * 0.9 * sec), 0.75, t)
            if (t % 1_000L == 0L) {
                mixedClf.ingestGnssSpeed(0.5, bearingDeg = 90.0, accuracyMeters = 10.0, timestampMs = t)
                mixedClf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.WALKING_TRANSITION, mixedClf.currentMode)
        mixedClf.ingestGnssSpeed(5.5, bearingDeg = 90.0, accuracyMeters = 10.0, timestampMs = 6_000L)
        for (t in 6_000L..9_500L step 500L) {
            mixedClf.ingestRotationVector(quaternionFromEulerXDeg(5.0), t)
            mixedClf.ingestGyro(0.20, 0.20, t)
            assertFalse("Mixed 0.5+5.5 m/s single spike must not flip WALKING_TRANSITION -> BIKE_*", mixedClf.classify(t).isCyclingMode())
        }

        // 3. Unestablished WALKING_TRANSITION -> BIKE_* enforces 4.0 s mountHysteresisMs for < 3 fresh cycling fixes
        //    (rejecting 2-spike urban flicker), while >= 3 consecutive fresh fixes commit cleanly in 2.0 s (REQ-FIL-053.2)
        val dwellClf = PhoneCarriageClassifier()
        dwellClf.setSportContext(SportContextHint.UNKNOWN)
        dwellClf.setStepDetectorRegistered(true)
        for (t in 0L..4_000L step 100L) {
            dwellClf.ingestRotationVector(quaternionFromEulerXDeg(75.0 + 16.0 * sin(2.0 * PI * 0.9 * (t / 1000.0))), t)
            dwellClf.ingestGyro(0.6, 0.7, t)
            if (t % 1_000L == 0L) { dwellClf.ingestGnssSpeed(1.0, 90.0, 8.0, t); dwellClf.classify(t) }
        }
        assertEquals(PhoneCarriageMode.WALKING_TRANSITION, dwellClf.currentMode)
        dwellClf.ingestGnssSpeed(4.5, 90.0, 8.0, 5_000L)
        dwellClf.ingestGnssSpeed(4.5, 90.0, 8.0, 6_000L)
        for (t in 5_000L..9_000L step 500L) {
            dwellClf.ingestRotationVector(quaternionFromEulerXDeg(5.0), t)
            dwellClf.ingestGyro(0.18, 0.18, t)
            assertFalse("2-spike flicker at t=$t must stay below 4.0 s WALK -> BIKE dwell", dwellClf.classify(t).isCyclingMode())
        }
        for (t in 11_000L..13_000L step 500L) {
            if (t % 1_000L == 0L) dwellClf.ingestGnssSpeed(4.5, 90.0, 8.0, t)
            dwellClf.ingestRotationVector(quaternionFromEulerXDeg(5.0), t)
            dwellClf.ingestGyro(0.18, 0.18, t)
            dwellClf.classify(t)
        }
        assertTrue(
            "3 consecutive fresh cycling fixes must commit BIKE_* after 2.0 s dwell (was ${dwellClf.currentMode})",
            dwellClf.currentMode.isCyclingMode()
        )

        // 4. Post-stop Doppler-zero slow walk (!quietImu + 1.0 Hz hardware steps) exits STATIONARY into WALKING_TRANSITION,
        //    while quietImu standstill stays STATIONARY
        val walkExitClf = PhoneCarriageClassifier()
        for (t in 0L..5_000L step 100L) {
            walkExitClf.ingestRotationVector(quaternionFromEulerXDeg(80.0), t)
            walkExitClf.ingestGyro(0.02, 0.02, t)
            if (t % 1_000L == 0L) { walkExitClf.ingestGnssSpeed(0.0, null, 8.0, t); walkExitClf.classify(t) }
        }
        assertEquals(PhoneCarriageMode.STATIONARY, walkExitClf.currentMode)
        var nextStepMs = 5_500L
        for (t in 5_100L..12_000L step 100L) {
            val sec = t / 1000.0
            walkExitClf.ingestRotationVector(quaternionFromEulerXDeg(76.0 + 14.0 * sin(2.0 * PI * 0.55 * sec)), t)
            walkExitClf.ingestGyro(0.55 * sin(2.0 * PI * 0.55 * sec), 0.60, t)
            if (t >= nextStepMs) { walkExitClf.ingestStepEvent(t); nextStepMs += 1_000L } // 1.0 Hz slow walk (60 spm)
            if (t % 1_000L == 0L) { walkExitClf.ingestGnssSpeed(0.0, null, 10.0, t); walkExitClf.classify(t) }
        }
        assertEquals("Non-quiet 1.0 Hz hardware walk at 0.0 m/s Doppler must exit STATIONARY -> WALKING_TRANSITION", PhoneCarriageMode.WALKING_TRANSITION, walkExitClf.currentMode)
    }

    @Tst("TST-FIL-103.2")
    @Test
    fun testNullEffectiveSpeedSlowWalkSteps_exitsStationaryIntoWalkingTransition_tstFil103_2() {
        // Indoor-to-outdoor exit with untrusted acc=30 m and stale >6 s GNSS outage (effectiveSpeed == null)
        // plus slow 1.0 Hz (60 spm, in [0.80, 1.15) Hz) hardware steps must exit STATIONARY -> WALKING_TRANSITION
        // instead of short-circuiting to UNKNOWN, while quiet IMU without steps stays STATIONARY.
        val clf = PhoneCarriageClassifier()
        for (t in 0L..5_000L step 100L) {
            clf.ingestRotationVector(quaternionFromEulerXDeg(80.0), t)
            clf.ingestGyro(0.02, 0.02, t)
            if (t % 1_000L == 0L) {
                clf.ingestGnssSpeed(0.0, null, 8.0, t)
                clf.classify(t)
            }
        }
        assertEquals(PhoneCarriageMode.STATIONARY, clf.currentMode)

        // Phase A: Untrusted acc=30 m GNSS (effectiveSpeed == null) with quiet IMU keeps STATIONARY
        for (t in 5_100L..8_000L step 100L) {
            clf.ingestRotationVector(quaternionFromEulerXDeg(80.0), t)
            clf.ingestGyro(0.02, 0.02, t)
            if (t % 1_000L == 0L) {
                clf.ingestGnssSpeed(0.0, null, 30.0, t)
                assertEquals(PhoneCarriageMode.STATIONARY, clf.classify(t))
            }
        }

        // Phase B: Slow 1.0 Hz walk with untrusted acc=30 m then stale GNSS outage (>6 s) exits STATIONARY cleanly
        var nextStepMs = 8_500L
        for (t in 8_100L..16_000L step 100L) {
            val sec = t / 1000.0
            clf.ingestRotationVector(quaternionFromEulerXDeg(76.0 + 14.0 * sin(2.0 * PI * 0.55 * sec)), t)
            clf.ingestGyro(0.55 * sin(2.0 * PI * 0.55 * sec), 0.60, t)
            if (t >= nextStepMs) {
                clf.ingestStepEvent(t)
                nextStepMs += 1_000L // 1.0 Hz (< 1.15 Hz, >= WALK_STEP_MIN_HZ = 0.80 Hz)
            }
            if (t in 9_000L..10_000L && t % 1_000L == 0L) {
                clf.ingestGnssSpeed(0.5, null, 30.0, t) // untrusted -> effectiveSpeed == null
            }
            if (t % 1_000L == 0L) clf.classify(t)
        }
        assertEquals(
            "Slow 1.0 Hz walk with effectiveSpeed == null must exit STATIONARY -> WALKING_TRANSITION",
            PhoneCarriageMode.WALKING_TRANSITION,
            clf.currentMode
        )
    }
}
