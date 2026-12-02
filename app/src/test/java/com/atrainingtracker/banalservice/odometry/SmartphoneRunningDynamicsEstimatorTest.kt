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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure-JVM unit tests for [SmartphoneRunningDynamicsEstimator] (`ATT-9970`, `REQ-FIL-067.1`–`.2`,
 * `TST-FIL-067.1`–`.2`).
 */
class SmartphoneRunningDynamicsEstimatorTest {

    companion object {
        private const val G_MPS2 = 9.80665
    }

    /**
     * Generates an exact spring-mass running vertical acceleration waveform:
     * `a_up(t) = A * sin(pi * phase / tc)` during stance `[0, tc]` and `0` (free fall) during flight `(tc, T]`,
     * where `A = pi * g * T / (2 * tc)` guarantees exact zero net impulse over each step `T`.
     */
    private fun springMassWorldUpMps2(tSec: Double, stepSec: Double, gctSec: Double): Double {
        val phase = tSec % stepSec
        return if (phase < gctSec) {
            val amplitude = (PI * G_MPS2 * stepSec) / (2.0 * gctSec)
            amplitude * sin(PI * phase / gctSec)
        } else {
            0.0
        }
    }

    /**
     * Analytical peak-to-trough vertical displacement (cm) of the exact spring-mass model above:
     * integrates `a_dyn = a_up - g` twice over one period `T` with zero-mean periodic velocity.
     */
    private fun analyticalSpringMassVoCm(stepSec: Double, gctSec: Double): Double {
        val n = 2_000
        val dt = stepSec / n
        val vel = DoubleArray(n + 1)
        for (k in 1..n) {
            val a0 = springMassWorldUpMps2((k - 1) * dt, stepSec, gctSec) - G_MPS2
            val a1 = springMassWorldUpMps2(k * dt, stepSec, gctSec) - G_MPS2
            vel[k] = vel[k - 1] + 0.5 * (a0 + a1) * dt
        }
        val meanV = vel.average()
        val pos = DoubleArray(n + 1)
        for (k in 1..n) {
            pos[k] = pos[k - 1] + 0.5 * ((vel[k - 1] - meanV) + (vel[k] - meanV)) * dt
        }
        return (pos.max() - pos.min()) * 100.0
    }

    /** Rotates a world-vertical vector `(0, 0, aUp)` into a tilted phone body frame given quaternion `q`. */
    private fun worldUpToBody(aUp: Double, qx: Double, qy: Double, qz: Double, qw: Double): Triple<Double, Double, Double> {
        val r20 = 2.0 * (qx * qz - qw * qy)
        val r21 = 2.0 * (qy * qz + qw * qx)
        val r22 = 1.0 - 2.0 * (qx * qx + qy * qy)
        return Triple(r20 * aUp, r21 * aUp, r22 * aUp)
    }

    @Test
    @Tst("TST-FIL-067.1")
    fun springMassRegimes_with4And3ElementRotVecAndMultiRate_trackAnalyticalVoAndGct() {
        val regimes = listOf(
            Triple(0.400, 0.290, 100.0), // 150 spm slow jog @ 100 Hz
            Triple(0.365, 0.250, 100.0), // 164 spm steady run @ 100 Hz
            Triple(0.320, 0.200, 100.0), // 188 spm tempo run @ 100 Hz
            Triple(0.365, 0.250, 50.0),  // 50 Hz Android hardware
            Triple(0.365, 0.250, 200.0)  // 200 Hz Android hardware
        )
        // Tilted phone in hip belt (pitch 35 deg, roll 25 deg)
        val pitch = Math.toRadians(35.0)
        val roll = Math.toRadians(25.0)
        val qx = sin(pitch / 2.0) * cos(roll / 2.0)
        val qy = cos(pitch / 2.0) * sin(roll / 2.0)
        val qz = -sin(pitch / 2.0) * sin(roll / 2.0)
        val qw = cos(pitch / 2.0) * cos(roll / 2.0)

        for ((idx, regime) in regimes.withIndex()) {
            val (stepSec, gctSec, fsHz) = regime
            val estimator = SmartphoneRunningDynamicsEstimator()
            val dtMs = (1_000.0 / fsHz).toLong()
            val totalSamples = (12.0 * fsHz).toInt()
            val use3ElemRotVec = (idx % 2 == 1)

            for (i in 0 until totalSamples) {
                val tsMs = i * dtMs
                if (i % 2 == 0) {
                    val rotArr = if (use3ElemRotVec) {
                        floatArrayOf(qx.toFloat(), qy.toFloat(), qz.toFloat())
                    } else {
                        floatArrayOf(qx.toFloat(), qy.toFloat(), qz.toFloat(), qw.toFloat())
                    }
                    estimator.onRotationVector(rotArr, tsMs)
                }
                val aUp = springMassWorldUpMps2(tsMs / 1_000.0, stepSec, gctSec)
                val (bx, by, bz) = worldUpToBody(aUp, qx, qy, qz, qw)
                estimator.onAccSample(bx, by, bz, tsMs, PhoneCarriageMode.RUN_WAIST_HIP)
            }

            val expectedVo = analyticalSpringMassVoCm(stepSec, gctSec).coerceIn(5.0, 13.0)
            val expectedGct = gctSec * 1_000.0
            val actualVo = estimator.latestVerticalOscillationCm
            val actualGct = estimator.latestGroundContactTimeMs
            assertNotNull("VO must be present for regime $regime", actualVo)
            assertNotNull("GCT must be present for regime $regime", actualGct)
            assertTrue(
                "VO $actualVo cm must track analytical $expectedVo cm within +/-1.0 cm (regime=$regime)",
                abs(actualVo!! - expectedVo) <= 1.0
            )
            assertTrue(
                "GCT $actualGct ms must track $expectedGct ms within +/-15 ms (regime=$regime)",
                abs(actualGct!! - expectedGct) <= 15.0
            )
        }
    }

    @Test
    @Tst("TST-FIL-067.1")
    fun absentAndStaleRotVec_fallBackCleanlyTo3dGravityLpf() {
        val estimator = SmartphoneRunningDynamicsEstimator()
        val pitch = Math.toRadians(50.0)
        val qx = sin(pitch / 2.0)
        val qw = cos(pitch / 2.0)

        // Feed initial ROTVEC at t=0, then let it go stale (> 2_000 ms) while running tilted
        estimator.onRotationVector(floatArrayOf(qx.toFloat(), 0f, 0f, qw.toFloat()), 0L)
        for (i in 0 until 1_200) {
            val tsMs = i * 10L
            val aUp = springMassWorldUpMps2(tsMs / 1_000.0, 0.365, 0.250)
            val (bx, by, bz) = worldUpToBody(aUp, qx, 0.0, 0.0, qw)
            estimator.onAccSample(bx, by, bz, tsMs, PhoneCarriageMode.RUN_WAIST_HIP)
        }

        val vo = estimator.latestVerticalOscillationCm
        val gct = estimator.latestGroundContactTimeMs
        assertNotNull("VO must survive stale ROTVEC fallback", vo)
        assertNotNull("GCT must survive stale ROTVEC fallback", gct)
        assertTrue("Fallback VO $vo cm must stay within physiological range", vo!! in 5.0..13.0)
        assertTrue("Fallback GCT $gct ms must track 250 ms within +/-20 ms", abs(gct!! - 250.0) <= 20.0)
    }

    @Test
    @Tst("TST-FIL-067.1")
    fun rateDropGapNonMonotonicNanAndStandstill_suppressOutputsSafely() {
        val voEvents = ArrayList<Double?>()
        val gctEvents = ArrayList<Double?>()
        val estimator = SmartphoneRunningDynamicsEstimator(
            onVerticalOscillation = voEvents::add,
            onGroundContactTime = gctEvents::add
        )

        // Warm up at 100 Hz in RUN_WAIST_HIP
        var tsMs = 0L
        for (i in 0 until 800) {
            tsMs = i * 10L
            val aUp = springMassWorldUpMps2(tsMs / 1_000.0, 0.365, 0.250)
            estimator.onAccSample(0.0, 0.0, aUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP)
        }
        assertNotNull(estimator.latestVerticalOscillationCm)
        assertNotNull(estimator.latestGroundContactTimeMs)

        // Non-finite and non-monotonic timestamps must be ignored without corrupting active estimates
        val voBeforeBad = estimator.latestVerticalOscillationCm
        estimator.onAccSample(Double.NaN, 0.0, G_MPS2, tsMs + 10L, PhoneCarriageMode.RUN_WAIST_HIP)
        estimator.onAccSample(0.0, Double.POSITIVE_INFINITY, G_MPS2, tsMs + 10L, PhoneCarriageMode.RUN_WAIST_HIP)
        estimator.onAccSample(0.0, 0.0, G_MPS2, tsMs, PhoneCarriageMode.RUN_WAIST_HIP)
        estimator.onAccSample(0.0, 0.0, G_MPS2, tsMs - 50L, PhoneCarriageMode.RUN_WAIST_HIP)
        assertEquals(voBeforeBad, estimator.latestVerticalOscillationCm)

        // > 500 ms gap before resampling clears active estimates and emits null
        tsMs += 800L
        estimator.onAccSample(0.0, 0.0, G_MPS2, tsMs, PhoneCarriageMode.RUN_WAIST_HIP)
        assertNull("Gap > 500 ms must clear VO", estimator.latestVerticalOscillationCm)
        assertNull("Gap > 500 ms must clear GCT", estimator.latestGroundContactTimeMs)
        assertNull(voEvents.last())
        assertNull(gctEvents.last())

        // Re-warm and verify < 40 Hz rate drop (50 ms = 20 Hz) suppresses outputs
        for (i in 1..800) {
            tsMs += 10L
            val aUp = springMassWorldUpMps2(tsMs / 1_000.0, 0.365, 0.250)
            estimator.onAccSample(0.0, 0.0, aUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP)
        }
        assertNotNull(estimator.latestVerticalOscillationCm)
        for (i in 1..40) {
            tsMs += 50L // 20 Hz -> avgDtMs climbs > 25 ms
            val aUp = springMassWorldUpMps2(tsMs / 1_000.0, 0.365, 0.250)
            estimator.onAccSample(0.0, 0.0, aUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP)
        }
        assertNull("< 40 Hz rate must suppress VO", estimator.latestVerticalOscillationCm)
        assertNull("< 40 Hz rate must suppress GCT", estimator.latestGroundContactTimeMs)

        // Re-warm and verify >= 2.5 s standstill clears outputs
        tsMs += 1_000L // reset gap
        for (i in 0 until 800) {
            tsMs += 10L
            val aUp = springMassWorldUpMps2(tsMs / 1_000.0, 0.365, 0.250)
            estimator.onAccSample(0.0, 0.0, aUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP)
        }
        assertNotNull(estimator.latestVerticalOscillationCm)
        for (i in 0 until 320) {
            tsMs += 10L
            estimator.onAccSample(0.0, 0.0, G_MPS2, tsMs, PhoneCarriageMode.RUN_WAIST_HIP)
        }
        assertNull("Standstill >= 2.5 s must clear VO", estimator.latestVerticalOscillationCm)
        assertNull("Standstill >= 2.5 s must clear GCT", estimator.latestGroundContactTimeMs)
    }

    @Test
    @Tst("TST-FIL-067.2")
    fun nonWaistHipModesAndWalkingCadence_strictlySuppressBothVoAndGct() {
        val blockedModes = PhoneCarriageMode.entries.filter { it != PhoneCarriageMode.RUN_WAIST_HIP }
        for (mode in blockedModes) {
            val voSeen = ArrayList<Double?>()
            val gctSeen = ArrayList<Double?>()
            val estimator = SmartphoneRunningDynamicsEstimator(
                onVerticalOscillation = voSeen::add,
                onGroundContactTime = gctSeen::add
            )
            for (i in 0 until 800) {
                val tsMs = i * 10L
                val aUp = springMassWorldUpMps2(tsMs / 1_000.0, 0.365, 0.250)
                estimator.onAccSample(0.0, 0.0, aUp, tsMs, mode)
            }
            assertEquals("Mode $mode must emit 0 VO values", 0, voSeen.count { it != null })
            assertEquals("Mode $mode must emit 0 GCT values", 0, gctSeen.count { it != null })
        }

        // Active RUN_WAIST_HIP -> RUN_HANDHELD must immediately emit null
        val voEvents = ArrayList<Double?>()
        val gctEvents = ArrayList<Double?>()
        val estimator = SmartphoneRunningDynamicsEstimator(
            onVerticalOscillation = voEvents::add,
            onGroundContactTime = gctEvents::add
        )
        for (i in 0 until 800) {
            val tsMs = i * 10L
            val aUp = springMassWorldUpMps2(tsMs / 1_000.0, 0.365, 0.250)
            estimator.onAccSample(0.0, 0.0, aUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP)
        }
        assertNotNull(estimator.latestVerticalOscillationCm)
        assertNotNull(estimator.latestGroundContactTimeMs)

        estimator.onCarriageModeChanged(PhoneCarriageMode.RUN_HANDHELD)
        assertNull(estimator.latestVerticalOscillationCm)
        assertNull(estimator.latestGroundContactTimeMs)
        assertNull(voEvents.last())
        assertNull(gctEvents.last())

        // Walking cadence (< 130 spm = 105 spm, stepSec = 0.571 s) in RUN_WAIST_HIP suppresses BOTH VO & GCT
        val walkVo = ArrayList<Double?>()
        val walkGct = ArrayList<Double?>()
        val walkEstimator = SmartphoneRunningDynamicsEstimator(
            onVerticalOscillation = walkVo::add,
            onGroundContactTime = walkGct::add
        )
        for (i in 0 until 1_000) {
            val tsMs = i * 10L
            val aUp = springMassWorldUpMps2(tsMs / 1_000.0, 0.571, 0.380)
            walkEstimator.onAccSample(0.0, 0.0, aUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, externalCadenceStepsPerMin = 105.0)
        }
        assertEquals("Walking < 130 spm must emit 0 VO values", 0, walkVo.count { it != null })
        assertEquals("Walking < 130 spm must emit 0 GCT values", 0, walkGct.count { it != null })

        // Low-amplitude road/bike bumps (~2 m/s^2, < 1.5 cm VO) even under transient RUN_WAIST_HIP emit 0 VO & 0 GCT
        val bumpVo = ArrayList<Double?>()
        val bumpGct = ArrayList<Double?>()
        val bumpEstimator = SmartphoneRunningDynamicsEstimator(
            onVerticalOscillation = bumpVo::add,
            onGroundContactTime = bumpGct::add
        )
        for (i in 0 until 800) {
            val tsMs = i * 10L
            val aUp = G_MPS2 + 1.8 * sin(2.0 * PI * 2.7 * (tsMs / 1_000.0))
            bumpEstimator.onAccSample(0.0, 0.0, aUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP)
        }
        assertEquals("Low-amplitude road bumps must emit 0 VO values", 0, bumpVo.count { it != null })
        assertEquals("Low-amplitude road bumps must emit 0 orphan GCT values", 0, bumpGct.count { it != null })
    }

    @Test
    @Tst("TST-FIL-067.1")
    fun dynamicTiltBeltSway_50HzRotVecBeforeAccAndLeadingRotVec_trackVoAndGctWithoutFallbackOscillation() {
        val stepSec = 0.365
        val gctSec = 0.250
        val expectedVo = analyticalSpringMassVoCm(stepSec, gctSec).coerceIn(5.0, 13.0)
        val expectedGct = gctSec * 1_000.0

        fun dynamicQuat(tSec: Double): DoubleArray {
            val pitch = Math.toRadians(30.0 + 25.0 * sin(2.0 * PI * 0.7 * tSec))
            val roll = Math.toRadians(15.0 + 25.0 * cos(2.0 * PI * 0.55 * tSec))
            val qx = sin(pitch / 2.0) * cos(roll / 2.0)
            val qy = cos(pitch / 2.0) * sin(roll / 2.0)
            val qz = -sin(pitch / 2.0) * sin(roll / 2.0)
            val qw = cos(pitch / 2.0) * cos(roll / 2.0)
            return doubleArrayOf(qx, qy, qz, qw)
        }

        // Case 1: 50 Hz (dt=20 ms) simultaneous ROTVEC-before-ACC under dynamic +/-25 deg belt sway
        // (odd 100 Hz resampled grid ticks satisfy gridTsMs < lastRotVecTsMs: 10<20, 30<40, ...)
        val est50Hz = SmartphoneRunningDynamicsEstimator()
        for (i in 0 until 600) {
            val tsMs = i * 20L
            val tSec = tsMs / 1_000.0
            val q = dynamicQuat(tSec)
            est50Hz.onRotationVector(floatArrayOf(q[0].toFloat(), q[1].toFloat(), q[2].toFloat(), q[3].toFloat()), tsMs)
            val aUp = springMassWorldUpMps2(tSec, stepSec, gctSec)
            val (bx, by, bz) = worldUpToBody(aUp, q[0], q[1], q[2], q[3])
            est50Hz.onAccSample(bx, by, bz, tsMs, PhoneCarriageMode.RUN_WAIST_HIP)
        }
        val vo50 = est50Hz.latestVerticalOscillationCm
        val gct50 = est50Hz.latestGroundContactTimeMs
        assertNotNull("50 Hz ROTVEC-before-ACC under dynamic tilt must emit VO", vo50)
        assertNotNull("50 Hz ROTVEC-before-ACC under dynamic tilt must emit GCT", gct50)
        assertTrue(
            "50 Hz dynamic-tilt VO $vo50 cm must track $expectedVo cm within +/-1.0 cm",
            abs(vo50!! - expectedVo) <= 1.0
        )
        assertTrue(
            "50 Hz dynamic-tilt GCT $gct50 ms must track $expectedGct ms within +/-15 ms",
            abs(gct50!! - expectedGct) <= 15.0
        )

        // Case 2: ROTVEC HAL timestamps leading ACC by +2..+10 ms (batched FIFO lead) + non-monotonic ROTVEC rejection
        val estLead = SmartphoneRunningDynamicsEstimator()
        for (i in 0 until 1_200) {
            val tsMs = i * 10L
            val tSec = tsMs / 1_000.0
            val q = dynamicQuat(tSec)
            val leadMs = 2L + (i % 9) // +2..+10 ms HAL lead ahead of ACC
            val rotTsMs = tsMs + leadMs
            estLead.onRotationVector(
                floatArrayOf(q[0].toFloat(), q[1].toFloat(), q[2].toFloat(), q[3].toFloat()),
                rotTsMs
            )
            // Inject stale/out-of-order ROTVEC with inverted bogus quaternion -> must be rejected by monotonic guard
            if (i > 10 && i % 7 == 0) {
                estLead.onRotationVector(floatArrayOf(1f, 0f, 0f, 0f), rotTsMs - 50L)
            }
            val aUp = springMassWorldUpMps2(tSec, stepSec, gctSec)
            val (bx, by, bz) = worldUpToBody(aUp, q[0], q[1], q[2], q[3])
            estLead.onAccSample(bx, by, bz, tsMs, PhoneCarriageMode.RUN_WAIST_HIP)
        }
        val voLead = estLead.latestVerticalOscillationCm
        val gctLead = estLead.latestGroundContactTimeMs
        assertNotNull("Leading-ROTVEC dynamic tilt must emit VO", voLead)
        assertNotNull("Leading-ROTVEC dynamic tilt must emit GCT", gctLead)
        assertTrue(
            "Leading-ROTVEC dynamic-tilt VO $voLead cm must track $expectedVo cm within +/-1.0 cm",
            abs(voLead!! - expectedVo) <= 1.0
        )
        assertTrue(
            "Leading-ROTVEC dynamic-tilt GCT $gctLead ms must track $expectedGct ms within +/-15 ms",
            abs(gctLead!! - expectedGct) <= 15.0
        )
    }
}
