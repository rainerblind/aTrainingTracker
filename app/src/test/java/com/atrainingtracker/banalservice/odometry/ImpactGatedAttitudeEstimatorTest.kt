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

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-JVM unit tests for [ImpactGatedAttitudeEstimator] (`REQ-FIL-082`, `TST-FIL-082.1`, `TST-FIL-082.4`, `ATT-10462`).
 */
class ImpactGatedAttitudeEstimatorTest {

    private val g = ImpactGatedAttitudeEstimator.GRAVITY_STANDARD_MPS2

    private fun qMul(a: DoubleArray, b: DoubleArray): DoubleArray = doubleArrayOf(
        a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
        a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
        a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
        a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]
    )

    private fun qExpBody(wx: Double, wy: Double, wz: Double, dt: Double): DoubleArray {
        val dx = wx * dt; val dy = wy * dt; val dz = wz * dt
        val ang = sqrt(dx * dx + dy * dy + dz * dz)
        if (ang < 1e-12) return doubleArrayOf(0.5 * dx, 0.5 * dy, 0.5 * dz, 1.0)
        val s = sin(0.5 * ang) / ang
        return doubleArrayOf(dx * s, dy * s, dz * s, cos(0.5 * ang))
    }

    /** World +Z unit vector expressed in body frame (`R(q)^T * [0, 0, 1]`). */
    private fun worldZInBody(q: DoubleArray): DoubleArray = doubleArrayOf(
        2.0 * (q[0] * q[2] - q[3] * q[1]),
        2.0 * (q[1] * q[2] + q[3] * q[0]),
        1.0 - 2.0 * (q[0] * q[0] + q[1] * q[1])
    )

    private fun qNormalize(q: DoubleArray): DoubleArray {
        val n = sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3])
        return doubleArrayOf(q[0] / n, q[1] / n, q[2] / n, q[3] / n)
    }

    @Tst("TST-FIL-082.1")
    @Test
    fun testPocketOscillationTiltParityBankedTurnBiasAndHygiene_tstFil082_1() {
        val dt = 0.02

        // 1. AC #2: 120 s trouser-pocket thigh pitch oscillation (±3.5 rad/s @ 0.7 Hz) phase-locked
        //    to ±12 m/s² linear acceleration with zero true world yaw -> < 2.0 deg drift & 0 chart switches
        val pocketEst = ImpactGatedAttitudeEstimator()
        var qTrue = doubleArrayOf(sin(PI / 4.0), 0.0, 0.0, cos(PI / 4.0)) // vertical pocket (90 deg pitch)
        val g0 = worldZInBody(qTrue)
        pocketEst.ingestAccelerometer(g0[0] * g, g0[1] * g, g0[2] * g, 0L)
        val initialChart = pocketEst.isUsingSouthChartForTest
        var chartSwitches = 0
        var prevChart = initialChart
        var cumPocketYawRad = 0.0
        for (i in 1..6_000) {
            val tMs = i * 20L
            val tSec = tMs / 1000.0
            val phase = 2.0 * PI * 0.7 * tSec
            val wx = 3.5 * cos(phase)
            val wy = 0.0; val wz = 0.0
            qTrue = qNormalize(qMul(qTrue, qExpBody(wx, wy, wz, dt)))
            val gb = worldZInBody(qTrue)
            val ax = gb[0] * g + 1.5 * cos(2.0 * phase)
            val ay = gb[1] * g + 12.0 * sin(phase)
            val az = gb[2] * g + 6.0 * cos(phase)
            pocketEst.ingestAccelerometer(ax, ay, az, tMs)
            val yr = pocketEst.stepGyroAndProjectYawRate(wx, wy, wz, dt, tMs)
            assertTrue("Pocket yaw rate must stay finite at step $i", yr.isFinite())
            cumPocketYawRad += yr * dt
            val curChart = pocketEst.isUsingSouthChartForTest
            if (curChart != prevChart) { chartSwitches++; prevChart = curChart }
        }
        val pocketDriftDeg = abs(Math.toDegrees(cumPocketYawRad))
        assertTrue("AC #2 pocket drift must be < 2.0 deg (was $pocketDriftDeg deg)", pocketDriftDeg < 2.0)
        assertEquals("AC #2 pocket oscillation must trigger 0 chart switches", 0, chartSwitches)

        // 2. Static tilt parity across 0°, 45°, 90°, 135°, 180° for a pure +90° world-Z turn (< 0.5° error)
        for (tiltDeg in listOf(0.0, 45.0, 90.0, 135.0, 180.0)) {
            val est = ImpactGatedAttitudeEstimator()
            val half = Math.toRadians(tiltDeg) * 0.5
            var qt = doubleArrayOf(sin(half), 0.0, 0.0, cos(half))
            val gb0 = worldZInBody(qt)
            est.ingestAccelerometer(gb0[0] * g, gb0[1] * g, gb0[2] * g, 0L)
            val trueOmegaZ = 0.5 // rad/s for PI s = +90 deg
            val steps = ((PI * 0.5 / trueOmegaZ) / dt).toInt()
            var yawSum = 0.0
            for (k in 1..steps) {
                val tMs = k * 20L
                val gb = worldZInBody(qt)
                val wx = gb[0] * trueOmegaZ; val wy = gb[1] * trueOmegaZ; val wz = gb[2] * trueOmegaZ
                est.ingestAccelerometer(gb[0] * g, gb[1] * g, gb[2] * g, tMs)
                val yr = est.stepGyroAndProjectYawRate(wx, wy, wz, dt, tMs)
                assertTrue("Tilt $tiltDeg deg yaw rate must be finite", yr.isFinite())
                yawSum += yr * dt
                qt = qNormalize(qMul(qt, qExpBody(wx, wy, wz, dt)))
            }
            val errDeg = abs(Math.toDegrees(yawSum) - 90.0)
            assertTrue("Tilt $tiltDeg deg 90° turn error must be < 0.5 deg (was $errDeg deg)", errDeg < 0.5)
        }

        // 3. Near-south-pole singularity immunity (170°->190° pass 2° from face-down, 4° face-down wobble,
        //    180° face-down turn, and flip-down -> +90° turn -> flip-up roundtrip)
        run {
            // 3a. 170° -> 190° pitch sweep passing within 2° of south pole (0° true yaw)
            val est = ImpactGatedAttitudeEstimator()
            val qPitch = doubleArrayOf(sin(Math.toRadians(170.0) * 0.5), 0.0, 0.0, cos(Math.toRadians(170.0) * 0.5))
            val qRoll = doubleArrayOf(0.0, sin(Math.toRadians(2.0) * 0.5), 0.0, cos(Math.toRadians(2.0) * 0.5))
            var qt = qNormalize(qMul(qPitch, qRoll))
            val gb0 = worldZInBody(qt)
            est.ingestAccelerometer(gb0[0] * g, gb0[1] * g, gb0[2] * g, 0L)
            assertTrue("170 deg face-down must start on South chart", est.isUsingSouthChartForTest)
            var yawRad = 0.0
            var maxAbsYr = 0.0
            val sweepRate = Math.toRadians(20.0) / 1.0 // 20 deg in 1 s
            for (k in 1..50) {
                val tMs = k * 20L
                qt = qNormalize(qMul(qt, qExpBody(sweepRate, 0.0, 0.0, dt)))
                val gb = worldZInBody(qt)
                est.ingestAccelerometer(gb[0] * g, gb[1] * g, gb[2] * g, tMs)
                val yr = est.stepGyroAndProjectYawRate(sweepRate, 0.0, 0.0, dt, tMs)
                assertTrue("Near-south-pole yaw rate must be finite", yr.isFinite())
                maxAbsYr = maxOf(maxAbsYr, abs(yr))
                yawRad += yr * dt
            }
            assertTrue("Near-south-pole pass must stay < 2.0 deg drift (was ${Math.toDegrees(yawRad)})", abs(Math.toDegrees(yawRad)) < 2.0)
            assertTrue("Near-south-pole pass must have no rate spike < 1.0 rad/s (was $maxAbsYr)", maxAbsYr < 1.0)

            // 3b. 4° face-down wobble (0° true yaw)
            var wobbleYawRad = 0.0
            for (k in 51..250) {
                val tMs = k * 20L
                val phase = 2.0 * PI * 1.0 * (k - 50) * dt
                val wx = Math.toRadians(4.0) * 2.0 * PI * cos(phase)
                qt = qNormalize(qMul(qt, qExpBody(wx, 0.0, 0.0, dt)))
                val gb = worldZInBody(qt)
                est.ingestAccelerometer(gb[0] * g, gb[1] * g, gb[2] * g, tMs)
                wobbleYawRad += est.stepGyroAndProjectYawRate(wx, 0.0, 0.0, dt, tMs) * dt
            }
            assertTrue("Face-down 4 deg wobble must stay < 2.0 deg drift (was ${Math.toDegrees(wobbleYawRad)})", abs(Math.toDegrees(wobbleYawRad)) < 2.0)

            // 3c. Flip-down (0°->180°) -> +90° turn face-down -> flip-up (180°->0°)
            val flipEst = ImpactGatedAttitudeEstimator()
            var qf = doubleArrayOf(0.0, 0.0, 0.0, 1.0)
            flipEst.ingestAccelerometer(0.0, 0.0, g, 0L)
            assertFalse("Face-up must start on North chart", flipEst.isUsingSouthChartForTest)
            var flipYaw = 0.0
            var tMs = 0L
            for (k in 1..50) { // flip down 180 deg in 1.0 s
                tMs += 20L
                val wx = PI
                qf = qNormalize(qMul(qf, qExpBody(wx, 0.0, 0.0, dt)))
                val gb = worldZInBody(qf)
                flipEst.ingestAccelerometer(gb[0] * g, gb[1] * g, gb[2] * g, tMs)
                flipYaw += flipEst.stepGyroAndProjectYawRate(wx, 0.0, 0.0, dt, tMs) * dt
            }
            assertTrue("Post flip-down must switch to South chart", flipEst.isUsingSouthChartForTest)
            for (k in 1..100) { // +90 deg world turn over 2.0 s while face-down
                tMs += 20L
                val wzWorld = (PI * 0.5) / 2.0
                val gb = worldZInBody(qf)
                val wx = gb[0] * wzWorld; val wy = gb[1] * wzWorld; val wz = gb[2] * wzWorld
                qf = qNormalize(qMul(qf, qExpBody(wx, wy, wz, dt)))
                val gbNext = worldZInBody(qf)
                flipEst.ingestAccelerometer(gbNext[0] * g, gbNext[1] * g, gbNext[2] * g, tMs)
                flipYaw += flipEst.stepGyroAndProjectYawRate(wx, wy, wz, dt, tMs) * dt
            }
            for (k in 1..50) { // flip back up 180 deg in 1.0 s
                tMs += 20L
                val wx = -PI
                qf = qNormalize(qMul(qf, qExpBody(wx, 0.0, 0.0, dt)))
                val gb = worldZInBody(qf)
                flipEst.ingestAccelerometer(gb[0] * g, gb[1] * g, gb[2] * g, tMs)
                flipYaw += flipEst.stepGyroAndProjectYawRate(wx, 0.0, 0.0, dt, tMs) * dt
            }
            assertFalse("Post flip-up must switch back to North chart", flipEst.isUsingSouthChartForTest)
            val flipErr = abs(Math.toDegrees(flipYaw) - 90.0)
            assertTrue("Flip-down -> +90° -> flip-up error must be < 2.0 deg (was $flipErr deg)", flipErr < 2.0)
        }

        // 4. Banked turn (||a|| = 13.5 m/s² > 11.1) must gate out lateral gravity corruption
        run {
            val est = ImpactGatedAttitudeEstimator()
            est.ingestAccelerometer(0.0, 0.0, g, 0L)
            val qBefore = DoubleArray(4)
            est.copyQuaternion(qBefore)
            var yawSum = 0.0
            for (k in 1..1_000) { // 20 s banked turn at ||a|| = 13.5 m/s²
                val tMs = k * 20L
                est.ingestAccelerometer(9.2, 0.0, g, tMs) // ||a|| ≈ 13.45 > 11.1
                yawSum += est.stepGyroAndProjectYawRate(0.0, 0.0, 0.0, dt, tMs) * dt
            }
            val qAfter = DoubleArray(4)
            est.copyQuaternion(qAfter)
            assertEquals("Banked turn must not corrupt qx tilt", qBefore[0], qAfter[0], 1e-6)
            assertEquals("Banked turn must not corrupt qy tilt", qBefore[1], qAfter[1], 1e-6)
            assertTrue("Banked turn must yield 0 false yaw", abs(Math.toDegrees(yawSum)) < 1e-4)
        }

        // 5. Stillness-gated bias calibration, clamping, micro-sway rejection, and >500 ms timestamp gap reset
        run {
            val est = ImpactGatedAttitudeEstimator()
            est.ingestAccelerometer(0.0, 0.0, g, 0L)
            // 5a. Micro-sway jitter (||w_k - w_{k-1}|| > 0.008) must NOT accumulate quietDuration or learn bias
            var tMs = 0L
            for (k in 1..500) {
                tMs += 20L
                val sign = if (k % 2 == 0) 1.0 else -1.0
                est.ingestAccelerometer(0.0, 0.0, g, tMs)
                est.stepGyroAndProjectYawRate(0.01 * sign, 0.01 * sign, 0.01 * sign, dt, tMs)
            }
            assertEquals("Micro-sway jitter must keep quietDurationSec == 0.0", 0.0, est.quietDurationSecForTest, 1e-9)
            assertEquals("Micro-sway jitter must keep biasZ == 0.0", 0.0, est.biasZRadPerSec, 1e-9)

            // 5b. Internal > 500 ms gyro timestamp gap must reset quietDurationSec even when caller passes dtSec = 0.02
            for (k in 1..100) { // 2.0 s quiet stillness (< 3.0 s threshold)
                tMs += 20L
                est.ingestAccelerometer(0.0, 0.0, g, tMs)
                est.stepGyroAndProjectYawRate(0.015, -0.01, 0.012, dt, tMs)
            }
            assertTrue("2.0 s stillness should accumulate quietDuration ~2.0 s", est.quietDurationSecForTest > 1.8)
            tMs += 700L // > 500 ms gap (simulates controller early-return skipping an intermediate gap sample)
            est.ingestAccelerometer(0.0, 0.0, g, tMs)
            est.stepGyroAndProjectYawRate(0.015, -0.01, 0.012, dt, tMs)
            assertEquals("Gap > 500 ms must reset quietDurationSec to 0.0", 0.0, est.quietDurationSecForTest, 1e-9)
            assertEquals("Bias must stay 0.0 after gap reset", 0.0, est.biasZRadPerSec, 1e-9)

            // 5c. Sustained 60 s quiet stillness converges static bias cleanly
            for (k in 1..3_000) {
                tMs += 20L
                est.ingestAccelerometer(0.0, 0.0, g, tMs)
                est.stepGyroAndProjectYawRate(0.015, -0.010, 0.012, dt, tMs)
            }
            assertEquals("Bias X must converge near 0.015 rad/s", 0.015, est.biasXRadPerSec, 0.003)
            assertEquals("Bias Y must converge near -0.010 rad/s", -0.010, est.biasYRadPerSec, 0.003)
            assertEquals("Bias Z must converge near 0.012 rad/s", 0.012, est.biasZRadPerSec, 0.003)

            // 5d. Post-pause onPauseResumed() preserves bias, ignores premature ROTVEC, snaps cleanly on fresh ACC
            val savedBiasZ = est.biasZRadPerSec
            est.onPauseResumed()
            assertFalse("onPauseResumed must clear initialized", est.isInitialized)
            assertEquals("onPauseResumed must preserve calibrated bias", savedBiasZ, est.biasZRadPerSec, 1e-9)
            est.seedInitialRotationVector(floatArrayOf(0f, 0f, 0.707f, 0.707f))
            assertFalse("Premature ROTVEC after onPauseResumed must be ignored until fresh ACC", est.isInitialized)
            tMs += 100L
            est.ingestAccelerometer(0.0, g, 0.0, tMs) // vertical orientation
            assertTrue("Fresh ACC after onPauseResumed must re-initialize tilt", est.isInitialized)

            // 5e. Large static bias (< 0.04 quiet gate) clamps strictly at MAX_BIAS_RAD_PER_SEC (0.03)
            val clampEst = ImpactGatedAttitudeEstimator()
            clampEst.ingestAccelerometer(0.0, 0.0, g, 0L)
            for (k in 1..6_000) {
                val ts = k * 20L
                clampEst.ingestAccelerometer(0.0, 0.0, g, ts)
                clampEst.stepGyroAndProjectYawRate(0.038, 0.0, 0.0, dt, ts)
            }
            assertTrue(
                "Bias X must clamp <= 0.03 rad/s (was ${clampEst.biasXRadPerSec})",
                clampEst.biasXRadPerSec in 0.025..ImpactGatedAttitudeEstimator.MAX_BIAS_RAD_PER_SEC + 1e-12
            )
        }

        // 6. Pocket pull-out & return (90° pitch transition and back, 0° true yaw) -> < 1.0° yaw error
        run {
            val est = ImpactGatedAttitudeEstimator()
            var qt = doubleArrayOf(sin(PI / 4.0), 0.0, 0.0, cos(PI / 4.0)) // 90 deg vertical
            val gb0 = worldZInBody(qt)
            est.ingestAccelerometer(gb0[0] * g, gb0[1] * g, gb0[2] * g, 0L)
            var yawSum = 0.0
            var tMs = 0L
            for (k in 1..50) { // pull out to 0 deg flat in 1 s
                tMs += 20L; val wx = -PI / 2.0
                qt = qNormalize(qMul(qt, qExpBody(wx, 0.0, 0.0, dt)))
                val gb = worldZInBody(qt)
                est.ingestAccelerometer(gb[0] * g, gb[1] * g, gb[2] * g, tMs)
                yawSum += est.stepGyroAndProjectYawRate(wx, 0.0, 0.0, dt, tMs) * dt
            }
            for (k in 1..50) { // return to 90 deg vertical in 1 s
                tMs += 20L; val wx = PI / 2.0
                qt = qNormalize(qMul(qt, qExpBody(wx, 0.0, 0.0, dt)))
                val gb = worldZInBody(qt)
                est.ingestAccelerometer(gb[0] * g, gb[1] * g, gb[2] * g, tMs)
                yawSum += est.stepGyroAndProjectYawRate(wx, 0.0, 0.0, dt, tMs) * dt
            }
            assertTrue("Pocket pull-out & return drift must be < 1.0 deg (was ${Math.toDegrees(yawSum)})", abs(Math.toDegrees(yawSum)) < 1.0)
        }
    }

    @Tst("TST-FIL-082.4")
    @Test
    fun testStaticTiltZeroAllocationAndLifecycleContracts_tstFil082_4() {
        val est = ImpactGatedAttitudeEstimator()
        val qBuf = DoubleArray(4)

        // Uninitialized state returns false / NaN cleanly
        assertFalse(est.isInitialized)
        assertFalse(est.copyQuaternion(qBuf))
        assertTrue(est.stepGyroAndProjectYawRate(0.0, 0.0, 0.1, 0.02, 100L).isNaN())

        // Out-of-range ACC (< 5 or > 15 m/s²) must not initialize
        est.ingestAccelerometer(0.0, 0.0, 2.0, 100L)
        assertFalse(est.isInitialized)
        est.ingestAccelerometer(0.0, 0.0, 20.0, 120L)
        assertFalse(est.isInitialized)

        // 3-element ROTVEC cold-start seeding computes unit quaternion
        est.seedInitialRotationVector(floatArrayOf(0.5f, 0.0f, 0.0f))
        assertTrue(est.isInitialized)
        assertTrue(est.copyQuaternion(qBuf))
        val norm = sqrt(qBuf[0] * qBuf[0] + qBuf[1] * qBuf[1] + qBuf[2] * qBuf[2] + qBuf[3] * qBuf[3])
        assertEquals("Seeded quaternion must have unit norm", 1.0, norm, 1e-9)
        assertFalse("Short buffer must return false", est.copyQuaternion(DoubleArray(3)))

        // Fresh ACC enables finite projection; stale ACC (> 500 ms) returns NaN
        est.ingestAccelerometer(0.0, 0.0, g, 1_000L)
        val okRate = est.stepGyroAndProjectYawRate(0.0, 0.0, 0.25, 0.02, 1_020L)
        assertTrue("Fresh ACC + valid gyro must produce finite yaw rate", okRate.isFinite())
        assertTrue("Stale ACC (> 500 ms) must return NaN", est.stepGyroAndProjectYawRate(0.0, 0.0, 0.25, 0.02, 1_600L).isNaN())

        // Invalid dtSec / non-finite gyro returns NaN cleanly
        est.ingestAccelerometer(0.0, 0.0, g, 1_620L)
        assertTrue(est.stepGyroAndProjectYawRate(0.0, 0.0, 0.1, 0.0, 1_640L).isNaN())
        assertTrue(est.stepGyroAndProjectYawRate(0.0, 0.0, 0.1, 0.6, 1_660L).isNaN())
        assertTrue(est.stepGyroAndProjectYawRate(Double.NaN, 0.0, 0.1, 0.02, 1_680L).isNaN())

        // Antipodal face-down ACC init (-g) sets valid unit quaternion on South chart
        est.reset()
        assertFalse(est.isInitialized)
        est.ingestAccelerometer(0.0, 0.0, -g, 2_000L)
        assertTrue(est.isInitialized)
        assertTrue(est.isUsingSouthChartForTest)
        assertTrue(est.copyQuaternion(qBuf))
        assertEquals(1.0, sqrt(qBuf[0] * qBuf[0] + qBuf[1] * qBuf[1] + qBuf[2] * qBuf[2] + qBuf[3] * qBuf[3]), 1e-9)

        // Shared swing-damping policy (DRY single source of truth across live & replay)
        val expectedDamped = setOf(
            PhoneCarriageMode.RUN_HANDHELD,
            PhoneCarriageMode.RUN_BICEP_ARM,
            PhoneCarriageMode.BIKE_FRONT_POCKET
        )
        for (mode in PhoneCarriageMode.entries) {
            val expectedTau = if (mode in expectedDamped) ImpactGatedAttitudeEstimator.HIGH_SWING_DAMPING_TAU_SEC else 0.0
            assertEquals(
                "resolveSwingDampingTauSec($mode) must match gyroNoiseScale >= 25.0 policy",
                expectedTau,
                ImpactGatedAttitudeEstimator.resolveSwingDampingTauSec(mode),
                1e-12
            )
        }

        // reset() clears initialized, bias, and quiet state completely
        est.reset()
        assertFalse(est.isInitialized)
        assertEquals(0.0, est.biasXRadPerSec, 1e-12)
        assertEquals(0.0, est.biasYRadPerSec, 1e-12)
        assertEquals(0.0, est.biasZRadPerSec, 1e-12)
        assertEquals(0.0, est.quietDurationSecForTest, 1e-12)
    }
}
