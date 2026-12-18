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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure-JVM unit tests for [SmartphoneRunningDynamicsEstimator] (`ATT-9970`, `ATT-10361`, `ATT-10480`,
 * `REQ-FIL-067.1`–`.2`, `REQ-FIL-079.1`–`.2`, `REQ-FIL-087.1`–`.2`, `TST-FIL-067.1`–`.2`,
 * `TST-FIL-079.1`–`.2`, `TST-FIL-087.1`–`.2`).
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

    @Test
    @Tst("TST-FIL-079.1")
    fun driftedRotVecAhrs_fallsBackTo3dGravityLpfWhileDynamicBeltSwayStaysRotVecActive_tstFil079_1() {
        val stepSec = 0.365
        val gctSec = 0.250
        val expectedVo = analyticalSpringMassVoCm(stepSec, gctSec).coerceIn(5.0, 13.0)
        val expectedGct = gctSec * 1_000.0
        fun pitchQuat(deg: Double): DoubleArray {
            val h = Math.toRadians(deg) * 0.5
            return doubleArrayOf(sin(h), 0.0, 0.0, cos(h))
        }

        // 1. Direct Schmitt-trigger deadband verification (enter cos>=0.95 & dcErr<=0.15; exit cos<0.92 || dcErr>0.18)
        assertFalse(
            "Unlatched cos=0.935 inside deadband must stay false",
            SmartphoneRunningDynamicsDsp.updateRotVecAlignmentLatch(false, 0.0, sin(Math.toRadians(20.8)), cos(Math.toRadians(20.8)), 0.0, 0.0, G_MPS2, G_MPS2)
        )
        assertTrue(
            "Unlatched cos=0.96 & dcErr=0.05 must latch true",
            SmartphoneRunningDynamicsDsp.updateRotVecAlignmentLatch(false, 0.0, sin(Math.toRadians(16.0)), cos(Math.toRadians(16.0)), 0.0, 0.0, G_MPS2, G_MPS2 * 1.05)
        )
        assertTrue(
            "Latched cos=0.935 & dcErr=0.16 inside deadband must hold true without chatter",
            SmartphoneRunningDynamicsDsp.updateRotVecAlignmentLatch(true, 0.0, sin(Math.toRadians(20.8)), cos(Math.toRadians(20.8)), 0.0, 0.0, G_MPS2, G_MPS2 * 1.16)
        )
        assertFalse(
            "Latched cos=0.91 below exit floor must unlatch false",
            SmartphoneRunningDynamicsDsp.updateRotVecAlignmentLatch(true, 0.0, sin(Math.toRadians(24.5)), cos(Math.toRadians(24.5)), 0.0, 0.0, G_MPS2, G_MPS2)
        )
        assertFalse(
            "Latched dcErr=0.19 above exit ceiling must unlatch false",
            SmartphoneRunningDynamicsDsp.updateRotVecAlignmentLatch(true, 0.0, 0.0, 1.0, 0.0, 0.0, G_MPS2, G_MPS2 * 1.19)
        )
        assertFalse(
            "Low gravity norm / non-finite must return false",
            SmartphoneRunningDynamicsDsp.updateRotVecAlignmentLatch(true, 0.0, 0.0, 1.0, 0.0, 0.0, 2.0, Double.NaN)
        )

        // 2. Drifted (65 deg -> 110 deg inverted) hardware ROTVEC falls back cleanly to 3D gravity LPF
        val driftedEst = SmartphoneRunningDynamicsEstimator()
        val qTrue = pitchQuat(25.0)
        for (i in 0 until 1_200) {
            val tsMs = i * 10L
            val driftDeg = if (i < 600) 90.0 else 135.0 // 65 deg & 110 deg off true 25 deg
            val qDrift = pitchQuat(driftDeg)
            driftedEst.onRotationVector(qDrift[0], qDrift[1], qDrift[2], qDrift[3], tsMs)
            val aUp = springMassWorldUpMps2(tsMs / 1_000.0, stepSec, gctSec)
            val (bx, by, bz) = worldUpToBody(aUp, qTrue[0], qTrue[1], qTrue[2], qTrue[3])
            driftedEst.onAccSample(bx, by, bz, tsMs, PhoneCarriageMode.RUN_WAIST_HIP)
        }
        assertFalse("65-110 deg drifted ROTVEC must unlatch to 3D gravity LPF", driftedEst.isRotVecAlignedForTest())
        val driftVo = requireNotNull(driftedEst.latestVerticalOscillationCm) { "Drifted ROTVEC fallback must emit VO" }
        val driftGct = requireNotNull(driftedEst.latestGroundContactTimeMs) { "Drifted ROTVEC fallback must emit GCT" }
        assertTrue("Drifted-ROTVEC fallback VO $driftVo must track $expectedVo +/-1.0 cm", abs(driftVo - expectedVo) <= 1.0)
        assertTrue("Drifted-ROTVEC fallback GCT $driftGct must track $expectedGct +/-15 ms", abs(driftGct - expectedGct) <= 15.0)

        // 3. Boundary ripple inside 0.92..0.95 deadband exhibits zero chatter once latched
        val rippleEst = SmartphoneRunningDynamicsEstimator()
        var latchFlips = 0
        var prevLatch = false
        for (i in 0 until 1_000) {
            val tsMs = i * 10L
            val offsetDeg = if (i < 400) 0.0 else 20.5 + 0.8 * sin(2.0 * PI * 2.74 * (tsMs / 1_000.0)) // cos ~ 0.932..0.941
            val q = pitchQuat(offsetDeg)
            rippleEst.onRotationVector(q[0], q[1], q[2], q[3], tsMs)
            val aUp = springMassWorldUpMps2(tsMs / 1_000.0, stepSec, gctSec)
            rippleEst.onAccSample(0.0, 0.0, aUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP)
            val currLatch = rippleEst.isRotVecAlignedForTest()
            if (i >= 450 && currLatch != prevLatch) latchFlips++
            prevLatch = currLatch
        }
        assertTrue("Aligned stream must stay latched inside 0.92..0.95 deadband", rippleEst.isRotVecAlignedForTest())
        assertEquals("Schmitt deadband must exhibit 0 boundary chatter flips", 0, latchFlips)

        // 4. Complete LPF reset hygiene across carriage re-pocketing (resetStreamState) & > 2 s !rotFresh dropout
        val resetEst = SmartphoneRunningDynamicsEstimator()
        for (i in 0 until 600) {
            val tsMs = i * 10L
            resetEst.onRotationVector(0.0, 0.0, 0.0, 1.0, tsMs)
            resetEst.onAccSample(0.0, 0.0, springMassWorldUpMps2(tsMs / 1_000.0, stepSec, gctSec), tsMs, PhoneCarriageMode.RUN_WAIST_HIP)
        }
        assertTrue("Warmup aligned stream must latch ROTVEC", resetEst.isRotVecAlignedForTest())
        resetEst.onCarriageModeChanged(PhoneCarriageMode.STATIONARY)
        assertFalse("Leaving RUN_WAIST_HIP must reset useRotVecAligned via resetStreamState()", resetEst.isRotVecAlignedForTest())
        // Re-pocket upside-down (180 deg) with matching ROTVEC -> clean immediate re-anchor without opposite-sign LPF lag
        val qFlip = pitchQuat(180.0)
        for (i in 700 until 1_400) {
            val tsMs = i * 10L
            resetEst.onRotationVector(qFlip[0], qFlip[1], qFlip[2], qFlip[3], tsMs)
            val aUp = springMassWorldUpMps2(tsMs / 1_000.0, stepSec, gctSec)
            val (bx, by, bz) = worldUpToBody(aUp, qFlip[0], qFlip[1], qFlip[2], qFlip[3])
            resetEst.onAccSample(bx, by, bz, tsMs, PhoneCarriageMode.RUN_WAIST_HIP)
        }
        assertTrue("Upside-down re-pocketing after resetStreamState() must re-latch ROTVEC", resetEst.isRotVecAlignedForTest())
        val rePocketVo = requireNotNull(resetEst.latestVerticalOscillationCm)
        assertTrue("Re-pocketed VO $rePocketVo must track $expectedVo +/-1.0 cm", abs(rePocketVo - expectedVo) <= 1.0)
        // Drop ROTVEC > 2_000 ms -> !rotFresh must clear latch and keep estimating via 3D gravity LPF
        for (i in 1_400 until 1_900) {
            val tsMs = i * 10L
            val aUp = springMassWorldUpMps2(tsMs / 1_000.0, stepSec, gctSec)
            val (bx, by, bz) = worldUpToBody(aUp, qFlip[0], qFlip[1], qFlip[2], qFlip[3])
            resetEst.onAccSample(bx, by, bz, tsMs, PhoneCarriageMode.RUN_WAIST_HIP)
        }
        assertFalse("> 2 s !rotFresh dropout must clear useRotVecAligned", resetEst.isRotVecAlignedForTest())
        assertNotNull("> 2 s !rotFresh fallback must keep emitting VO", resetEst.latestVerticalOscillationCm)

        // 5. Genuine +/-25 deg dynamic belt sway remains ROTVEC-active
        val swayEst = SmartphoneRunningDynamicsEstimator()
        for (i in 0 until 900) {
            val tsMs = i * 10L
            val tSec = tsMs / 1_000.0
            val p = Math.toRadians(20.0 + 25.0 * sin(2.0 * PI * 0.7 * tSec))
            val r = Math.toRadians(10.0 + 25.0 * cos(2.0 * PI * 0.55 * tSec))
            val qx = sin(p / 2.0) * cos(r / 2.0)
            val qy = cos(p / 2.0) * sin(r / 2.0)
            val qz = -sin(p / 2.0) * sin(r / 2.0)
            val qw = cos(p / 2.0) * cos(r / 2.0)
            swayEst.onRotationVector(qx, qy, qz, qw, tsMs)
            val (bx, by, bz) = worldUpToBody(springMassWorldUpMps2(tSec, stepSec, gctSec), qx, qy, qz, qw)
            swayEst.onAccSample(bx, by, bz, tsMs, PhoneCarriageMode.RUN_WAIST_HIP)
        }
        assertTrue("Genuine +/-25 deg dynamic belt sway must stay ROTVEC-active", swayEst.isRotVecAlignedForTest())
    }

    @Test
    @Tst("TST-FIL-079.2")
    fun harmonicWhipDamping_attenuatesElasticBeltResonanceWithoutBiasingSpringMassOrRigidBelt_tstFil079_2() {
        // 1. Direct exact single-period (n = count - 1) DFT orthogonality & threshold verification
        val n = 36
        val count = n + 1
        val ring = DoubleArray(SmartphoneRunningDynamicsDsp.HISTORY_CAPACITY)
        for (k in 0 until count) {
            ring[k] = 10.0 * cos(2.0 * PI * k / n) // exact single-period 1*f_step -> hiRatio == 0.0
        }
        val pureOut = SmartphoneRunningDynamicsDsp.dampElasticBeltWhipVo(ring, 0, count, 8.20)
        assertEquals("Pure 1*f_step must incur 0.0% attenuation (exact n = count - 1 period)", 8.20, pureOut, 1e-12)

        // Moderate rigid-belt harmonic (2*f_step amp = 4.5 vs 1*f_step amp = 10.0 -> hiRatio = 0.45 <= 0.60)
        for (k in 0 until count) {
            ring[k] = 10.0 * cos(2.0 * PI * k / n) + 4.5 * sin(4.0 * PI * k / n)
        }
        val rigidOut = SmartphoneRunningDynamicsDsp.dampElasticBeltWhipVo(ring, 0, count, 8.20)
        assertEquals("Rigid-belt harmonic excess <= 0.60 must incur 0.0% attenuation", 8.20, rigidOut, 1e-12)

        // High elastic waist-belt whip (2*f_step amp = 9.0 + 3*f_step amp = 6.5 -> hiRatio = sqrt(9^2+6.5^2)/10 = 1.11)
        for (k in 0 until count) {
            ring[k] = 10.0 * cos(2.0 * PI * k / n) + 9.0 * sin(4.0 * PI * k / n) + 6.5 * cos(6.0 * PI * k / n)
        }
        val expectedHiRatio = kotlin.math.hypot(9.0, 6.5) / 10.0
        val expectedDamped = 10.50 / (1.0 + 0.90 * (expectedHiRatio - 0.60))
        val whipOut = SmartphoneRunningDynamicsDsp.dampElasticBeltWhipVo(ring, 0, count, 10.50)
        assertEquals("Elastic whip hiRatio ~1.11 must apply exact damping law", expectedDamped, whipOut, 1e-6)
        assertTrue("Elastic whip damping must meaningfully reduce overshoot", whipOut < 8.0)

        // 2. End-to-end estimator: clean spring-mass unbiased vs elastic belt-whip resonance attenuated
        val stepSec = 0.365
        val gctSec = 0.250
        val expectedVo = analyticalSpringMassVoCm(stepSec, gctSec).coerceIn(5.0, 13.0)
        val cleanEst = SmartphoneRunningDynamicsEstimator()
        val scaledEst = SmartphoneRunningDynamicsEstimator()
        val whipEst = SmartphoneRunningDynamicsEstimator()
        for (i in 0 until 1_000) {
            val tsMs = i * 10L
            val tSec = tsMs / 1_000.0
            val baseAUp = springMassWorldUpMps2(tSec, stepSec, gctSec)
            cleanEst.onAccSample(0.0, 0.0, baseAUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP)
            val scaledAUp = G_MPS2 + 1.20 * (baseAUp - G_MPS2)
            scaledEst.onAccSample(0.0, 0.0, scaledAUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP)
            val fStep = 1.0 / stepSec
            // Simulated loose elastic pocket resonance: +20% bounce + strong 2*f_step & 3*f_step snap-back harmonics
            val whipAUp = scaledAUp +
                14.0 * sin(2.0 * PI * 2.0 * fStep * tSec) +
                10.0 * cos(2.0 * PI * 3.0 * fStep * tSec)
            whipEst.onAccSample(0.0, 0.0, whipAUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP)
        }
        val cleanVo = requireNotNull(cleanEst.latestVerticalOscillationCm)
        val scaledVo = requireNotNull(scaledEst.latestVerticalOscillationCm)
        val dampedVo = requireNotNull(whipEst.latestVerticalOscillationCm)
        assertTrue("Clean spring-mass VO $cleanVo must stay within +/-0.8 cm of $expectedVo", abs(cleanVo - expectedVo) <= 0.8)
        assertTrue(
            "Elastic whip damped VO ($dampedVo cm) must attenuate harmonic-rich resonance strictly below scaled undamped VO ($scaledVo cm) by >= 1.5 cm",
            scaledVo - dampedVo >= 1.5
        )
        assertTrue("Damped VO $dampedVo must stay in physiological [5.0, 13.0] cm", dampedVo in 5.0..13.0)

        // 3. Carriage-rigidity regime weight & waist-to-sternum VO calibration (ATT-10627, REQ-FIL-079.2)
        assertEquals(0.0, SmartphoneRunningDynamicsDsp.computeWhipRegimeWeight(Double.NaN), 1e-12)
        assertEquals(0.0, SmartphoneRunningDynamicsDsp.computeWhipRegimeWeight(0.55), 1e-12)
        assertEquals(0.0, SmartphoneRunningDynamicsDsp.computeWhipRegimeWeight(0.72), 1e-12)
        assertEquals(0.5, SmartphoneRunningDynamicsDsp.computeWhipRegimeWeight(0.78), 1e-12)
        assertEquals(1.0, SmartphoneRunningDynamicsDsp.computeWhipRegimeWeight(0.84), 1e-12)
        assertEquals(1.0, SmartphoneRunningDynamicsDsp.computeWhipRegimeWeight(1.25), 1e-12)
        assertEquals(7.50 * 1.070, SmartphoneRunningDynamicsDsp.calibrateWaistVoCm(7.50, 0.58, 0.60), 1e-9)
        val whipCal = SmartphoneRunningDynamicsDsp.calibrateWaistVoCm(10.50, 1.10, 0.92)
        assertEquals(10.50 / (1.0 + 0.94 * (1.10 - 0.60)), whipCal, 1e-9)
        val midCal = SmartphoneRunningDynamicsDsp.calibrateWaistVoCm(8.00, 0.80, 0.78)
        assertEquals(0.5 * (8.00 * 1.070) + 0.5 * (8.00 / (1.0 + 0.94 * 0.20)), midCal, 1e-9)
        assertTrue(SmartphoneRunningDynamicsDsp.calibrateWaistVoCm(Double.NaN, 0.60, 0.60).isNaN())
        assertTrue(SmartphoneRunningDynamicsDsp.calibrateWaistVoCm(8.0, Double.NaN, 0.60).isNaN())

        // 4. hiRatioEma / hiRatioCount reset hygiene across carriage exit, walking < 130 spm, standstill, and reset()
        assertTrue("Active whip estimator must track hiRatioEma > 0.84", whipEst.currentHiRatioEmaForTest() > 0.84)
        assertTrue("Active whip estimator must increment hiRatioCount", whipEst.currentHiRatioCountForTest() >= 10)
        whipEst.onCarriageModeChanged(PhoneCarriageMode.RUN_HANDHELD)
        assertEquals("Carriage exit must reset hiRatioEma", 0.0, whipEst.currentHiRatioEmaForTest(), 1e-12)
        assertEquals("Carriage exit must reset hiRatioCount", 0, whipEst.currentHiRatioCountForTest())
        assertTrue("Active clean estimator must track rigid hiRatioEma < 0.72", cleanEst.currentHiRatioEmaForTest() < 0.72)
        for (i in 0 until 250) {
            val tsMs = 10_010L + i * 10L
            cleanEst.onAccSample(0.0, 0.0, springMassWorldUpMps2(tsMs / 1_000.0, 0.560, 0.380), tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 107.0)
        }
        assertEquals("Walking < 130 spm must reset hiRatioEma", 0.0, cleanEst.currentHiRatioEmaForTest(), 1e-12)
        assertEquals("Walking < 130 spm must reset hiRatioCount", 0, cleanEst.currentHiRatioCountForTest())
        scaledEst.reset()
        assertEquals("reset() must clear hiRatioEma", 0.0, scaledEst.currentHiRatioEmaForTest(), 1e-12)
        assertEquals("reset() must clear hiRatioCount", 0, scaledEst.currentHiRatioCountForTest())
    }

    /** Rotates a world vector `(wx, wy, wz)` into body frame using normalized quaternion `q` (`R(q)^T * w`). */
    private fun worldToBody(
        wx: Double, wy: Double, wz: Double, qx: Double, qy: Double, qz: Double, qw: Double
    ): Triple<Double, Double, Double> {
        val r00 = 1.0 - 2.0 * (qy * qy + qz * qz); val r01 = 2.0 * (qx * qy - qw * qz); val r02 = 2.0 * (qx * qz + qw * qy)
        val r10 = 2.0 * (qx * qy + qw * qz); val r11 = 1.0 - 2.0 * (qx * qx + qz * qz); val r12 = 2.0 * (qy * qz - qw * qx)
        val r20 = 2.0 * (qx * qz - qw * qy); val r21 = 2.0 * (qy * qz + qw * qx); val r22 = 1.0 - 2.0 * (qx * qx + qy * qy)
        return Triple(r00 * wx + r10 * wy + r20 * wz, r01 * wx + r11 * wy + r21 * wz, r02 * wx + r12 * wy + r22 * wz)
    }

    /** Multiplies two quaternions `a * b` in `(x, y, z, w)` order. */
    private fun quatMul(
        ax: Double, ay: Double, az: Double, aw: Double,
        bx: Double, by: Double, bz: Double, bw: Double
    ): DoubleArray = doubleArrayOf(
        aw * bx + ax * bw + ay * bz - az * by,
        aw * by - ax * bz + ay * bw + az * bx,
        aw * bz + ax * by - ay * bx + az * bw,
        aw * bw - ax * bx - ay * by - az * bz
    )

    /** Asymmetric spring-mass vertical accel + step parity (`isLeft = stepIdx % 2 == 0`). */
    private fun asymmetricSpringMassSample(
        tSec: Double, stepSec: Double, gctLeftSec: Double, gctRightSec: Double
    ): Triple<Double, Double, Boolean> {
        val stepIdx = (tSec / stepSec).toInt()
        val isLeft = (stepIdx % 2 == 0)
        val gct = if (isLeft) gctLeftSec else gctRightSec
        val phase = tSec - stepIdx * stepSec
        val aUp = if (phase < gct) {
            ((PI * G_MPS2 * stepSec) / (2.0 * gct)) * sin(PI * phase / gct)
        } else 0.0
        val stanceFrac = if (phase < gct) phase / gct else -1.0
        return Triple(aUp, stanceFrac, isLeft)
    }

    @Test
    @Tst("TST-FIL-080.1")
    fun gctBalance_modeAPelvicYawAndModeBWorldHeading_convergeRotationInvariantly_tstFil080_1() {
        val stepSec = 0.365
        // Case 1 & 2: Mode A (GYRO + ROTVEC-diff fallback with q -> -q double-cover flip + sub-5 ms HAL bursts)
        // under arbitrary 3D waist-belt rotation (pitch 42 deg, roll -30 deg, yaw 175..185 deg crossing 180 deg)
        val cases = listOf(
            Triple(0.260, 0.240, 52.0), // 52.0% L
            Triple(0.240, 0.260, 48.0)  // 48.0% L
        )
        for ((gctL, gctR, expectedPct) in cases) {
            for (useGyro in listOf(true, false)) {
                val est = SmartphoneRunningDynamicsEstimator()
                val pitch = Math.toRadians(42.0); val roll = Math.toRadians(-30.0)
                val qTilt = quatMul(
                    sin(pitch / 2.0), 0.0, 0.0, cos(pitch / 2.0),
                    0.0, sin(roll / 2.0), 0.0, cos(roll / 2.0)
                )
                var yawAngle = Math.toRadians(178.0) // crosses 180 deg -> forces 3-elem qw >= 0 double-cover q -> -q flip
                for (i in 0 until 1_600) {
                    val tsMs = i * 10L
                    val tSec = tsMs / 1_000.0
                    val (aUp, stanceFrac, isLeft) = asymmetricSpringMassSample(tSec, stepSec, gctL, gctR)
                    val sgn = if (isLeft) 1.0 else -1.0
                    val omegaUp = if (stanceFrac >= 0.0) 0.90 * sgn * sin(PI * stanceFrac) else -0.20 * sgn
                    // Integrate pelvic yaw angular velocity around world +Z (+0.05 rad/s slow drift crossing 180 deg)
                    yawAngle += (0.05 + omegaUp) * 0.01
                    val qYaw = doubleArrayOf(0.0, 0.0, sin(yawAngle / 2.0), cos(yawAngle / 2.0))
                    val qTot = quatMul(qYaw[0], qYaw[1], qYaw[2], qYaw[3], qTilt[0], qTilt[1], qTilt[2], qTilt[3])
                    // Emit 3-element ROTVEC (forces qw = +sqrt >= 0 double-cover flip at 180 deg) + sub-5 ms burst
                    if (i % 2 == 0) {
                        val signFlip = if (qTot[3] < 0.0) -1.0 else 1.0
                        val arr3 = floatArrayOf(
                            (qTot[0] * signFlip).toFloat(),
                            (qTot[1] * signFlip).toFloat(),
                            (qTot[2] * signFlip).toFloat()
                        )
                        est.onRotationVector(arr3, tsMs, isWorldYawReferenced = false)
                        // Inject 2 ms sub-5 ms HAL burst sample to prove anchor is NOT starved
                        est.onRotationVector(arr3, tsMs + 2L, isWorldYawReferenced = false)
                    }
                    if (useGyro) {
                        val (gx, gy, gz) = worldToBody(0.0, 0.0, omegaUp, qTot[0], qTot[1], qTot[2], qTot[3])
                        est.onGyroscope(gx, gy, gz, tsMs)
                    }
                    if (i % 100 == 0) {
                        est.onTravelHeading(Math.toRadians(35.0), 2.8, isStationary = false, tsMs)
                    }
                    // World horizontal braking->propulsion along +East (heading=0 in local frame) + coherent body-left accel
                    val aFwd = if (stanceFrac >= 0.0) -6.5 * cos(PI * stanceFrac) else 0.0
                    val aLeft = if (stanceFrac >= 0.0) 1.2 * sgn * sin(PI * stanceFrac) else 0.0
                    // Rotate into tilted body frame (world +X=Fwd, +Y=Left, +Z=Up)
                    val (bx, by, bz) = worldToBody(aFwd, aLeft, aUp, qTilt[0], qTilt[1], qTilt[2], qTilt[3])
                    est.onAccSample(bx, by, bz, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 164.0)
                }
                val bal = est.latestGroundContactBalancePct
                assertNotNull("Mode A (useGyro=$useGyro) must publish GCTB for $expectedPct% L", bal)
                assertTrue("Mode A latch must be active (useGyro=$useGyro)", est.isBalanceModeALatchedForTest())
                assertFalse("Mode B must stay inactive when isWorldYawReferenced=false", est.isBalanceModeBLatchedForTest())
                assertTrue(
                    "Mode A (useGyro=$useGyro) balance $bal% must converge within +/-0.8% of $expectedPct%",
                    abs(bal!! - expectedPct) <= 0.8
                )
            }
        }

        // Case 3: Mode B (magnetometer-referenced TYPE_ROTATION_VECTOR + EKF heading psi) under dynamic +/-8 deg
        // pelvic roll proving raw-a world projection has ZERO +/-g*sin(roll) gravity leakage!
        val estB = SmartphoneRunningDynamicsEstimator()
        val headingRad = Math.toRadians(125.0) // Arbitrary ENU heading
        val eFwdE = cos(headingRad); val eFwdN = sin(headingRad)
        val eLeftE = -sin(headingRad); val eLeftN = cos(headingRad)
        for (i in 0 until 1_600) {
            val tsMs = i * 10L
            val tSec = tsMs / 1_000.0
            val (aUp, stanceFrac, isLeft) = asymmetricSpringMassSample(tSec, stepSec, 0.260, 0.240)
            // Dynamic +/-8 deg pelvic roll at stride frequency (would leak +/-1.36 m/s^2 if g_lpf were subtracted!)
            val rollRad = Math.toRadians(8.0) * sin(2.0 * PI * (1.0 / (2.0 * stepSec)) * tSec)
            val qRoll = doubleArrayOf(
                eFwdE * sin(rollRad / 2.0), eFwdN * sin(rollRad / 2.0), 0.0, cos(rollRad / 2.0)
            )
            if (i % 2 == 0) {
                estB.onRotationVector(qRoll[0], qRoll[1], qRoll[2], qRoll[3], tsMs, isWorldYawReferenced = true)
            }
            if (i % 100 == 0) {
                estB.onTravelHeading(headingRad, 3.0, isStationary = false, tsMs)
            }
            // True medial GRF: Left stance pushes CoM Right (a_Left < 0); Right stance pushes CoM Left (a_Left > 0)
            val aWorldLat = if (stanceFrac >= 0.0) (if (isLeft) -1.2 else +1.2) * sin(PI * stanceFrac) else 0.0
            val aE = aWorldLat * eLeftE
            val aN = aWorldLat * eLeftN
            val (bx, by, bz) = worldToBody(aE, aN, aUp, qRoll[0], qRoll[1], qRoll[2], qRoll[3])
            estB.onAccSample(bx, by, bz, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 164.0)
        }
        val balB = estB.latestGroundContactBalancePct
        assertNotNull("Mode B with aligned TYPE_ROTATION_VECTOR + dynamic roll must publish GCTB", balB)
        assertTrue("Mode B latch must be active", estB.isBalanceModeBLatchedForTest())
        assertTrue("Mode B balance $balB% must converge within +/-0.8% of 52.0% L despite +/-8 deg roll", abs(balB!! - 52.0) <= 0.8)
    }

    @Test
    @Tst("TST-FIL-080.1")
    fun gctBalance_confidenceGateHeadingSpeedAndOffCenterNoise_suppressCleanlySingleNull_tstFil080_1() {
        val balEvents = ArrayList<Double?>()
        val est = SmartphoneRunningDynamicsEstimator(onGroundContactBalance = balEvents::add)
        val stepSec = 0.365

        fun feedValidModeABurst(startMs: Long, samples: Int) {
            for (i in 0 until samples) {
                val tsMs = startMs + i * 10L
                val tSec = tsMs / 1_000.0
                val (aUp, stanceFrac, isLeft) = asymmetricSpringMassSample(tSec, stepSec, 0.260, 0.240)
                val sgn = if (isLeft) 1.0 else -1.0
                val omegaUp = if (stanceFrac >= 0.0) 0.95 * sgn * sin(PI * stanceFrac) else -0.2 * sgn
                if (i % 2 == 0) est.onRotationVector(0.0, 0.0, 0.0, 1.0, tsMs, isWorldYawReferenced = false)
                est.onGyroscope(0.0, 0.0, omegaUp, tsMs)
                if (i % 100 == 0) est.onTravelHeading(0.0, 2.8, isStationary = false, tsMs)
                val aFwd = if (stanceFrac >= 0.0) -6.5 * cos(PI * stanceFrac) else 0.0
                val aLeft = if (stanceFrac >= 0.0) 1.2 * sgn * sin(PI * stanceFrac) else 0.0
                est.onAccSample(aFwd, aLeft, aUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 164.0)
            }
        }

        // 1. Warm up to active GCTB publication
        feedValidModeABurst(0L, 1_400)
        assertNotNull("GCTB must be active after coherent Mode A burst", est.latestGroundContactBalancePct)
        assertNotNull("VO must be active", est.latestVerticalOscillationCm)
        assertNotNull("GCT must be active", est.latestGroundContactTimeMs)

        // 2. Immediate suppression on slow/stationary/NaN heading (WITHOUT waiting for next stance peak, WITHOUT clearing VO/GCT)
        val nullsBefore = balEvents.count { it == null }
        est.onTravelHeading(0.0, 0.8, isStationary = false, 14_010L) // < 1.2 m/s
        assertNull("Slow speed (< 1.2 m/s) must suppress GCTB immediately", est.latestGroundContactBalancePct)
        assertNotNull("Slow speed heading suppression must NOT disturb VO", est.latestVerticalOscillationCm)
        assertNotNull("Slow speed heading suppression must NOT disturb GCT", est.latestGroundContactTimeMs)
        assertEquals("Single-null emission on active->null", nullsBefore + 1, balEvents.count { it == null })

        // Repeated invalid/stationary/NaN/negative-ts calls MUST NOT spam duplicate nulls
        est.onTravelHeading(0.0, 2.5, isStationary = true, 14_020L)
        est.onTravelHeading(Double.NaN, 2.5, isStationary = false, 14_030L)
        est.onTravelHeading(0.0, 2.5, isStationary = false, -5L)
        est.onTravelHeadingInvalidated()
        assertEquals("Repeated suppression must NOT emit duplicate nulls", nullsBefore + 1, balEvents.count { it == null })

        // 3. Re-arm, then let heading go stale (> 5_000 ms) while running -> suppresses cleanly
        feedValidModeABurst(15_000L, 1_200)
        assertNotNull(est.latestGroundContactBalancePct)
        for (i in 0 until 600) { // 6 s without any onTravelHeading update
            val tsMs = 27_000L + i * 10L
            val tSec = tsMs / 1_000.0
            val (aUp, stanceFrac, isLeft) = asymmetricSpringMassSample(tSec, stepSec, 0.260, 0.240)
            val sgn = if (isLeft) 1.0 else -1.0
            est.onGyroscope(0.0, 0.0, if (stanceFrac >= 0.0) 0.95 * sgn else 0.0, tsMs)
            est.onAccSample(if (stanceFrac >= 0.0) -6.5 * cos(PI * stanceFrac) else 0.0, 1.2 * sgn, aUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 164.0)
        }
        assertNull("Stale heading (> 5 s) must suppress GCTB", est.latestGroundContactBalancePct)

        // 4. Off-center uncorrelated lateral coupling (like #55) must suppress cleanly to null
        val offCenterEst = SmartphoneRunningDynamicsEstimator()
        for (i in 0 until 1_600) {
            val tsMs = i * 10L
            val tSec = tsMs / 1_000.0
            val (aUp, stanceFrac, isLeft) = asymmetricSpringMassSample(tSec, stepSec, 0.258, 0.220)
            val sgn = if (isLeft) 1.0 else -1.0
            offCenterEst.onRotationVector(0.0, 0.0, 0.0, 1.0, tsMs, isWorldYawReferenced = false)
            offCenterEst.onGyroscope(0.0, 0.0, if (stanceFrac >= 0.0) 0.8 * sgn else 0.0, tsMs)
            if (i % 100 == 0) offCenterEst.onTravelHeading(0.0, 2.5, isStationary = false, tsMs)
            // Weak AP dipole + non-alternating/uncorrelated lateral coupling
            val aFwd = if (stanceFrac >= 0.0) -1.2 * cos(PI * stanceFrac) else 0.0
            val aLatNoise = 0.4 * sin(2.0 * PI * 0.73 * tSec)
            offCenterEst.onAccSample(aFwd, aLatNoise, aUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 164.0)
        }
        assertNull("Off-center low-coherence hip belt must suppress GCTB to null", offCenterEst.latestGroundContactBalancePct)

        // 5. Drifting TYPE_GAME_ROTATION_VECTOR (isWorldYawReferenced=false) without gyro must NEVER trigger Mode B
        val gameRotEst = SmartphoneRunningDynamicsEstimator()
        for (i in 0 until 1_600) {
            val tsMs = i * 10L
            val tSec = tsMs / 1_000.0
            val (aUp, stanceFrac, isLeft) = asymmetricSpringMassSample(tSec, stepSec, 0.260, 0.240)
            gameRotEst.onRotationVector(0.0, 0.0, 0.0, 1.0, tsMs, isWorldYawReferenced = false)
            if (i % 100 == 0) gameRotEst.onTravelHeading(0.0, 3.0, isStationary = false, tsMs)
            val aLat = if (stanceFrac >= 0.0) (if (isLeft) -1.2 else +1.2) * sin(PI * stanceFrac) else 0.0
            gameRotEst.onAccSample(0.0, aLat, aUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 164.0)
        }
        assertNull("isWorldYawReferenced=false must never latch Mode B", gameRotEst.latestGroundContactBalancePct)

        // 6. Walking (< 130 spm), RUN_HANDHELD, and > 500 ms gap clear cleanly
        val gapEst = SmartphoneRunningDynamicsEstimator()
        for (i in 0 until 1_400) {
            val tsMs = i * 10L; val tSec = tsMs / 1_000.0
            val (aUp, stanceFrac, isLeft) = asymmetricSpringMassSample(tSec, stepSec, 0.260, 0.240)
            val sgn = if (isLeft) 1.0 else -1.0
            gapEst.onGyroscope(0.0, 0.0, if (stanceFrac >= 0.0) 0.95 * sgn * sin(PI * stanceFrac) else -0.2 * sgn, tsMs)
            if (i % 100 == 0) gapEst.onTravelHeading(0.0, 2.8, isStationary = false, tsMs)
            gapEst.onAccSample(if (stanceFrac >= 0.0) -6.5 * cos(PI * stanceFrac) else 0.0, if (stanceFrac >= 0.0) 1.2 * sgn * sin(PI * stanceFrac) else 0.0, aUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 164.0)
        }
        assertNotNull(gapEst.latestGroundContactBalancePct)
        gapEst.onAccSample(0.0, 0.0, G_MPS2, 15_000L, PhoneCarriageMode.RUN_WAIST_HIP, 164.0) // > 500 ms gap
        assertNull("> 500 ms gap must clear GCTB", gapEst.latestGroundContactBalancePct)
        gapEst.onCarriageModeChanged(PhoneCarriageMode.RUN_HANDHELD)
        assertNull("RUN_HANDHELD must keep GCTB null", gapEst.latestGroundContactBalancePct)
        gapEst.reset()
        assertNull("reset() must clear GCTB and cached heading", gapEst.latestGroundContactBalancePct)
    }

    @Test
    @Tst("TST-FIL-080.1")
    fun gctBalance_negativeTimestampHeadingAndPostInvalidationFreshWarmup_tstFil080_1() {
        val balEvents = ArrayList<Double?>()
        val est = SmartphoneRunningDynamicsEstimator(onGroundContactBalance = balEvents::add)
        val stepSec = 0.365

        fun feedValidBurst(startMs: Long, samples: Int) {
            for (i in 0 until samples) {
                val tsMs = startMs + i * 10L
                val tSec = tsMs / 1_000.0
                val (aUp, stanceFrac, isLeft) = asymmetricSpringMassSample(tSec, stepSec, 0.260, 0.240)
                val sgn = if (isLeft) 1.0 else -1.0
                val omegaUp = if (stanceFrac >= 0.0) 0.95 * sgn * sin(PI * stanceFrac) else -0.2 * sgn
                if (i % 2 == 0) est.onRotationVector(0.0, 0.0, 0.0, 1.0, tsMs, isWorldYawReferenced = false)
                est.onGyroscope(0.0, 0.0, omegaUp, tsMs)
                if (i % 100 == 0) est.onTravelHeading(0.0, 2.8, isStationary = false, tsMs)
                val aFwd = if (stanceFrac >= 0.0) -6.5 * cos(PI * stanceFrac) else 0.0
                val aLeft = if (stanceFrac >= 0.0) 1.2 * sgn * sin(PI * stanceFrac) else 0.0
                est.onAccSample(aFwd, aLeft, aUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 164.0)
            }
        }

        // 1. Active GCTB -> negative tsMs MUST immediately clear heading & suppress active GCTB (single-null, VO/GCT intact)
        feedValidBurst(0L, 1_400)
        assertNotNull("GCTB must be active prior to negative-ts heading", est.latestGroundContactBalancePct)
        val nullsBefore = balEvents.count { it == null }
        est.onTravelHeading(0.0, 2.8, isStationary = false, -5L)
        assertNull("Negative tsMs must suppress active GCTB immediately", est.latestGroundContactBalancePct)
        assertNotNull("Negative tsMs heading suppression must preserve VO", est.latestVerticalOscillationCm)
        assertNotNull("Negative tsMs heading suppression must preserve GCT", est.latestGroundContactTimeMs)
        assertEquals("Single-null on active->null negative tsMs", nullsBefore + 1, balEvents.count { it == null })
        est.onTravelHeading(0.0, 2.8, isStationary = false, -10L)
        assertEquals("Repeated negative tsMs must not spam duplicate nulls", nullsBefore + 1, balEvents.count { it == null })

        // 2. Re-arm, then invalidate heading -> detrend/confidence rings MUST be cleared so resumption needs >= 16 fresh steps
        feedValidBurst(15_000L, 1_400)
        assertNotNull("GCTB must re-arm after fresh coherent burst", est.latestGroundContactBalancePct)
        est.onTravelHeadingInvalidated()
        assertNull("onTravelHeadingInvalidated must clear GCTB", est.latestGroundContactBalancePct)
        assertFalse("onTravelHeadingInvalidated must clear Mode A latch", est.isBalanceModeALatchedForTest())

        // Resume with 10 steps (~3.8 s) of noisy/off-center running: must NEVER prematurely re-latch from stale pre-stop rings
        for (i in 0 until 380) {
            val tsMs = 29_500L + i * 10L
            val tSec = tsMs / 1_000.0
            val (aUp, stanceFrac, isLeft) = asymmetricSpringMassSample(tSec, stepSec, 0.258, 0.220)
            val sgn = if (isLeft) 1.0 else -1.0
            if (i % 2 == 0) est.onRotationVector(0.0, 0.0, 0.0, 1.0, tsMs, isWorldYawReferenced = false)
            est.onGyroscope(0.0, 0.0, if (stanceFrac >= 0.0) 0.8 * sgn else 0.0, tsMs)
            if (i % 100 == 0) est.onTravelHeading(0.0, 2.8, isStationary = false, tsMs)
            val aFwd = if (stanceFrac >= 0.0) -1.2 * cos(PI * stanceFrac) else 0.0
            val aLatNoise = 0.4 * sin(2.0 * PI * 0.73 * tSec)
            est.onAccSample(aFwd, aLatNoise, aUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 164.0)
            assertFalse("No premature Mode A re-latch from stale pre-invalidation rings", est.isBalanceModeALatchedForTest())
            assertNull("No premature GCTB publication on noisy post-invalidation steps", est.latestGroundContactBalancePct)
        }

        // 3. Even 10 coherent steps (~3.8 s < 16-step warm-up) must NOT latch prematurely; full >= 16-step burst re-arms cleanly
        feedValidBurst(34_000L, 380)
        assertNull("Fewer than 16 fresh post-invalidation steps must stay suppressed", est.latestGroundContactBalancePct)
        feedValidBurst(37_800L, 1_100)
        assertNotNull("Fresh >= 16-step coherent burst must cleanly re-arm GCTB", est.latestGroundContactBalancePct)
    }

    private fun pearsonCorrelation(xs: List<Double>, ys: List<Double>): Double {
        if (xs.size < 2 || xs.size != ys.size) return 0.0
        val mx = xs.average()
        val my = ys.average()
        var num = 0.0
        var dx2 = 0.0
        var dy2 = 0.0
        for (i in xs.indices) {
            val dx = xs[i] - mx
            val dy = ys[i] - my
            num += dx * dy
            dx2 += dx * dx
            dy2 += dy * dy
        }
        val den = kotlin.math.sqrt(dx2 * dy2)
        return if (den > 0.0) num / den else 0.0
    }

    @Test
    @Tst("TST-FIL-087.1")
    fun computeStanceBoundaryThreshold_freeFallAnchorWhipDampingContinuityAndBounds_tstFil087_1() {
        // 1. C^0 continuity at floor == -GRAVITY_MPS2
        val tAtG = SmartphoneRunningDynamicsDsp.computeStanceBoundaryThreshold(18.0, -G_MPS2)
        val tAboveG = SmartphoneRunningDynamicsDsp.computeStanceBoundaryThreshold(18.0, -G_MPS2 + 1e-6)
        val tBelowG = SmartphoneRunningDynamicsDsp.computeStanceBoundaryThreshold(18.0, -G_MPS2 - 1e-6)
        assertEquals(0.755 * (-G_MPS2), tAtG, 1e-9)
        assertTrue("Must be C^0 continuous from above at -g", abs(tAboveG - tAtG) < 1e-5)
        assertTrue("Must be C^0 continuous from below at -g", abs(tBelowG - tAtG) < 1e-5)

        // 2. Uphill floor pinning (floor > -g) and strict peak-amplitude decoupling (where targetThreshold > minReachable)
        val tLowPeak = SmartphoneRunningDynamicsDsp.computeStanceBoundaryThreshold(12.0, -9.2)
        val tHighPeak = SmartphoneRunningDynamicsDsp.computeStanceBoundaryThreshold(20.0, -9.2)
        assertEquals("Shallow uphill trough must pin to -g anchor", 0.755 * (-G_MPS2), tLowPeak, 1e-9)
        assertEquals("Peak amplitude must NOT lift physically anchored threshold", tLowPeak, tHighPeak, 1e-9)

        // 3. 62% sub-freefall elastic whip attenuation (floor < -g)
        val whipFloor = -15.0
        val expectedWhipEff = -G_MPS2 + (1.0 - 0.62) * (whipFloor + G_MPS2)
        val tWhip = SmartphoneRunningDynamicsDsp.computeStanceBoundaryThreshold(20.0, whipFloor)
        assertEquals("Sub-freefall trough must attenuate whip by 62%", 0.755 * expectedWhipEff, tWhip, 1e-9)
        assertTrue("Whip-attenuated threshold must remain strictly above raw 0.755*floor", tWhip > 0.755 * whipFloor)

        // 4. Lower reachability clamp: floor + 0.060 * (aPeak - floor)
        val tLowClamp = SmartphoneRunningDynamicsDsp.computeStanceBoundaryThreshold(11.0, -6.0)
        assertEquals(-6.0 + 0.060 * (11.0 - (-6.0)), tLowClamp, 1e-9)

        // 5. Upper peak clearance clamp: aPeak - 0.5
        val tHighClamp = SmartphoneRunningDynamicsDsp.computeStanceBoundaryThreshold(-7.2, -9.8)
        assertEquals(-7.7, tHighClamp, 1e-9)

        // 6. Direct-caller Double.NaN contract: non-finite inputs, overflow, aPeak <= floor, degenerate interval
        assertTrue(SmartphoneRunningDynamicsDsp.computeStanceBoundaryThreshold(Double.NaN, -9.8).isNaN())
        assertTrue(SmartphoneRunningDynamicsDsp.computeStanceBoundaryThreshold(15.0, Double.NaN).isNaN())
        assertTrue(SmartphoneRunningDynamicsDsp.computeStanceBoundaryThreshold(Double.POSITIVE_INFINITY, -9.8).isNaN())
        assertTrue(SmartphoneRunningDynamicsDsp.computeStanceBoundaryThreshold(15.0, Double.NEGATIVE_INFINITY).isNaN())
        assertTrue(
            "Overflowing amplitude = aPeak - floor must return NaN",
            SmartphoneRunningDynamicsDsp.computeStanceBoundaryThreshold(Double.MAX_VALUE, -Double.MAX_VALUE).isNaN()
        )
        assertTrue(
            "aPeak == floor must return NaN",
            SmartphoneRunningDynamicsDsp.computeStanceBoundaryThreshold(-10.0, -10.0).isNaN()
        )
        assertTrue(
            "aPeak < floor must return NaN",
            SmartphoneRunningDynamicsDsp.computeStanceBoundaryThreshold(-12.0, -10.0).isNaN()
        )
        assertTrue(
            "Degenerate amplitude < 0.5 / 0.94 (minReachable > maxReachable) must return NaN",
            SmartphoneRunningDynamicsDsp.computeStanceBoundaryThreshold(-9.5, -9.8).isNaN()
        )

        // 7. detectStanceDuration rejects non-finite ring samples (peak & valley) and < 6.0 m/s^2 pulses cleanly
        val cap = SmartphoneRunningDynamicsDsp.HISTORY_CAPACITY
        val out = SmartphoneRunningDynamicsDsp.StanceDetectionResult()
        val ts = LongArray(cap) { i -> i * 10L }
        val ringNanPeak = DoubleArray(cap) { i -> 10.0 * sin(PI * (i % 40) / 39.0) - 5.0 }
        ringNanPeak[20] = Double.NaN
        assertFalse(
            "Non-finite peak sample must be rejected cleanly",
            SmartphoneRunningDynamicsDsp.detectStanceDuration(ringNanPeak, ts, 45, 20, 36, out)
        )
        assertFalse(out.valid)
        assertEquals(0.0, out.gctMs, 1e-9)

        val ringNanValley = DoubleArray(cap) { i -> 10.0 * sin(PI * (i % 40) / 39.0) - 5.0 }
        ringNanValley[8] = Double.NaN
        assertFalse(
            "Non-finite valley sample must be rejected cleanly",
            SmartphoneRunningDynamicsDsp.detectStanceDuration(ringNanValley, ts, 45, 20, 36, out)
        )
        assertFalse(out.valid)

        val ringInf = DoubleArray(cap) { i -> 8.0 * sin(PI * (i % 40) / 39.0) - 4.0 }
        ringInf[20] = Double.POSITIVE_INFINITY
        assertFalse(
            "Infinite ring sample must be rejected cleanly",
            SmartphoneRunningDynamicsDsp.detectStanceDuration(ringInf, ts, 45, 20, 36, out)
        )
        assertFalse(out.valid)

        val ringLowAmp = DoubleArray(cap) { i -> 2.0 * sin(2.0 * PI * i / 39.0) } // peak-to-trough = 4.0 < 6.0 m/s^2
        assertFalse(
            "Amplitude < 6.0 m/s^2 must be rejected cleanly",
            SmartphoneRunningDynamicsDsp.detectStanceDuration(ringLowAmp, ts, 45, 20, 36, out)
        )
        assertFalse(out.valid)

        // 8. Optional outBalanceResult populates gain-invariant 0.12-relative stance alongside physical GCT
        val ringValid = DoubleArray(cap) { i ->
            val ph = i % 36
            if (ph in 4..28) 18.0 * sin(PI * (ph - 4) / 24.0) - 9.0 else -9.0
        }
        val balOut = SmartphoneRunningDynamicsDsp.StanceDetectionResult()
        assertTrue(
            "Valid stance pulse must populate both physical GCT and gain-invariant balance stance",
            SmartphoneRunningDynamicsDsp.detectStanceDuration(ringValid, ts, 45, 16, 36, out, balOut)
        )
        assertTrue(out.valid && out.gctMs in 140.0..400.0)
        assertTrue(balOut.valid && balOut.gctMs in 140.0..400.0)
        assertTrue("Fused physical GCT must exceed 0.12-relative on shallow-floor pulse", out.gctMs > balOut.gctMs)

        // 9. Cavagna positive-impulse flight-time helper: shallow-floor invariance, sub-freefall whip normalization & NaN guard
        val impFlat = SmartphoneRunningDynamicsDsp.computeImpulseFlightGctMs(ringValid, 16, 4, 28, 360.0, -9.0)
        val impShallow = SmartphoneRunningDynamicsDsp.computeImpulseFlightGctMs(ringValid, 16, 4, 28, 360.0, -6.5)
        val impWhip = SmartphoneRunningDynamicsDsp.computeImpulseFlightGctMs(ringValid, 16, 4, 28, 360.0, -14.5)
        assertEquals("Shallow floor >= -g must NOT alter positive-impulse GCT", impFlat, impShallow, 1e-9)
        assertTrue("Sub-freefall whip floor < -g must damp excess flight impulse (raising GCT)", impWhip > impFlat)
        assertTrue(SmartphoneRunningDynamicsDsp.computeImpulseFlightGctMs(ringValid, 16, 4, 28, 0.0, -9.0).isNaN())
        assertTrue(SmartphoneRunningDynamicsDsp.computeImpulseFlightGctMs(ringValid, 16, 4, 28, Double.NaN, -9.0).isNaN())
        assertTrue(SmartphoneRunningDynamicsDsp.computeImpulseFlightGctMs(ringValid, 16, -1, 28, 360.0, -9.0).isNaN())
        assertTrue(SmartphoneRunningDynamicsDsp.computeImpulseFlightGctMs(ringNanPeak, 20, 4, 36, 360.0, -9.0).isNaN())

        // 10. ATT-10627: carriage-rigidity whip scaling, non-finite weight sanitization, exact stepIntervalMs & G3 clear
        val impLoose = SmartphoneRunningDynamicsDsp.computeImpulseFlightGctMs(ringValid, 16, 4, 28, 360.0, -9.0, whipRegimeWeight = 1.0)
        val impMid = SmartphoneRunningDynamicsDsp.computeImpulseFlightGctMs(ringValid, 16, 4, 28, 360.0, -9.0, whipRegimeWeight = 0.5)
        val impNanW = SmartphoneRunningDynamicsDsp.computeImpulseFlightGctMs(ringValid, 16, 4, 28, 360.0, -9.0, whipRegimeWeight = Double.NaN)
        val impNegW = SmartphoneRunningDynamicsDsp.computeImpulseFlightGctMs(ringValid, 16, 4, 28, 360.0, -9.0, whipRegimeWeight = -2.0)
        val impOverW = SmartphoneRunningDynamicsDsp.computeImpulseFlightGctMs(ringValid, 16, 4, 28, 360.0, -9.0, whipRegimeWeight = 3.0)
        assertTrue("Loose carriage whipWeight=1.0 must raise Cavagna GCT vs rigid 0.0", impLoose > impMid && impMid > impFlat)
        assertEquals("Non-finite whipRegimeWeight must sanitize to 0.0", impFlat, impNanW, 1e-9)
        assertEquals("Negative whipRegimeWeight must clamp to 0.0", impFlat, impNegW, 1e-9)
        assertEquals("whipRegimeWeight > 1.0 must clamp to 1.0", impLoose, impOverW, 1e-9)

        val outExactA = SmartphoneRunningDynamicsDsp.StanceDetectionResult()
        val outExactB = SmartphoneRunningDynamicsDsp.StanceDetectionResult()
        val balExactA = SmartphoneRunningDynamicsDsp.StanceDetectionResult()
        val balExactB = SmartphoneRunningDynamicsDsp.StanceDetectionResult()
        assertTrue(SmartphoneRunningDynamicsDsp.detectStanceDuration(ringValid, ts, 45, 16, 36, outExactA, balExactA, 360.0, 0.0))
        assertTrue(SmartphoneRunningDynamicsDsp.detectStanceDuration(ringValid, ts, 45, 16, 36, outExactB, balExactB, 364.0, 0.0))
        assertEquals("Exact stepIntervalMs must shift Cavagna GCT by exact +4.0 ms", 4.0, outExactB.gctMs - outExactA.gctMs, 1e-6)
        assertEquals("Decoupled outBalanceResult must stay invariant to stepIntervalMs", balExactA.gctMs, balExactB.gctMs, 1e-9)

        val outOob = SmartphoneRunningDynamicsDsp.StanceDetectionResult()
        val balOob = SmartphoneRunningDynamicsDsp.StanceDetectionResult()
        assertFalse(
            "Out-of-range impGct (< 140 ms) must reject and clear both StanceDetectionResults cleanly (G3)",
            SmartphoneRunningDynamicsDsp.detectStanceDuration(ringValid, ts, 45, 16, 36, outOob, balOob, 120.0, 0.0)
        )
        assertFalse(outOob.valid)
        assertEquals(-1, outOob.icIdx)
        assertFalse(balOob.valid)
    }

    @Test
    @Tst("TST-FIL-087.2")
    fun uphillLowAmplitudeVsDownhill_preservesPhysiologicalSpeedSlopeSignAnd180DegYawInvariance_tstFil087_2() {
        // 1. Synthetic 9-segment hilly trail run: steep uphill (minimal-flight low-amplitude, VO ~ 6-7 cm)
        //    through flat to steep downhill (high-amplitude + mild elastic belt whip).
        data class TrailSegment(
            val slopePct: Double,
            val speedMps: Double,
            val stepSec: Double,
            val trueGctSec: Double,
            val ampScale: Double,
            val whipDipMps2: Double,
            val roundedUphill: Boolean = false
        )
        val segments = listOf(
            TrailSegment(+10.0, 1.85, 0.366, 0.260, 0.85, 0.0, roundedUphill = true),
            TrailSegment(+8.0, 2.00, 0.364, 0.255, 0.90, 0.0, roundedUphill = true),
            TrailSegment(+5.0, 2.25, 0.362, 0.248, 0.95, 0.0, roundedUphill = true),
            TrailSegment(+2.0, 2.50, 0.360, 0.242, 0.92, 0.0),
            TrailSegment(0.0, 2.70, 0.358, 0.238, 1.00, 0.0),
            TrailSegment(-2.0, 2.90, 0.356, 0.230, 1.00, 0.6),
            TrailSegment(-5.0, 3.10, 0.354, 0.222, 1.00, 1.4),
            TrailSegment(-8.0, 3.25, 0.352, 0.214, 1.00, 2.2),
            TrailSegment(-10.0, 3.35, 0.350, 0.208, 1.00, 2.8)
        )

        val estGcts = ArrayList<Double>()
        val speeds = ArrayList<Double>()
        val slopes = ArrayList<Double>()
        val truthGcts = ArrayList<Double>()
        val uphillGcts = ArrayList<Double>()

        for (seg in segments) {
            val est = SmartphoneRunningDynamicsEstimator()
            val cadenceSpm = 60.0 / seg.stepSec
            val steadyGcts = ArrayList<Double>()
            for (i in 0 until 1_200) { // 12 s @ 100 Hz
                val tsMs = i * 10L
                val tSec = tsMs / 1_000.0
                val phase = tSec % seg.stepSec
                val aUp = if (seg.roundedUphill) {
                    // Smooth minimal-flight uphill waveform matching real 2026-12-12 uphill (aPeak ~ 11..12.6, floor ~ -7.2 m/s^2)
                    val w = 2.0 * PI * phase / seg.stepSec
                    G_MPS2 + seg.ampScale * (12.0 * sin(w) + 2.5 * sin(2.0 * w - PI / 2.0))
                } else {
                    val baseDyn = springMassWorldUpMps2(tSec, seg.stepSec, seg.trueGctSec) - G_MPS2
                    val whip = if (phase >= seg.trueGctSec && seg.whipDipMps2 > 0.0) {
                        val fFrac = (phase - seg.trueGctSec) / (seg.stepSec - seg.trueGctSec).coerceAtLeast(1e-3)
                        -seg.whipDipMps2 * sin(PI * fFrac)
                    } else 0.0
                    G_MPS2 + seg.ampScale * baseDyn + whip
                }
                if (i % 2 == 0) est.onRotationVector(0.0, 0.0, 0.0, 1.0, tsMs)
                est.onAccSample(0.0, 0.0, aUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, cadenceSpm)
                if (i >= 800) {
                    est.latestGroundContactTimeMs?.let { steadyGcts.add(it) }
                }
            }
            assertTrue("Segment slope=${seg.slopePct}% must publish GCT", steadyGcts.isNotEmpty())
            val meanGct = steadyGcts.average()
            estGcts.add(meanGct)
            speeds.add(seg.speedMps)
            slopes.add(seg.slopePct)
            truthGcts.add(seg.trueGctSec * 1_000.0)
            if (seg.slopePct >= 8.0) uphillGcts.add(meanGct)
        }

        for (uGct in uphillGcts) {
            assertTrue(
                "Uphill low-amplitude GCT ($uGct ms) must stay in 235..265 ms without collapsing",
                uGct in 235.0..265.0
            )
        }
        val rSpeed = pearsonCorrelation(estGcts, speeds)
        val rSlope = pearsonCorrelation(estGcts, slopes)
        val rTruth = pearsonCorrelation(estGcts, truthGcts)
        assertTrue("Expected physiological negative r(GCT, speed) < -0.50 (got $rSpeed)", rSpeed < -0.50)
        assertTrue("Expected physiological positive r(GCT, slope) > +0.50 (got $rSlope)", rSlope > 0.50)
        assertTrue("Expected strong positive r(GCT, truth) > +0.80 (got $rTruth)", rTruth > 0.80)

        // 2. 180-degree yaw rotation invariance around world vertical (waist-belt screen inward vs outward)
        val pitch = Math.toRadians(30.0)
        val roll = Math.toRadians(15.0)
        val qInward = quatMul(
            sin(pitch / 2.0), 0.0, 0.0, cos(pitch / 2.0),
            0.0, sin(roll / 2.0), 0.0, cos(roll / 2.0)
        )
        val qOutward = quatMul(0.0, 0.0, 1.0, 0.0, qInward[0], qInward[1], qInward[2], qInward[3])

        fun runOrientation(q: DoubleArray): Pair<Double, Double> {
            val est = SmartphoneRunningDynamicsEstimator()
            val stepSec = 0.365
            val gctSec = 0.255
            for (i in 0 until 1_400) {
                val tsMs = i * 10L
                val tSec = tsMs / 1_000.0
                val aUp = G_MPS2 + 0.78 * (springMassWorldUpMps2(tSec, stepSec, gctSec) - G_MPS2)
                val phase = tSec % stepSec
                val aFwd = if (phase < gctSec) -4.5 * cos(PI * phase / gctSec) else 0.0
                val aLat = 0.8 * sin(2.0 * PI * tSec / (2.0 * stepSec))
                if (i % 2 == 0) est.onRotationVector(q[0], q[1], q[2], q[3], tsMs)
                val (bx, by, bz) = worldToBody(aFwd, aLat, aUp, q[0], q[1], q[2], q[3])
                est.onAccSample(bx, by, bz, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 60.0 / stepSec)
            }
            return (est.latestGroundContactTimeMs ?: Double.NaN) to (est.latestVerticalOscillationCm ?: Double.NaN)
        }

        val (gctIn, voIn) = runOrientation(qInward)
        val (gctOut, voOut) = runOrientation(qOutward)
        assertTrue("Inward/outward GCT must be finite ($gctIn vs $gctOut)", gctIn.isFinite() && gctOut.isFinite())
        assertTrue("Inward/outward VO must be finite ($voIn vs $voOut)", voIn.isFinite() && voOut.isFinite())
        assertTrue("180-deg yaw GCT delta (${abs(gctIn - gctOut)} ms) must be <= 0.5 ms", abs(gctIn - gctOut) <= 0.5)
        assertTrue("180-deg yaw VO delta (${abs(voIn - voOut)} cm) must be <= 0.1 cm", abs(voIn - voOut) <= 0.1)
    }

    @Test
    @Tst("TST-FIL-089.1")
    fun gctBalance_frontWaistBeltGyroGameRotVecModeB_latchesSymmetryGatedAndTracks52And48Pct_tstFil089_1() {
        // 1. Verify SmartphoneRunningDynamicsDsp.detectStanceDuration populates peakMps2, amplitudeMps2,
        //    and scale-invariant 0.30-relative midFlankGctMs on BOTH outResult and outBalanceResult (incl. < 140 ms width)
        val n = 120
        val stanceBuf = DoubleArray(SmartphoneRunningDynamicsDsp.HISTORY_CAPACITY)
        val tsBuf = LongArray(SmartphoneRunningDynamicsDsp.HISTORY_CAPACITY)
        for (i in 0 until n) {
            tsBuf[i] = i * 10L
            // Narrow 160 ms stance pulse (0.30-relative width ~ 118 ms < 140 ms MIN_VALID_GCT_MS!)
            val tMs = (i - 60) * 10.0
            stanceBuf[i] = if (abs(tMs) < 80.0) 20.0 * cos(PI * tMs / 160.0) - 9.8 else -9.8
        }
        val outAbs = SmartphoneRunningDynamicsDsp.StanceDetectionResult()
        val outBal = SmartphoneRunningDynamicsDsp.StanceDetectionResult()
        assertTrue(
            "detectStanceDuration must succeed on narrow valid 160 ms pulse",
            SmartphoneRunningDynamicsDsp.detectStanceDuration(stanceBuf, tsBuf, n, 60, 36, outAbs, outBal)
        )
        assertTrue("outAbs.peakMps2 must be populated (> 8 m/s^2)", outAbs.peakMps2 > 8.0)
        assertTrue("outAbs.amplitudeMps2 must be populated (> 15 m/s^2)", outAbs.amplitudeMps2 > 15.0)
        assertTrue("outAbs.midFlankGctMs (${outAbs.midFlankGctMs}) must be valid in 80..140 ms", outAbs.midFlankGctMs in 80.0..140.0)
        assertEquals("outBal.peakMps2 must match outAbs", outAbs.peakMps2, outBal.peakMps2, 1e-9)
        assertEquals("outBal.amplitudeMps2 must match outAbs", outAbs.amplitudeMps2, outBal.amplitudeMps2, 1e-9)
        assertEquals("outBal.midFlankGctMs must match outAbs", outAbs.midFlankGctMs, outBal.midFlankGctMs, 1e-9)

        // 2. Front waist-belt running under magnetometer-free TYPE_GAME_ROTATION_VECTOR (isWorldYawReferenced=false)
        //    + GYRO with low AP dipole (apNorm ~ 1.1 m/s^2 -> Mode A stays unlatched) across 3D tilt + 180-deg flip
        val stepSec = 0.365
        val pitch = Math.toRadians(35.0); val roll = Math.toRadians(-25.0)
        val qInward = quatMul(
            sin(pitch / 2.0), 0.0, 0.0, cos(pitch / 2.0),
            0.0, sin(roll / 2.0), 0.0, cos(roll / 2.0)
        )
        val qOutward = quatMul(0.0, 0.0, 1.0, 0.0, qInward[0], qInward[1], qInward[2], qInward[3])

        val cases = listOf(
            Triple(0.260, 0.240, 52.0),
            Triple(0.240, 0.260, 48.0)
        )
        for ((gctL, gctR, expectedPct) in cases) {
            for ((orientLabel, qMount) in listOf("inward" to qInward, "outward180" to qOutward)) {
                val est = SmartphoneRunningDynamicsEstimator()
                for (i in 0 until 1_600) {
                    val tsMs = i * 10L
                    val tSec = tsMs / 1_000.0
                    val (aUp, stanceFrac, isLeft) = asymmetricSpringMassSample(tSec, stepSec, gctL, gctR)
                    val sgn = if (isLeft) 1.0 else -1.0
                    val omegaUp = if (stanceFrac >= 0.0) 0.75 * sgn * sin(PI * stanceFrac) else -0.15 * sgn
                    if (i % 2 == 0) {
                        est.onRotationVector(qMount[0], qMount[1], qMount[2], qMount[3], tsMs, isWorldYawReferenced = false)
                    }
                    val (gx, gy, gz) = worldToBody(0.0, 0.0, omegaUp, qMount[0], qMount[1], qMount[2], qMount[3])
                    est.onGyroscope(gx, gy, gz, tsMs)
                    if (i % 100 == 0) est.onTravelHeading(0.4, 2.8, isStationary = false, tsMs)
                    // Weak front-belt AP dipole (apNorm ~ 1.1 m/s^2 < 3.2) & mild lateral noise
                    val aFwd = if (stanceFrac >= 0.0) -1.1 * cos(PI * stanceFrac) else 0.0
                    val aLat = 0.2 * sin(2.0 * PI * 0.71 * tSec)
                    val (bx, by, bz) = worldToBody(aFwd, aLat, aUp, qMount[0], qMount[1], qMount[2], qMount[3])
                    est.onAccSample(bx, by, bz, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 164.0)
                }
                val bal = est.latestGroundContactBalancePct
                assertNotNull("Front-belt ($orientLabel, exp=$expectedPct%) must publish GCTB", bal)
                assertFalse("Front-belt low-AP must NOT latch Mode A ($orientLabel)", est.isBalanceModeALatchedForTest())
                assertTrue("Front-belt gyro+GAME_ROTVEC must latch Mode B ($orientLabel)", est.isBalanceModeBLatchedForTest())
                assertTrue("Front-belt must specifically latch Mode B-Sym ($orientLabel)", est.isBalanceModeBSymLatchedForTest())
                assertTrue(
                    "Front-belt ($orientLabel) balance $bal% must track $expectedPct% within +/-0.8%",
                    abs(bal!! - expectedPct) <= 0.8
                )
            }
        }
    }

    @Test
    @Tst("TST-FIL-089.2")
    fun gctBalance_modeBSymmetryRejectsOffCenterAsymmetryAndIsolatesModeASwitch_tstFil089_2() {
        val stepSec = 0.365

        // 1. Off-center side-hip mount: strong unilateral impact gain asymmetry (1.35x on Left -> ampAsym > 0.15, apkAsym > 0.22)
        val offCenterEst = SmartphoneRunningDynamicsEstimator()
        for (i in 0 until 1_600) {
            val tsMs = i * 10L
            val tSec = tsMs / 1_000.0
            val (aUpBase, stanceFrac, isLeft) = asymmetricSpringMassSample(tSec, stepSec, 0.250, 0.250)
            val sgn = if (isLeft) 1.0 else -1.0
            val aUp = if (isLeft) G_MPS2 + 1.35 * (aUpBase - G_MPS2) else G_MPS2 + 0.85 * (aUpBase - G_MPS2)
            if (i % 2 == 0) offCenterEst.onRotationVector(0.0, 0.0, 0.0, 1.0, tsMs, isWorldYawReferenced = false)
            offCenterEst.onGyroscope(0.0, 0.0, if (stanceFrac >= 0.0) 0.80 * sgn * sin(PI * stanceFrac) else -0.15 * sgn, tsMs)
            if (i % 100 == 0) offCenterEst.onTravelHeading(0.0, 2.8, isStationary = false, tsMs)
            val aFwd = if (stanceFrac >= 0.0) -1.1 * cos(PI * stanceFrac) else 0.0
            offCenterEst.onAccSample(aFwd, 0.2 * sin(2.0 * PI * 0.67 * tSec), aUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 164.0)
        }
        assertFalse("Off-center asymmetric impact must NOT latch Mode B-Sym", offCenterEst.isBalanceModeBSymLatchedForTest())
        assertFalse("Off-center asymmetric impact must NOT latch Mode B", offCenterEst.isBalanceModeBLatchedForTest())
        assertNull("Off-center asymmetric impact must keep GCTB null", offCenterEst.latestGroundContactBalancePct)

        // 2. Direct non-finite / zero-amplitude guard in SmartphoneGroundContactBalanceEstimator (G3)
        val rawBal = SmartphoneGroundContactBalanceEstimator()
        rawBal.onTravelHeading(0.0, 2.8, isStationary = false, 0L)
        for (s in 0 until 24) {
            val ts = s * 360L
            val sgn = if (s % 2 == 0) 1.0 else -1.0
            rawBal.onGyroscope(0.0, 0.0, 0.9 * sgn, ts)
            rawBal.recordGridSample(s % SmartphoneRunningDynamicsDsp.HISTORY_CAPACITY, ts, 0.0, 0.0, G_MPS2, 0.0, 0.0, G_MPS2, false, 0.0, 0.0, 0.0, 1.0)
            val badStance = SmartphoneRunningDynamicsDsp.StanceDetectionResult(
                valid = true, gctMs = 250.0, icIdx = s, peakIdx = s, toIdx = s,
                peakMps2 = Double.NaN, amplitudeMps2 = 0.0, midFlankGctMs = Double.NaN
            )
            assertNull("Zero-amplitude/NaN stance must never latch Mode B-Sym", rawBal.onCompletedStance(ts, badStance, 0.0, 0.0, G_MPS2, false))
        }
        assertFalse("Mode B-Sym must stay unlatched on zero-amplitude stances", rawBal.isModeBSymLatchedForTest())

        // 3. Mode A <-> Mode B-Sym switch clears side GCT windows cleanly without mixing widths,
        //    and post-invalidation clears apkRing/ampRing/gctRing requiring >= 16 fresh steps
        val switchEst = SmartphoneRunningDynamicsEstimator()
        fun feedSegment(startMs: Long, samples: Int, highAp: Boolean, gctL: Double, gctR: Double) {
            for (i in 0 until samples) {
                val tsMs = startMs + i * 10L
                val tSec = tsMs / 1_000.0
                val (aUp, stanceFrac, isLeft) = asymmetricSpringMassSample(tSec, stepSec, gctL, gctR)
                val sgn = if (isLeft) 1.0 else -1.0
                val omegaUp = if (stanceFrac >= 0.0) 0.90 * sgn * sin(PI * stanceFrac) else -0.20 * sgn
                if (i % 2 == 0) switchEst.onRotationVector(0.0, 0.0, 0.0, 1.0, tsMs, isWorldYawReferenced = false)
                switchEst.onGyroscope(0.0, 0.0, omegaUp, tsMs)
                if (i % 100 == 0) switchEst.onTravelHeading(0.0, 2.8, isStationary = false, tsMs)
                val aFwd = if (stanceFrac >= 0.0) (if (highAp) -6.5 else -1.0) * cos(PI * stanceFrac) else 0.0
                val aLat = if (stanceFrac >= 0.0) (if (highAp) 1.2 * sgn * sin(PI * stanceFrac) else 0.1 * sin(2.0 * PI * 0.7 * tSec)) else 0.0
                switchEst.onAccSample(aFwd, aLat, aUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 164.0)
            }
        }

        // Phase A: High-AP Mode A @ 52% L
        feedSegment(0L, 1_400, highAp = true, gctL = 0.260, gctR = 0.240)
        assertTrue("Phase A must latch Mode A", switchEst.isBalanceModeALatchedForTest())
        assertFalse("Phase A must keep Mode B unlatched", switchEst.isBalanceModeBLatchedForTest())
        assertTrue("Phase A balance ${switchEst.latestGroundContactBalancePct}% must track 52%", abs(switchEst.latestGroundContactBalancePct!! - 52.0) <= 0.8)

        // Phase B: Switch to low-AP front-belt Mode B-Sym @ 48% L (side windows clear immediately on transition)
        feedSegment(14_000L, 1_800, highAp = false, gctL = 0.240, gctR = 0.260)
        assertFalse("Phase B must exit Mode A", switchEst.isBalanceModeALatchedForTest())
        assertTrue("Phase B must latch Mode B-Sym", switchEst.isBalanceModeBSymLatchedForTest())
        assertTrue("Phase B balance ${switchEst.latestGroundContactBalancePct}% must converge cleanly to 48%", abs(switchEst.latestGroundContactBalancePct!! - 48.0) <= 0.8)

        // Phase C: Travel-heading invalidation clears apkRing/ampRing/gctRing -> < 16 fresh steps stay null, >= 16 re-arm
        switchEst.onTravelHeadingInvalidated()
        assertNull("Invalidation must clear GCTB", switchEst.latestGroundContactBalancePct)
        assertFalse("Invalidation must clear Mode B-Sym latch", switchEst.isBalanceModeBSymLatchedForTest())
        feedSegment(32_500L, 380, highAp = false, gctL = 0.260, gctR = 0.240) // ~10 steps < 16
        assertNull("Fewer than 16 fresh post-invalidation front-belt steps must stay null", switchEst.latestGroundContactBalancePct)
        feedSegment(36_300L, 1_100, highAp = false, gctL = 0.260, gctR = 0.240)
        assertNotNull("Fresh >= 16-step front-belt burst must re-arm Mode B-Sym", switchEst.latestGroundContactBalancePct)
        assertTrue("Re-armed front-belt burst must latch Mode B-Sym", switchEst.isBalanceModeBSymLatchedForTest())

        // Phase D: Walking (< 130 spm) & RUN_HANDHELD suppress cleanly with zero leaks
        for (i in 0 until 250) {
            val tsMs = 47_310L + i * 10L
            val tSec = tsMs / 1_000.0
            val aUp = springMassWorldUpMps2(tSec, 0.571, 0.380)
            if (i % 100 == 0) switchEst.onTravelHeading(0.0, 1.4, isStationary = false, tsMs)
            switchEst.onAccSample(0.0, 0.0, aUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 105.0)
        }
        assertNull("Walking < 130 spm must suppress GCTB cleanly", switchEst.latestGroundContactBalancePct)
        assertFalse("Walking < 130 spm must clear Mode B-Sym latch", switchEst.isBalanceModeBSymLatchedForTest())
        switchEst.onCarriageModeChanged(PhoneCarriageMode.RUN_HANDHELD)
        assertNull("RUN_HANDHELD must keep GCTB null", switchEst.latestGroundContactBalancePct)
    }

    /**
     * Generates an asymmetric spring-mass stride with realistic step-interval parity (`stepL`, `stepR`)
     * so `bal(GCT)` and `bal(T_step_after)` both reflect true bilateral running asymmetry, plus smooth
     * `C^1` pelvic-roll angular velocity `omegaRoll` and its exact time derivative `alphaRoll`.
     */
    private data class RollCoupledStepSample(
        val aComUpMps2: Double,
        val stanceFrac: Double,
        val isLeft: Boolean,
        val omegaRollRadps: Double,
        val alphaRollRadps2: Double
    )

    private fun rollCoupledStrideSample(
        tSec: Double, stepL: Double, stepR: Double, gctL: Double, gctR: Double, rollAmpRadps: Double
    ): RollCoupledStepSample {
        val strideSec = stepL + stepR
        val phaseInStride = ((tSec % strideSec) + strideSec) % strideSec
        val isLeft = phaseInStride < stepL
        val stepDur = if (isLeft) stepL else stepR
        val gct = if (isLeft) gctL else gctR
        val localT = if (isLeft) phaseInStride else phaseInStride - stepL
        val stanceFrac = if (localT < gct) localT / gct else -1.0
        val aComUp = if (localT < gct) {
            ((PI * G_MPS2 * stepDur) / (2.0 * gct)) * sin(PI * localT / gct)
        } else 0.0
        // Exact C^1 stance-locked pelvic roll: -sgn * rollAmp * cos(pi * localT / gct) during stance,
        // constant sgn * rollAmp in flight (zero step jumps, strictly antisymmetric across L/R stances)
        val sgn = if (isLeft) 1.0 else -1.0
        val omegaRoll = if (localT < gct) -sgn * rollAmpRadps * cos(PI * localT / gct) else sgn * rollAmpRadps
        val alphaRoll = if (localT < gct) sgn * rollAmpRadps * (PI / gct) * sin(PI * localT / gct) else 0.0
        return RollCoupledStepSample(aComUp, stanceFrac, isLeft, omegaRoll, alphaRoll)
    }

    @Test
    @Tst("TST-FIL-089.1")
    fun gctBalance_modeBCompEulerRollLeverArm_compensatesOffCenterFrontBeltAndTracks52And48Pct_tstFil089_1() {
        val pitch = Math.toRadians(28.0); val roll = Math.toRadians(-18.0)
        val qMount = quatMul(
            sin(pitch / 2.0), 0.0, 0.0, cos(pitch / 2.0),
            0.0, sin(roll / 2.0), 0.0, cos(roll / 2.0)
        )
        // Rigid-body lever arm k = +0.09 m (9 cm off midline) creates large raw apkAsym > 0.55 -> Mode B-Sym stays off
        val leverArmM = 0.09
        val cases = listOf(
            // (stepL, stepR, gctL, gctR, expectedPct): dtAfter(L) = stepL + (gctR-gctL)/2 -> 52.05% and 47.95%
            doubleArrayOf(0.390, 0.340, 0.260, 0.240, 52.0),
            doubleArrayOf(0.340, 0.390, 0.240, 0.260, 48.0)
        )
        for (c in cases) {
            val stepL = c[0]; val stepR = c[1]; val gctL = c[2]; val gctR = c[3]; val expectedPct = c[4]
            val est = SmartphoneRunningDynamicsEstimator()
            for (i in 0 until 2_800) {
                val tsMs = i * 10L
                val tSec = tsMs / 1_000.0
                val s = rollCoupledStrideSample(tSec, stepL, stepR, gctL, gctR, rollAmpRadps = 3.8)
                val sgn = if (s.isLeft) 1.0 else -1.0
                val omegaUp = if (s.stanceFrac >= 0.0) 0.85 * sgn * sin(PI * s.stanceFrac) else -0.15 * sgn
                if (i % 2 == 0) {
                    est.onRotationVector(qMount[0], qMount[1], qMount[2], qMount[3], tsMs, isWorldYawReferenced = false)
                }
                val (gx, gy, gz) = worldToBody(s.omegaRollRadps, 0.0, omegaUp, qMount[0], qMount[1], qMount[2], qMount[3])
                est.onGyroscope(gx, gy, gz, tsMs)
                if (i % 100 == 0) est.onTravelHeading(0.3, 2.9, isStationary = false, tsMs)
                // Euler rigid-body vertical acceleration at off-center phone: a_phone,z = a_COM,z + k * alpha_roll
                val aPhoneUp = s.aComUpMps2 + leverArmM * s.alphaRollRadps2
                val aFwd = if (s.stanceFrac >= 0.0) -1.0 * cos(PI * s.stanceFrac) else 0.0
                val aLat = 0.2 * sin(2.0 * PI * 0.73 * tSec)
                val (bx, by, bz) = worldToBody(aFwd, aLat, aPhoneUp, qMount[0], qMount[1], qMount[2], qMount[3])
                est.onAccSample(bx, by, bz, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 164.0)
            }
            val bal = est.latestGroundContactBalancePct
            assertNotNull("Off-center roll-coupled front-belt ($expectedPct%) must publish GCTB", bal)
            assertFalse("Low-AP off-center front-belt must NOT latch Mode A", est.isBalanceModeALatchedForTest())
            assertFalse("Raw roll-coupled impact asymmetry must keep Mode B-Sym unlatched", est.isBalanceModeBSymLatchedForTest())
            assertTrue("Mode B-Comp must latch after Euler roll compensation", est.isBalanceModeBCompLatchedForTest())
            assertTrue("isBalanceModeBLatchedForTest must include Mode B-Comp", est.isBalanceModeBLatchedForTest())
            assertTrue(
                "Mode B-Comp balance $bal% must track $expectedPct% within +/-0.8%",
                abs(bal!! - expectedPct) <= 0.8
            )
        }

        // Verify Mode B-Sym -> Mode B-Comp transition clears all side windows cleanly and converges to 48%
        val transEst = SmartphoneRunningDynamicsEstimator()
        for (i in 0 until 1_600) {
            val tsMs = i * 10L
            val tSec = tsMs / 1_000.0
            val s = rollCoupledStrideSample(tSec, 0.380, 0.350, 0.260, 0.240, rollAmpRadps = 0.0)
            val sgn = if (s.isLeft) 1.0 else -1.0
            val omegaUp = if (s.stanceFrac >= 0.0) 0.85 * sgn * sin(PI * s.stanceFrac) else -0.15 * sgn
            if (i % 2 == 0) transEst.onRotationVector(0.0, 0.0, 0.0, 1.0, tsMs, isWorldYawReferenced = false)
            transEst.onGyroscope(0.0, 0.0, omegaUp, tsMs)
            if (i % 100 == 0) transEst.onTravelHeading(0.0, 2.9, isStationary = false, tsMs)
            val aFwd = if (s.stanceFrac >= 0.0) -1.0 * cos(PI * s.stanceFrac) else 0.0
            transEst.onAccSample(aFwd, 0.1 * sin(2.0 * PI * 0.7 * tSec), s.aComUpMps2, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 164.0)
        }
        assertTrue("Centered phase must latch Mode B-Sym", transEst.isBalanceModeBSymLatchedForTest())
        assertTrue("Centered phase must track 52%", abs(transEst.latestGroundContactBalancePct!! - 52.0) <= 0.8)

        for (i in 0 until 2_800) {
            val tsMs = 16_000L + i * 10L
            val tSec = tsMs / 1_000.0
            val s = rollCoupledStrideSample(tSec, 0.340, 0.390, 0.240, 0.260, rollAmpRadps = 3.8)
            val sgn = if (s.isLeft) 1.0 else -1.0
            val omegaUp = if (s.stanceFrac >= 0.0) 0.85 * sgn * sin(PI * s.stanceFrac) else -0.15 * sgn
            if (i % 2 == 0) transEst.onRotationVector(0.0, 0.0, 0.0, 1.0, tsMs, isWorldYawReferenced = false)
            transEst.onGyroscope(s.omegaRollRadps, 0.0, omegaUp, tsMs)
            if (i % 100 == 0) transEst.onTravelHeading(0.0, 2.9, isStationary = false, tsMs)
            val aFwd = if (s.stanceFrac >= 0.0) -1.0 * cos(PI * s.stanceFrac) else 0.0
            transEst.onAccSample(aFwd, 0.1 * sin(2.0 * PI * 0.7 * tSec), s.aComUpMps2 + leverArmM * s.alphaRollRadps2, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 164.0)
        }
        assertFalse("Shifted phase must exit Mode B-Sym", transEst.isBalanceModeBSymLatchedForTest())
        assertTrue("Shifted phase must latch Mode B-Comp", transEst.isBalanceModeBCompLatchedForTest())
        assertTrue(
            "Shifted Mode B-Comp balance ${transEst.latestGroundContactBalancePct}% must converge to 48%",
            abs(transEst.latestGroundContactBalancePct!! - 48.0) <= 0.8
        )
    }

    @Test
    @Tst("TST-FIL-089.2")
    fun gctBalance_modeBCompRejectsUncompensatedBiasAndResetsCleanlyOnInvalidation_tstFil089_2() {
        // 1. Non-rigidly biased off-center stream (|crossBiasEma| > 1.15%): symmetric step timing (50/50)
        //    but strongly biased unilateral contact width (56% L) + impact gain (1.45x L / 0.75x R) -> must stay null!
        val biasedEst = SmartphoneRunningDynamicsEstimator()
        for (i in 0 until 2_800) {
            val tsMs = i * 10L
            val tSec = tsMs / 1_000.0
            val s = rollCoupledStrideSample(tSec, 0.365, 0.365, 0.280, 0.220, rollAmpRadps = 2.4)
            val sgn = if (s.isLeft) 1.0 else -1.0
            val omegaUp = if (s.stanceFrac >= 0.0) 0.85 * sgn * sin(PI * s.stanceFrac) else -0.15 * sgn
            if (i % 2 == 0) biasedEst.onRotationVector(0.0, 0.0, 0.0, 1.0, tsMs, isWorldYawReferenced = false)
            biasedEst.onGyroscope(s.omegaRollRadps, 0.0, omegaUp, tsMs)
            if (i % 100 == 0) biasedEst.onTravelHeading(0.0, 2.9, isStationary = false, tsMs)
            val gain = if (s.isLeft) 1.45 else 0.75
            val aUp = G_MPS2 + gain * (s.aComUpMps2 - G_MPS2) + 0.07 * s.alphaRollRadps2
            val aFwd = if (s.stanceFrac >= 0.0) -1.0 * cos(PI * s.stanceFrac) else 0.0
            biasedEst.onAccSample(aFwd, 0.1 * sin(2.0 * PI * 0.7 * tSec), aUp, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 164.0)
        }
        assertFalse("Non-rigid biased stream must NOT latch Mode B-Sym", biasedEst.isBalanceModeBSymLatchedForTest())
        assertFalse("Non-rigid biased stream (|crossBiasEma| > 1.15%) must NOT latch Mode B-Comp", biasedEst.isBalanceModeBCompLatchedForTest())
        assertNull("Non-rigid biased stream must keep GCTB null", biasedEst.latestGroundContactBalancePct)

        // 2. Direct WaistBeltLeverArmCompensator numerical stability & zero-gyro / non-finite / gravity-projection guards
        val comp = WaistBeltLeverArmCompensator()
        val compOut = WaistBeltLeverArmCompensator.CompensatedStanceResult()
        val fakeStance = DoubleArray(SmartphoneRunningDynamicsDsp.HISTORY_CAPACITY)
        // First sample with huge gyro must NOT create a finite-diff impulse (hasPrevGyro = false)
        comp.recordGridSample(0, 50.0, -40.0, 30.0, 0.0, 0.0, 1.0, validGravity = true)
        // Non-finite and invalid-gravity samples must reset cleanly without NaN contamination
        comp.recordGridSample(1, Double.NaN, 0.0, 0.0, 0.0, 0.0, 1.0, validGravity = true)
        comp.recordGridSample(2, 1.0, 2.0, 3.0, 0.0, 0.0, 1.0, validGravity = false)
        // Zero-gyro feeding must keep leverArmMeters == 0.0 (< 0.02 m)
        for (i in 0 until 200) {
            comp.recordGridSample(i % SmartphoneRunningDynamicsDsp.HISTORY_CAPACITY, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0, validGravity = true)
            fakeStance[i % SmartphoneRunningDynamicsDsp.HISTORY_CAPACITY] = if (i % 36 in 10..26) 15.0 else -9.8
        }
        assertFalse("Out-of-range peakIdx must return false safely", comp.onStance(-1, 1, 0.0, 0.0, 1.0, fakeStance, 200, compOut))
        assertEquals("Zero-gyro compensator must keep |k| == 0.0", 0.0, comp.currentLeverArmMeters(), 1e-12)

        // 3. Invalidation & > 500 ms gap clear compensator + crossBiasEma, emitting a single null and requiring fresh warm-up
        var nullCallbacks = 0
        val resetEst = SmartphoneRunningDynamicsEstimator(onGroundContactBalance = { if (it == null) nullCallbacks++ })
        fun feedCompSegment(startMs: Long, samples: Int) {
            for (i in 0 until samples) {
                val tsMs = startMs + i * 10L
                val tSec = tsMs / 1_000.0
                val s = rollCoupledStrideSample(tSec, 0.385, 0.345, 0.260, 0.240, rollAmpRadps = 3.8)
                val sgn = if (s.isLeft) 1.0 else -1.0
                val omegaUp = if (s.stanceFrac >= 0.0) 0.85 * sgn * sin(PI * s.stanceFrac) else -0.15 * sgn
                if (i % 2 == 0) resetEst.onRotationVector(0.0, 0.0, 0.0, 1.0, tsMs, isWorldYawReferenced = false)
                resetEst.onGyroscope(s.omegaRollRadps, 0.0, omegaUp, tsMs)
                if (i % 100 == 0) resetEst.onTravelHeading(0.0, 2.9, isStationary = false, tsMs)
                val aFwd = if (s.stanceFrac >= 0.0) -1.0 * cos(PI * s.stanceFrac) else 0.0
                resetEst.onAccSample(aFwd, 0.1 * sin(2.0 * PI * 0.7 * tSec), s.aComUpMps2 + 0.06 * s.alphaRollRadps2, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 164.0)
            }
        }
        feedCompSegment(0L, 2_800)
        assertTrue("Initial segment must latch Mode B-Comp", resetEst.isBalanceModeBCompLatchedForTest())
        assertNotNull("Initial Mode B-Comp must publish GCTB", resetEst.latestGroundContactBalancePct)

        val nullsBefore = nullCallbacks
        resetEst.onTravelHeadingInvalidated()
        resetEst.onTravelHeadingInvalidated()
        assertEquals("Repeated invalidation must emit at most a single null callback", nullsBefore + 1, nullCallbacks)
        assertFalse("Invalidation must clear Mode B-Comp latch", resetEst.isBalanceModeBCompLatchedForTest())
        assertNull("Invalidation must clear GCTB", resetEst.latestGroundContactBalancePct)

        // < 30 fresh post-invalidation steps (~22 steps = 800 samples) must stay null while crossBiasEma warms up
        feedCompSegment(28_000L, 800)
        assertFalse("Fewer than 30 fresh post-invalidation steps must not re-latch Mode B-Comp", resetEst.isBalanceModeBCompLatchedForTest())
        assertNull("Fewer than 30 fresh post-invalidation steps must keep GCTB null", resetEst.latestGroundContactBalancePct)

        // Full fresh burst re-arms Mode B-Comp cleanly
        feedCompSegment(36_000L, 2_800)
        assertTrue("Fresh post-invalidation burst must re-arm Mode B-Comp", resetEst.isBalanceModeBCompLatchedForTest())
        assertNotNull("Re-armed Mode B-Comp must resume publishing GCTB", resetEst.latestGroundContactBalancePct)

        // > 500 ms ACC gap resets compensator & latches immediately
        feedCompSegment(65_000L, 100)
        assertFalse("> 500 ms ACC gap must reset Mode B-Comp latch", resetEst.isBalanceModeBCompLatchedForTest())
        assertNull("> 500 ms ACC gap must suppress GCTB", resetEst.latestGroundContactBalancePct)

        // 4. Mid-run single-foot reconstruction loss while raw stances & alternating pelvic yaw continue
        //    MUST unlatch Mode B-Comp to null within MB_COMP_MAX_CONSECUTIVE_MISSES stances (no frozen telemetry),
        //    enforce fresh MIN_CONF_STEPS warm-up, and re-latch cleanly to post-recovery balance once valid pairs resume.
        val staleEvents = ArrayList<Double?>()
        val staleEst = SmartphoneRunningDynamicsEstimator(onGroundContactBalance = staleEvents::add)
        fun feedRollSegment(startMs: Long, samples: Int, stepL: Double, stepR: Double, gctL: Double, gctR: Double) {
            for (i in 0 until samples) {
                val tsMs = startMs + i * 10L; val tSec = tsMs / 1_000.0
                val s = rollCoupledStrideSample(tSec, stepL, stepR, gctL, gctR, rollAmpRadps = 3.8)
                val sgn = if (s.isLeft) 1.0 else -1.0
                val omegaUp = if (s.stanceFrac >= 0.0) 0.85 * sgn * sin(PI * s.stanceFrac) else -0.15 * sgn
                if (i % 2 == 0) staleEst.onRotationVector(0.0, 0.0, 0.0, 1.0, tsMs, isWorldYawReferenced = false)
                staleEst.onGyroscope(s.omegaRollRadps, 0.0, omegaUp, tsMs)
                if (i % 100 == 0) staleEst.onTravelHeading(0.0, 2.9, isStationary = false, tsMs)
                val aFwd = if (s.stanceFrac >= 0.0) -1.0 * cos(PI * s.stanceFrac) else 0.0
                staleEst.onAccSample(aFwd, 0.1 * sin(2.0 * PI * 0.7 * tSec), s.aComUpMps2 + 0.09 * s.alphaRollRadps2, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 164.0)
            }
        }
        // Phase A: Latch Mode B-Comp on 52.0% L
        feedRollSegment(0L, 2_800, 0.390, 0.340, 0.260, 0.240)
        assertTrue("Phase A must latch Mode B-Comp", staleEst.isBalanceModeBCompLatchedForTest())
        assertTrue("Phase A must track 52%", abs(staleEst.latestGroundContactBalancePct!! - 52.0) <= 0.8)

        // Phase B: Single-foot reconstruction failure (huge left-stance gyro roll drives compPeak <= 0 while
        //          raw detectStanceDuration still succeeds and pelvic yaw omega_Up still alternates cleanly).
        val staleNullsBefore = staleEvents.count { it == null }
        for (i in 0 until 450) { // ~12 stances (> 8 consecutive misses)
            val tsMs = 28_000L + i * 10L; val tSec = tsMs / 1_000.0
            val s = rollCoupledStrideSample(tSec, 0.390, 0.340, 0.260, 0.240, rollAmpRadps = 14.0)
            val sgn = if (s.isLeft) 1.0 else -1.0
            val omegaUp = if (s.stanceFrac >= 0.0) 0.85 * sgn * sin(PI * s.stanceFrac) else -0.15 * sgn
            if (i % 2 == 0) staleEst.onRotationVector(0.0, 0.0, 0.0, 1.0, tsMs, isWorldYawReferenced = false)
            // Left stance carries extreme uncoupled gyro roll -> compPeak <= 0; Right stance has zero roll -> prevCompValid always false
            val omegaRoll = if (s.isLeft) s.omegaRollRadps else 0.0
            staleEst.onGyroscope(omegaRoll, 0.0, omegaUp, tsMs)
            if (i % 100 == 0) staleEst.onTravelHeading(0.0, 2.9, isStationary = false, tsMs)
            val aFwd = if (s.stanceFrac >= 0.0) -1.0 * cos(PI * s.stanceFrac) else 0.0
            staleEst.onAccSample(aFwd, 0.1 * sin(2.0 * PI * 0.7 * tSec), s.aComUpMps2, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 164.0)
        }
        assertFalse("Sustained reconstruction loss must unlatch Mode B-Comp within 8 stances", staleEst.isBalanceModeBCompLatchedForTest())
        assertNull("Sustained reconstruction loss must clear GCTB to null instead of freezing", staleEst.latestGroundContactBalancePct)
        assertEquals("Unlatch on staleness must emit a single null callback", staleNullsBefore + 1, staleEvents.count { it == null })

        // Phase C: Fewer than 16 fresh post-recovery stances (~10 stances = 360 samples) must stay null
        feedRollSegment(32_500L, 360, 0.340, 0.390, 0.240, 0.260)
        assertFalse("< 16 fresh stances after staleness clear must stay unlatched", staleEst.isBalanceModeBCompLatchedForTest())
        assertNull("< 16 fresh stances after staleness clear must keep GCTB null", staleEst.latestGroundContactBalancePct)

        // Phase D: Full fresh compensated burst cleanly re-latches Mode B-Comp and tracks 48.0% L (no stale pre-shift data)
        feedRollSegment(36_100L, 2_800, 0.340, 0.390, 0.240, 0.260)
        assertTrue("Valid compensated pairs resuming must re-latch Mode B-Comp", staleEst.isBalanceModeBCompLatchedForTest())
        assertNotNull("Re-latched Mode B-Comp must publish GCTB", staleEst.latestGroundContactBalancePct)
        assertTrue(
            "Re-latched Mode B-Comp ${staleEst.latestGroundContactBalancePct}% must track post-recovery 48.0% within +/-0.8%",
            abs(staleEst.latestGroundContactBalancePct!! - 48.0) <= 0.8
        )
    }
}
