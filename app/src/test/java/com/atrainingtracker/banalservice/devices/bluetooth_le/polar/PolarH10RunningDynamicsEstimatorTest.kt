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

package com.atrainingtracker.banalservice.devices.bluetooth_le.polar

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-JVM unit tests for [PolarH10RunningDynamicsEstimator] (`ATT-8018`, `REQ-SET-116.2`, `TST-SET-118.1`, `TST-SET-118.2`).
 */
class PolarH10RunningDynamicsEstimatorTest {

    @Test
    fun testRunningPaces_150To195Spm_yieldDriftFreeVoAnd5MsGctBounds() {
        // TST-SET-118.1
        val voHistory = mutableListOf<Double?>()
        val gctHistory = mutableListOf<Double?>()
        val estimator = PolarH10RunningDynamicsEstimator(
            onVerticalOscillation = { voHistory.add(it) },
            onGroundContactTime = { gctHistory.add(it) }
        )

        // Pace 1: 150 steps/min, ~9.5 cm vertical oscillation -> sustained 12s run verifying zero drift
        feedRunningStream(
            estimator = estimator,
            startMs = 0L,
            durationMs = 12_000L,
            cadenceStepsPerMin = 150.0,
            trueVoCm = 9.5,
            tiltX = 0.0,
            tiltY = 0.0,
            tiltZ = 1.0
        )

        val vo150 = estimator.latestVerticalOscillationCm
        val gct150 = estimator.latestGroundContactTimeMs
        assertNotNull("VO must be populated at 150 spm", vo150)
        assertNotNull("GCT must be populated at 150 spm", gct150)
        assertTrue("VO at 150 spm must be within 5.0..13.0 cm (got $vo150)", vo150!! in 5.0..13.0)
        assertTrue("VO at 150 spm should track ~9.5 cm within tolerance (got $vo150)", abs(vo150 - 9.5) <= 1.8)
        assertTrue("GCT at 150 spm must be within 140..400 ms (got $gct150)", gct150!! in 140.0..400.0)

        // Verify drift-free stability across early vs late rolling estimates
        val nonNullVos = voHistory.filterNotNull()
        assertTrue("Must emit multiple VO updates during 12s run", nonNullVos.size >= 20)
        assertTrue(
            "Rolling VO must remain drift-free over sustained run (early=${nonNullVos[5]}, late=${nonNullVos.last()})",
            abs(nonNullVos.last() - nonNullVos[5]) <= 1.5
        )

        // Pace 2: 195 steps/min, ~7.2 cm vertical oscillation -> faster stride stays within physiological bounds
        estimator.reset()
        voHistory.clear()
        gctHistory.clear()
        feedRunningStream(
            estimator = estimator,
            startMs = 0L,
            durationMs = 10_000L,
            cadenceStepsPerMin = 195.0,
            trueVoCm = 7.2,
            tiltX = 0.0,
            tiltY = 0.0,
            tiltZ = 1.0
        )

        val vo195 = estimator.latestVerticalOscillationCm
        val gct195 = estimator.latestGroundContactTimeMs
        assertNotNull(vo195)
        assertNotNull(gct195)
        assertTrue("VO at 195 spm must be within 5.0..13.0 cm (got $vo195)", vo195!! in 5.0..13.0)
        assertTrue("VO at 195 spm should track ~7.2 cm within tolerance (got $vo195)", abs(vo195 - 7.2) <= 1.8)
        assertTrue("GCT at 195 spm must be within 140..400 ms (got $gct195)", gct195!! in 140.0..400.0)
        assertTrue("Higher cadence (195 spm) GCT ($gct195) should be <= slower cadence (150 spm) GCT ($gct150)", gct195 <= gct150)
    }

    @Test
    fun testTiltedVerticalAlignment_recoversConsistentVoAndGctUnderChestRotation() {
        // TST-SET-118.1
        val uprightEstimator = PolarH10RunningDynamicsEstimator()
        feedRunningStream(
            estimator = uprightEstimator,
            startMs = 0L,
            durationMs = 10_000L,
            cadenceStepsPerMin = 172.0,
            trueVoCm = 8.4,
            tiltX = 0.0,
            tiltY = 0.0,
            tiltZ = 1.0
        )

        // Rotated / leaned chest strap orientation (~35 deg lean + inversion)
        val tiltedEstimator = PolarH10RunningDynamicsEstimator()
        val gx = 0.42
        val gy = -0.35
        val gz = -0.8371977 // unit vector length = 1.0
        feedRunningStream(
            estimator = tiltedEstimator,
            startMs = 0L,
            durationMs = 10_000L,
            cadenceStepsPerMin = 172.0,
            trueVoCm = 8.4,
            tiltX = gx,
            tiltY = gy,
            tiltZ = gz
        )

        val uprightVo = uprightEstimator.latestVerticalOscillationCm!!
        val tiltedVo = tiltedEstimator.latestVerticalOscillationCm!!
        val uprightGct = uprightEstimator.latestGroundContactTimeMs!!
        val tiltedGct = tiltedEstimator.latestGroundContactTimeMs!!

        assertTrue("Tilted VO ($tiltedVo) must match upright VO ($uprightVo)", abs(tiltedVo - uprightVo) <= 0.5)
        assertTrue("Tilted GCT ($tiltedGct) must match upright GCT ($uprightGct)", abs(tiltedGct - uprightGct) <= 10.0)
    }

    @Tst("TST-SET-118.2")
    @Test
    fun testWalkingBelow130Spm_suppressesGctCleanly() {
        // TST-SET-118.2
        val voEvents = mutableListOf<Double?>()
        val gctEvents = mutableListOf<Double?>()
        val estimator = PolarH10RunningDynamicsEstimator(
            onVerticalOscillation = { voEvents.add(it) },
            onGroundContactTime = { gctEvents.add(it) }
        )

        // Start running at 170 spm -> produces valid VO & GCT
        feedRunningStream(
            estimator = estimator,
            startMs = 0L,
            durationMs = 6_000L,
            cadenceStepsPerMin = 170.0,
            trueVoCm = 8.5,
            tiltX = 0.0,
            tiltY = 0.0,
            tiltZ = 1.0
        )
        assertNotNull("Active running must emit valid VO", estimator.latestVerticalOscillationCm)
        assertNotNull("Active running must emit valid GCT", estimator.latestGroundContactTimeMs)

        // Slow to walking (< 130 spm = 108 spm) -> must cleanly suppress both VO & GCT to null
        estimator.setCurrentCadenceStepsPerMin(108.0)
        val voEventsBeforeWalk = voEvents.size
        feedRunningStream(
            estimator = estimator,
            startMs = 6_005L,
            durationMs = 5_000L,
            cadenceStepsPerMin = 108.0,
            trueVoCm = 5.2,
            tiltX = 0.0,
            tiltY = 0.0,
            tiltZ = 1.0
        )

        assertNull("Walking (< 130 spm) must suppress VO to null", estimator.latestVerticalOscillationCm)
        assertNull("Walking (< 130 spm) must suppress GCT to null", estimator.latestGroundContactTimeMs)
        assertTrue("VO suppression callback must emit null", voEvents.lastOrNull() == null)
        assertTrue("GCT suppression callback must emit null", gctEvents.lastOrNull() == null)
        val walkNullVoCount = voEvents.drop(voEventsBeforeWalk).count { it == null }
        assertEquals("Walking must emit VO null exactly once without redundant null spam", 1, walkNullVoCount)
    }

    @Tst("TST-SET-118.2")
    @Test
    fun testWalkingBelow130Spm_withoutExternalCadence_suppressesVoAndGctCleanly_TST_SET_118_2() {
        val voEvents = mutableListOf<Double?>()
        val gctEvents = mutableListOf<Double?>()
        val estimator = PolarH10RunningDynamicsEstimator(
            onVerticalOscillation = { voEvents.add(it) },
            onGroundContactTime = { gctEvents.add(it) }
        )

        // Standalone running at 165 spm (externalCadenceStepsPerMin stays 0.0)
        feedRunningStream(
            estimator = estimator,
            startMs = 0L,
            durationMs = 6_000L,
            cadenceStepsPerMin = 165.0,
            trueVoCm = 8.2,
            tiltX = 0.0,
            tiltY = 0.0,
            tiltZ = 1.0
        )
        assertNotNull("Standalone running must emit valid VO", estimator.latestVerticalOscillationCm)
        assertNotNull("Standalone running must emit valid GCT", estimator.latestGroundContactTimeMs)

        // Slow to standalone walking (104 spm < 130 spm, no external cadence set)
        val voEventsBeforeWalk = voEvents.size
        feedRunningStream(
            estimator = estimator,
            startMs = 6_005L,
            durationMs = 5_000L,
            cadenceStepsPerMin = 104.0,
            trueVoCm = 7.8,
            tiltX = 0.0,
            tiltY = 0.0,
            tiltZ = 1.0
        )

        assertNull("Standalone walking (< 130 spm) must suppress VO to null", estimator.latestVerticalOscillationCm)
        assertNull("Standalone walking (< 130 spm) must suppress GCT to null", estimator.latestGroundContactTimeMs)
        assertTrue("Standalone VO suppression callback must emit null", voEvents.lastOrNull() == null)
        val walkNullVoCount = voEvents.drop(voEventsBeforeWalk).count { it == null }
        assertEquals("Standalone walking must emit VO null once without redundant null spam", 1, walkNullVoCount)
    }

    @Tst("TST-SET-118.2")
    @Test
    fun testWalkingCadenceBoundary_129Point9SuppressesAnd130Point0PublishesVo_TST_SET_118_2() {
        val voEvents = mutableListOf<Double?>()
        val estimator = PolarH10RunningDynamicsEstimator(
            onVerticalOscillation = { voEvents.add(it) }
        )

        // Establish active running VO at 165 spm
        feedRunningStream(
            estimator = estimator,
            startMs = 0L,
            durationMs = 5_000L,
            cadenceStepsPerMin = 165.0,
            trueVoCm = 8.4,
            tiltX = 0.0,
            tiltY = 0.0,
            tiltZ = 1.0
        )
        assertNotNull("Running must populate VO before boundary test", estimator.latestVerticalOscillationCm)

        // Exact 500 ms step period (120.0 spm): with external 139.8 -> effective = 129.9 < 130.0 (suppress!)
        estimator.setCurrentCadenceStepsPerMin(139.8)
        feedRunningStream(
            estimator = estimator,
            startMs = 5_005L,
            durationMs = 4_000L,
            cadenceStepsPerMin = 120.0,
            trueVoCm = 8.0,
            tiltX = 0.0,
            tiltY = 0.0,
            tiltZ = 1.0
        )
        assertNull("Effective cadence 129.9 spm must suppress VO to null", estimator.latestVerticalOscillationCm)
        assertTrue("Boundary suppression must emit null", voEvents.lastOrNull() == null)

        // Exact 500 ms step period (120.0 spm): with external 140.0 -> effective = 130.0 >= 130.0 (publish!)
        estimator.setCurrentCadenceStepsPerMin(140.0)
        feedRunningStream(
            estimator = estimator,
            startMs = 9_010L,
            durationMs = 4_000L,
            cadenceStepsPerMin = 120.0,
            trueVoCm = 8.0,
            tiltX = 0.0,
            tiltY = 0.0,
            tiltZ = 1.0
        )
        val boundaryVo = estimator.latestVerticalOscillationCm
        assertNotNull("Effective cadence 130.0 spm must publish VO", boundaryVo)
        assertTrue("Boundary 130.0 spm VO must stay in 5.0..13.0 cm (got $boundaryVo)", boundaryVo!! in 5.0..13.0)
    }

    @Tst("TST-SET-118.2")
    @Test
    fun testWalkToRunRecovery_clearsVoRollingWindowWithoutStaleWalkingSamples_TST_SET_118_2() {
        val voEvents = mutableListOf<Double?>()
        val estimator = PolarH10RunningDynamicsEstimator(
            onVerticalOscillation = { voEvents.add(it) }
        )

        // 1. Initial running at 170 spm, ~9.5 cm
        estimator.setCurrentCadenceStepsPerMin(170.0)
        feedRunningStream(
            estimator = estimator,
            startMs = 0L,
            durationMs = 6_000L,
            cadenceStepsPerMin = 170.0,
            trueVoCm = 9.5,
            tiltX = 0.0,
            tiltY = 0.0,
            tiltZ = 1.0
        )
        assertNotNull("Initial run must populate VO", estimator.latestVerticalOscillationCm)

        // 2. High-displacement uphill walk at 104 spm (12.0 cm) -> must suppress VO & clear 6-step window
        estimator.setCurrentCadenceStepsPerMin(104.0)
        feedRunningStream(
            estimator = estimator,
            startMs = 6_005L,
            durationMs = 5_000L,
            cadenceStepsPerMin = 104.0,
            trueVoCm = 12.0,
            tiltX = 0.0,
            tiltY = 0.0,
            tiltZ = 1.0
        )
        assertNull("Walking segment must suppress VO to null", estimator.latestVerticalOscillationCm)

        // 3. Resume running at 175 spm with distinctly lower VO (~6.5 cm) -> must recover cleanly without stale 9.5/12.0 cm bias
        val eventsBeforeResume = voEvents.size
        estimator.setCurrentCadenceStepsPerMin(175.0)
        feedRunningStream(
            estimator = estimator,
            startMs = 11_010L,
            durationMs = 5_000L,
            cadenceStepsPerMin = 175.0,
            trueVoCm = 6.5,
            tiltX = 0.0,
            tiltY = 0.0,
            tiltZ = 1.0
        )

        val resumedVos = voEvents.drop(eventsBeforeResume).filterNotNull()
        assertTrue("Resumed running must publish fresh VO updates", resumedVos.size >= 6)
        // Checking index 2 (< 6-step SMOOTH_WINDOW_STEPS) proves clearVoWindow() flushed all prior 9.5/12.0 cm entries
        // (an uncleared 6-step window still holding 3+ stale ~10-12 cm slots would bias index 2 above 8.5 cm).
        val earlyRecoveredVo = resumedVos[2]
        val steadyRecoveredVo = estimator.latestVerticalOscillationCm
        assertNotNull("Resumed running must restore latestVerticalOscillationCm", steadyRecoveredVo)
        assertNotNull("Resumed running must restore latestGroundContactTimeMs", estimator.latestGroundContactTimeMs)
        assertTrue(
            "Early recovered VO ($earlyRecoveredVo) must not carry stale 9.5/12.0 cm samples in 6-step window",
            abs(earlyRecoveredVo - 6.5) <= 1.5
        )
        assertTrue(
            "Steady recovered VO ($steadyRecoveredVo) must track ~6.5 cm within tolerance",
            abs(steadyRecoveredVo!! - 6.5) <= 1.5
        )
    }

    @Test
    fun testStandstillAndLowRateFallback_clearsDynamicsWithoutPhantoms() {
        // TST-SET-118.2
        val estimator = PolarH10RunningDynamicsEstimator()
        feedRunningStream(
            estimator = estimator,
            startMs = 0L,
            durationMs = 6_000L,
            cadenceStepsPerMin = 175.0,
            trueVoCm = 8.0,
            tiltX = 0.0,
            tiltY = 0.0,
            tiltZ = 1.0
        )
        assertNotNull(estimator.latestVerticalOscillationCm)
        assertNotNull(estimator.latestGroundContactTimeMs)

        // 4 seconds of standstill -> clears VO and GCT cleanly
        var tMs = 6_005L
        while (tMs <= 10_000L) {
            estimator.onAccSample(0, 0, 1000, tMs)
            tMs += 5L
        }
        assertNull("Standstill must clear VO to null", estimator.latestVerticalOscillationCm)
        assertNull("Standstill must clear GCT to null", estimator.latestGroundContactTimeMs)

        // Lower sample rate (50 Hz = 20 ms dt) must not emit 200 Hz dynamics
        val lowRateEstimator = PolarH10RunningDynamicsEstimator()
        for (i in 0 until 400) {
            val t = i * 20L
            val aMg = (1000.0 + 700.0 * sin(2.0 * PI * (170.0 / 60.0) * (t / 1000.0))).roundToInt()
            lowRateEstimator.onAccSample(0, 0, aMg, t)
        }
        assertNull("50 Hz fallback stream must suppress 200 Hz VO", lowRateEstimator.latestVerticalOscillationCm)
        assertNull("50 Hz fallback stream must suppress 200 Hz GCT", lowRateEstimator.latestGroundContactTimeMs)
    }

    // REQ-SET-122.3 / TST-SET-124.3
    @Test
    fun testResetForGap_afterLowRate100HzBurst_recoversOn200HzAsymmetricWaveform_TST_SET_124_3() {
        val estimator = PolarH10RunningDynamicsEstimator()

        // 1. Feed 3 s of 100 Hz (dt = 10 ms) running ACC -> avgDtMs converges to 10 ms > 7.5 ms, suppressing VO/GCT
        val stepPeriodSec = 60.0 / 162.0
        for (i in 0 until 300) {
            val tMs = i * 10L
            val aMg = (1000.0 + 900.0 * cos(2.0 * PI * (tMs / 1000.0) / stepPeriodSec)).roundToInt()
            estimator.onAccSample(0, 0, aMg, tMs)
        }
        assertNull("Sustained 100 Hz stream must keep VO suppressed", estimator.latestVerticalOscillationCm)
        assertNull("Sustained 100 Hz stream must keep GCT suppressed", estimator.latestGroundContactTimeMs)

        // 2. Introduce > 500 ms renegotiation/BLE gap triggering resetForGap(), then stream 200 Hz asymmetric stance/flight running waveform (162 spm, GCT ~240 ms)
        val resumeStartMs = 3_800L
        val gctSec = 0.240
        val stanceAmpMps2 = 9.80665 * stepPeriodSec * PI / (2.0 * gctSec)
        estimator.setCurrentCadenceStepsPerMin(162.0)
        for (i in 0 until 1600) {
            val tMs = resumeStartMs + i * 5L
            val phaseSec = ((i * 0.005) % stepPeriodSec)
            val aDynMps2 = if (phaseSec < gctSec) {
                stanceAmpMps2 * sin(PI * phaseSec / gctSec) - 9.80665
            } else {
                -9.80665
            }
            val zMg = (1000.0 + (aDynMps2 / 9.80665) * 1000.0).roundToInt()
            estimator.onAccSample(0, 0, zMg, tMs)
        }

        val recoveredVo = estimator.latestVerticalOscillationCm
        val recoveredGct = estimator.latestGroundContactTimeMs
        assertNotNull("resetForGap must clear poisoned 100 Hz avgDtMs so 200 Hz VO recovers", recoveredVo)
        assertNotNull("resetForGap must clear poisoned 100 Hz avgDtMs so 200 Hz GCT recovers", recoveredGct)
        assertTrue("Recovered VO must stay within physiological 5.0..13.0 cm (got $recoveredVo)", recoveredVo!! in 5.0..13.0)
        assertTrue("Recovered GCT must stay within physiological 140..400 ms (got $recoveredGct)", recoveredGct!! in 140.0..400.0)
    }

    @Tst("TST-FIL-079.1")
    @Test
    fun subSampleCrossingInterpolation_eliminates5MsQuantizationWhilePreservingCalibratedGct_tstFil079_1() {
        val stepPeriodSec = 60.0 / 164.0
        val gctSweepSec = listOf(0.236, 0.238, 0.240, 0.242, 0.244, 0.246, 0.248)
        val measuredGcts = ArrayList<Double>(gctSweepSec.size)

        for ((idx, gctSec) in gctSweepSec.withIndex()) {
            val est = PolarH10RunningDynamicsEstimator()
            est.setCurrentCadenceStepsPerMin(164.0)
            val stanceAmpMps2 = 9.80665 * stepPeriodSec * PI / (2.0 * gctSec)
            val phaseShiftSec = (idx % 5) * 0.001 // 0..4 ms sub-sample phase shift
            for (i in 0 until 2_000) {
                val tMs = i * 5L
                val phaseSec = ((i * 0.005 + phaseShiftSec) % stepPeriodSec)
                val aDynMps2 = if (phaseSec < gctSec) {
                    stanceAmpMps2 * sin(PI * phaseSec / gctSec) - 9.80665
                } else {
                    -9.80665
                }
                val zMg = (1000.0 + (aDynMps2 / 9.80665) * 1000.0).roundToInt()
                est.onAccSample(0, 0, zMg, tMs)
            }
            val gctMs = requireNotNull(est.latestGroundContactTimeMs) { "Expected calibrated GCT for true ${gctSec * 1000} ms" }
            assertTrue(
                "Calibrated Polar H10 GCT $gctMs ms must stay in physiological [180, 300] ms",
                gctMs in 180.0..300.0
            )
            measuredGcts.add(gctMs)
        }

        // Sub-5 ms interpolation must produce distinct non-5-ms-quantized values across a 12 ms sweep
        val nonMultipleOf5Count = measuredGcts.count { it.roundToInt() % 5 != 0 }
        assertTrue(
            "Sub-sample crossing interpolation must break 5 ms staircase quantization (got $measuredGcts)",
            nonMultipleOf5Count >= 3 && measuredGcts.distinct().size >= 5
        )
        for (k in 1 until measuredGcts.size) {
            assertTrue(
                "Swept GCT must remain monotonically non-decreasing (${measuredGcts[k - 1]} -> ${measuredGcts[k]})",
                measuredGcts[k] >= measuredGcts[k - 1] - 1.0
            )
        }
    }

    @Tst("TST-FIL-079.1")
    @Test
    fun cavagnaImpulseGct_preservesPhysiologicalUphillDownhillSignAndDecoupledBalance_tstFil079_1() {
        data class HillSeg(val slopePct: Double, val speedMps: Double, val stepSec: Double, val gctSec: Double)
        val segments = listOf(
            HillSeg(+8.0, 2.00, 0.372, 0.270),
            HillSeg(+4.0, 2.35, 0.366, 0.256),
            HillSeg(0.0, 2.75, 0.360, 0.242),
            HillSeg(-4.0, 3.10, 0.354, 0.228),
            HillSeg(-8.0, 3.40, 0.348, 0.214)
        )
        val gcts = ArrayList<Double>(segments.size)
        val speeds = ArrayList<Double>(segments.size)
        val slopes = ArrayList<Double>(segments.size)
        val truths = ArrayList<Double>(segments.size)
        val est = PolarH10RunningDynamicsEstimator()
        for (seg in segments) {
            est.reset()
            est.setCurrentCadenceStepsPerMin(60.0 / seg.stepSec)
            val stanceAmp = 9.80665 * seg.stepSec * PI / (2.0 * seg.gctSec)
            for (i in 0 until 2_000) {
                val tMs = i * 5L
                val phaseSec = (i * 0.005) % seg.stepSec
                val aDyn = if (phaseSec < seg.gctSec) stanceAmp * sin(PI * phaseSec / seg.gctSec) - 9.80665 else -9.80665
                est.onAccSample(0, 0, (1000.0 + (aDyn / 9.80665) * 1000.0).roundToInt(), tMs)
            }
            val gctMs = requireNotNull(est.latestGroundContactTimeMs) { "Expected GCT for slope=${seg.slopePct}%" }
            gcts.add(gctMs); speeds.add(seg.speedMps); slopes.add(seg.slopePct); truths.add(seg.gctSec * 1000.0)
        }
        fun pearson(xs: List<Double>, ys: List<Double>): Double {
            val mx = xs.average(); val my = ys.average()
            var num = 0.0; var dx2 = 0.0; var dy2 = 0.0
            for (i in xs.indices) {
                val dx = xs[i] - mx; val dy = ys[i] - my
                num += dx * dy; dx2 += dx * dx; dy2 += dy * dy
            }
            return if (dx2 * dy2 > 0.0) num / sqrt(dx2 * dy2) else 0.0
        }
        val rSpeed = pearson(gcts, speeds)
        val rSlope = pearson(gcts, slopes)
        val rTruth = pearson(gcts, truths)
        assertTrue("Polar H10 Cavagna GCT r(GCT, speed)=$rSpeed must be < -0.50", rSpeed < -0.50)
        assertTrue("Polar H10 Cavagna GCT r(GCT, slope)=$rSlope must be > +0.50", rSlope > +0.50)
        assertTrue("Polar H10 Cavagna GCT r(GCT, truth)=$rTruth must be > +0.85", rTruth > +0.85)

        // Verify stanceLpf resets cleanly across > 500 ms gap and decoupled balance still converges to 52.0% L
        est.reset()
        feed3DAsymmetricRunningStream(est, 0L, 10_000L, 170.0, 260.0, 240.0)
        val preGapGct = requireNotNull(est.latestGroundContactTimeMs)
        val preGapBal = requireNotNull(est.latestGroundContactBalancePct)
        assertTrue("Pre-gap decoupled balance ($preGapBal%) must track 52.0% +/-0.5%", abs(preGapBal - 52.0) <= 0.5)
        feed3DAsymmetricRunningStream(est, 12_000L, 10_000L, 170.0, 260.0, 240.0)
        val postGapGct = requireNotNull(est.latestGroundContactTimeMs)
        val postGapBal = requireNotNull(est.latestGroundContactBalancePct)
        assertTrue("Post-gap Cavagna GCT ($postGapGct) must match pre-gap ($preGapGct) within +/-3 ms", abs(postGapGct - preGapGct) <= 3.0)
        assertTrue("Post-gap decoupled balance ($postGapBal%) must track 52.0% +/-0.5%", abs(postGapBal - 52.0) <= 0.5)
    }

    @Tst("TST-SET-149.1")
    @Test
    fun testGroundContactBalance_asymmetric3DWaveformsAndSo3OrientationInvariance_TST_SET_149_1() {
        data class Case(
            val label: String,
            val leftGctMs: Double,
            val rightGctMs: Double,
            val yawDeg: Double,
            val pitchDeg: Double,
            val rollDeg: Double
        )
        val cases = listOf(
            Case("50/50 upright", 250.0, 250.0, 0.0, 0.0, 0.0),
            Case("52/48 upright", 260.0, 240.0, 0.0, 0.0, 0.0),
            Case("48/52 upright", 240.0, 260.0, 0.0, 0.0, 0.0),
            Case("52/48 tilted 35+25deg", 260.0, 240.0, 25.0, 35.0, 15.0),
            Case("52/48 upside-down 180deg", 260.0, 240.0, 0.0, 0.0, 180.0)
        )

        val results = mutableMapOf<String, Double>()
        for (c in cases) {
            val events = mutableListOf<Double?>()
            val estimator = PolarH10RunningDynamicsEstimator(
                onGroundContactBalance = { events.add(it) }
            )
            feed3DAsymmetricRunningStream(
                estimator = estimator,
                startMs = 0L,
                durationMs = 12_000L,
                cadenceStepsPerMin = 170.0,
                leftGctMs = c.leftGctMs,
                rightGctMs = c.rightGctMs,
                yawDeg = c.yawDeg,
                pitchDeg = c.pitchDeg,
                rollDeg = c.rollDeg
            )
            val expectedPct = c.leftGctMs / (c.leftGctMs + c.rightGctMs) * 100.0
            val actualPct = estimator.latestGroundContactBalancePct
            assertNotNull("${c.label}: balance must be populated", actualPct)
            assertNotNull("${c.label}: VO must remain populated", estimator.latestVerticalOscillationCm)
            assertNotNull("${c.label}: GCT must remain populated", estimator.latestGroundContactTimeMs)
            assertTrue(
                "${c.label}: expected ~$expectedPct% L within +-0.5% (got $actualPct)",
                abs(actualPct!! - expectedPct) <= 0.5
            )
            assertTrue("${c.label}: balance callback must emit valid (0, 100] values", events.filterNotNull().isNotEmpty())
            results[c.label] = actualPct
        }

        val upright52 = results.getValue("52/48 upright")
        val tilted52 = results.getValue("52/48 tilted 35+25deg")
        val inverted52 = results.getValue("52/48 upside-down 180deg")
        assertTrue("Tilted 52/48 ($tilted52) must match upright ($upright52) within 0.1%", abs(tilted52 - upright52) <= 0.1)
        assertTrue("Upside-down 52/48 ($inverted52) must match upright ($upright52) within 0.1%", abs(inverted52 - upright52) <= 0.1)
    }

    @Tst("TST-SET-149.2")
    @Test
    fun testGroundContactBalance_snrAndAllFiveSuppressionPathsEmitSingleNullAndRecover_TST_SET_149_2() {
        // 1. 1D vertical-only and low lateral SNR waveforms suppress balance while keeping VO & GCT active
        for (mlAmp in listOf(0.0, 0.05)) {
            val estimator = PolarH10RunningDynamicsEstimator()
            feed3DAsymmetricRunningStream(
                estimator = estimator,
                startMs = 0L,
                durationMs = 10_000L,
                cadenceStepsPerMin = 170.0,
                leftGctMs = 260.0,
                rightGctMs = 240.0,
                fwdAmpMps2 = if (mlAmp == 0.0) 0.0 else 2.2,
                mlAmpMps2 = mlAmp
            )
            assertNotNull("GCT must stay active when mlAmp=$mlAmp", estimator.latestGroundContactTimeMs)
            assertNull("Balance must stay suppressed when mlAmp=$mlAmp", estimator.latestGroundContactBalancePct)
        }

        // 2. All 5 suppression/reset paths emit null at most once (zero redundant null spam) and recover cleanly
        val balEvents = mutableListOf<Double?>()
        val estimator = PolarH10RunningDynamicsEstimator(onGroundContactBalance = { balEvents.add(it) })

        // Path A: Walking (< 130 spm)
        feed3DAsymmetricRunningStream(estimator, 0L, 10_000L, 170.0, 260.0, 240.0)
        assertNotNull("Active run must publish balance", estimator.latestGroundContactBalancePct)
        val beforeWalk = balEvents.size
        estimator.setCurrentCadenceStepsPerMin(108.0)
        feed3DAsymmetricRunningStream(estimator, 10_005L, 5_000L, 108.0, 310.0, 290.0)
        assertNull("Walking (< 130 spm) must suppress balance", estimator.latestGroundContactBalancePct)
        assertEquals("Walking must emit null exactly once", 1, balEvents.drop(beforeWalk).count { it == null })

        // Recover cleanly to 48/52 without stale 52/48 contamination
        estimator.setCurrentCadenceStepsPerMin(170.0)
        feed3DAsymmetricRunningStream(estimator, 15_010L, 10_000L, 170.0, 240.0, 260.0)
        assertTrue(
            "Recovered 48/52 balance must track ~48.0% (got ${estimator.latestGroundContactBalancePct})",
            abs((estimator.latestGroundContactBalancePct ?: 0.0) - 48.0) <= 0.5
        )

        // Path B: Standstill (>= 2.5 s)
        val beforeStandstill = balEvents.size
        var tMs = 25_015L
        while (tMs <= 28_500L) {
            estimator.onAccSample(-1000, 0, 0, tMs)
            tMs += 5L
        }
        assertNull("Standstill must suppress balance", estimator.latestGroundContactBalancePct)
        assertEquals("Standstill must emit null exactly once", 1, balEvents.drop(beforeStandstill).count { it == null })

        // Path C: > 500 ms sample gap
        feed3DAsymmetricRunningStream(estimator, 29_500L, 10_000L, 170.0, 260.0, 240.0)
        assertNotNull("Post-standstill run must re-lock balance", estimator.latestGroundContactBalancePct)
        val beforeGap = balEvents.size
        estimator.onAccSample(-1000, 0, 0, 40_500L) // +1000 ms gap > 500 ms
        assertNull("Gap > 500 ms must suppress balance", estimator.latestGroundContactBalancePct)
        assertEquals("Gap must emit null exactly once", 1, balEvents.drop(beforeGap).count { it == null })

        // Path D: Mid-stream low sample rate drop (avgDtMs > 7.5 ms -> 50 Hz / 20 ms)
        feed3DAsymmetricRunningStream(estimator, 40_505L, 10_000L, 170.0, 260.0, 240.0)
        assertNotNull("Post-gap run must re-lock balance", estimator.latestGroundContactBalancePct)
        val beforeLowRate = balEvents.size
        for (i in 1..150) {
            val lowT = 50_505L + i * 20L
            estimator.onAccSample(-1000, 0, 0, lowT)
        }
        assertNull("Mid-stream 50 Hz drop must suppress balance", estimator.latestGroundContactBalancePct)
        assertEquals("Mid-stream rate drop must emit null exactly once", 1, balEvents.drop(beforeLowRate).count { it == null })

        // Path E: Explicit reset() emits single null symmetrically across VO, GCT, and Balance
        val voResetEvents = mutableListOf<Double?>()
        val gctResetEvents = mutableListOf<Double?>()
        val balResetEvents = mutableListOf<Double?>()
        val resetEst = PolarH10RunningDynamicsEstimator(
            onVerticalOscillation = { voResetEvents.add(it) },
            onGroundContactTime = { gctResetEvents.add(it) },
            onGroundContactBalance = { balResetEvents.add(it) }
        )
        feed3DAsymmetricRunningStream(resetEst, 0L, 10_000L, 170.0, 260.0, 240.0)
        assertNotNull("Active run must populate VO before reset()", resetEst.latestVerticalOscillationCm)
        assertNotNull("Active run must populate GCT before reset()", resetEst.latestGroundContactTimeMs)
        assertNotNull("Active run must populate Balance before reset()", resetEst.latestGroundContactBalancePct)
        val voBeforeReset = voResetEvents.size
        val gctBeforeReset = gctResetEvents.size
        val balBeforeReset = balResetEvents.size
        resetEst.reset()
        resetEst.reset() // second reset must not spam null
        assertNull("reset() must clear VO", resetEst.latestVerticalOscillationCm)
        assertNull("reset() must clear GCT", resetEst.latestGroundContactTimeMs)
        assertNull("reset() must clear Balance", resetEst.latestGroundContactBalancePct)
        assertEquals("reset() must emit VO null exactly once", 1, voResetEvents.drop(voBeforeReset).count { it == null })
        assertEquals("reset() must emit GCT null exactly once", 1, gctResetEvents.drop(gctBeforeReset).count { it == null })
        assertEquals("reset() must emit Balance null exactly once", 1, balResetEvents.drop(balBeforeReset).count { it == null })
    }

    @Tst("TST-SET-149.2")
    @Test
    fun testGroundContactBalance_sagittalAmplitudeDipUnlocksOnceAndDoesNotPairStalePreUnlockStep_TST_SET_149_2() {
        val balEvents = mutableListOf<Double?>()
        val estimator = PolarH10RunningDynamicsEstimator(onGroundContactBalance = { balEvents.add(it) })

        // 1. Lock strongly asymmetric pre-unlock balance (left=310 ms, right=240 ms -> ~56.4% L)
        feed3DAsymmetricRunningStream(
            estimator = estimator,
            startMs = 0L,
            durationMs = 10_000L,
            cadenceStepsPerMin = 170.0,
            leftGctMs = 310.0,
            rightGctMs = 240.0,
            fwdAmpMps2 = 2.2,
            mlAmpMps2 = 2.5
        )
        val preDipBal = estimator.latestGroundContactBalancePct
        assertNotNull("Pre-dip active run must publish balance", preDipBal)
        assertTrue("Pre-dip balance should be > 54.0% L (got $preDipBal)", preDipBal!! > 54.0)

        // 2. Mid-run sagittal dip (fwdAmp = 0.0, continuous <= 900 ms step spacing -> isStanceGapExceeded stays false)
        val eventsBeforeDip = balEvents.size
        feed3DAsymmetricRunningStream(
            estimator = estimator,
            startMs = 10_000L,
            durationMs = 10_000L,
            cadenceStepsPerMin = 170.0,
            leftGctMs = 310.0,
            rightGctMs = 240.0,
            fwdAmpMps2 = 0.0,
            mlAmpMps2 = 2.5
        )
        assertNull("Sagittal dip (fwdMag < 0.35) must unlock balance to null", estimator.latestGroundContactBalancePct)
        assertNotNull("GCT must stay active during sagittal dip", estimator.latestGroundContactTimeMs)
        assertEquals("Sagittal dip must emit null exactly once", 1, balEvents.drop(eventsBeforeDip).count { it == null })

        // 3. Immediate continuous recovery with opposite asymmetry (48/52: left=240 ms, right=260 ms -> 48.0% L)
        // If stale pre-unlock step (310 ms) paired with the first recovered step, the very first recovered
        // emission (balCount = 3) would be pulled above ~50.0% L instead of ~48.0% L.
        val eventsBeforeRecover = balEvents.size
        feed3DAsymmetricRunningStream(
            estimator = estimator,
            startMs = 20_000L,
            durationMs = 10_000L,
            cadenceStepsPerMin = 170.0,
            leftGctMs = 240.0,
            rightGctMs = 260.0,
            fwdAmpMps2 = 2.2,
            mlAmpMps2 = 2.5
        )
        val recoveredEmissions = balEvents.drop(eventsBeforeRecover).filterNotNull()
        assertTrue("Post-dip recovery must re-emit balance", recoveredEmissions.size >= 3)
        val firstRecovered = recoveredEmissions.first()
        val steadyRecovered = estimator.latestGroundContactBalancePct
        assertTrue(
            "First post-recovery balance ($firstRecovered%) must not pair stale pre-unlock 310 ms step (~48.0% expected)",
            abs(firstRecovered - 48.0) <= 0.8
        )
        assertTrue(
            "Steady post-recovery balance ($steadyRecovered%) must converge to ~48.0% L",
            abs((steadyRecovered ?: 0.0) - 48.0) <= 0.5
        )
    }

    @Tst("TST-SET-149.2")
    @Test
    fun testGroundContactBalance_archived20261207ForestRun_stableAndInversionInvariant_TST_SET_149_2() {
        val archiveFile = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry/2026-12-07_173436.polar_raw.csv.gz")
        assumeTrue("Archived raw telemetry 2026-12-07_173436 not present on host", archiveFile.exists())

        val session = PolarRawTelemetryReader.readFile(archiveFile)
        assertTrue("Archive must contain parsed rows", session.rows.isNotEmpty())

        var currentElapsedMs = 0L
        val allBalances = mutableListOf<Double>()
        var stopSegmentEmissions = 0
        val uprightSubset = mutableListOf<Double>()
        val invertedSubset = mutableListOf<Double>()

        val fullEstimator = PolarH10RunningDynamicsEstimator(
            onGroundContactBalance = { pct ->
                if (pct != null) {
                    allBalances.add(pct)
                    if (currentElapsedMs in 2_218_000L..2_260_000L) stopSegmentEmissions++
                }
            }
        )
        val uprightWindowEst = PolarH10RunningDynamicsEstimator(
            onGroundContactBalance = { if (it != null) uprightSubset.add(it) }
        )
        val invertedWindowEst = PolarH10RunningDynamicsEstimator(
            onGroundContactBalance = { if (it != null) invertedSubset.add(it) }
        )

        for (row in session.rows) {
            if (row.deviceId != "250FA637" || row.channel != RawTelemetryChannel.ACC) continue
            val ax = row.axMg ?: continue
            val ay = row.ayMg ?: continue
            val az = row.azMg ?: continue
            val tsMs = row.sensorTimestampNs / 1_000_000L
            currentElapsedMs = row.elapsedMs
            fullEstimator.onAccSample(ax, ay, az, tsMs)
            if (row.elapsedMs in 300_000L..900_000L) {
                uprightWindowEst.onAccSample(ax, ay, az, tsMs)
                invertedWindowEst.onAccSample(-ax, -ay, az, tsMs) // 180 deg upside-down mounting
            }
        }

        assertTrue("Full 61-min run must emit > 8,000 balance samples (got ${allBalances.size})", allBalances.size > 8_000)
        val mean = allBalances.average()
        val variance = allBalances.map { (it - mean) * (it - mean) }.average()
        val stdev = sqrt(variance)
        assertTrue("61-min balance mean ($mean) must be in 48.0..52.0% L", mean in 48.0..52.0)
        assertTrue("61-min balance stdev ($stdev) must be <= 2.0%", stdev <= 2.0)
        assertEquals("Mid-run stop (2218..2260 s) must emit 0 balance samples", 0, stopSegmentEmissions)

        assertTrue("Upright subset must emit samples", uprightSubset.size > 1_000)
        assertEquals("Inverted subset must match upright count", uprightSubset.size, invertedSubset.size)
        val flipDelta = abs(uprightSubset.average() - invertedSubset.average())
        assertTrue("180-deg upside-down mean delta ($flipDelta%) must be <= 0.05%", flipDelta <= 0.05)
    }

    private fun feed3DAsymmetricRunningStream(
        estimator: PolarH10RunningDynamicsEstimator,
        startMs: Long,
        durationMs: Long,
        cadenceStepsPerMin: Double,
        leftGctMs: Double,
        rightGctMs: Double,
        yawDeg: Double = 0.0,
        pitchDeg: Double = 0.0,
        rollDeg: Double = 0.0,
        fwdAmpMps2: Double = 2.2,
        mlAmpMps2: Double = 2.5
    ) {
        val cy = cos(Math.toRadians(yawDeg)); val sy = sin(Math.toRadians(yawDeg))
        val cp = cos(Math.toRadians(pitchDeg)); val sp = sin(Math.toRadians(pitchDeg))
        val cr = cos(Math.toRadians(rollDeg)); val sr = sin(Math.toRadians(rollDeg))
        fun rot(x: Double, y: Double, z: Double): Triple<Double, Double, Double> {
            val y1 = cr * y - sr * z; val z1 = sr * y + cr * z
            val x2 = cp * x + sp * z1; val z2 = -sp * x + cp * z1
            val x3 = cy * x2 - sy * y1; val y3 = sy * x2 + cy * y1
            return Triple(x3, y3, z2)
        }
        val eFwd = rot(0.0, 0.0, 1.0)
        val eLeft = rot(0.0, 1.0, 0.0)
        val eUp = rot(-1.0, 0.0, 0.0)
        val gMps2 = 9.80665
        val stepMs = 60_000.0 / cadenceStepsPerMin

        var tMs = startMs
        while (tMs < startMs + durationMs) {
            val elapsed = (tMs - startMs).toDouble()
            val k = (elapsed / stepMs).toInt()
            val phaseMs = elapsed - k * stepMs
            val isLeft = (k % 2 == 0)
            val gct = if (isLeft) leftGctMs else rightGctMs
            val rel = phaseMs - 0.5 * stepMs
            val halfGct = 0.5 * gct
            val aUp: Double
            val aFwd: Double
            val aLeft: Double
            if (abs(rel) <= halfGct) {
                val u = (rel + halfGct) / gct
                val duty = gct / stepMs
                val peakV = gMps2 * (PI / (2.0 * duty)) - gMps2
                aUp = -gMps2 + (peakV + gMps2) * sin(PI * u)
                aFwd = -fwdAmpMps2 * sin(2.0 * PI * u)
                aLeft = (if (isLeft) -1.0 else 1.0) * mlAmpMps2 * sin(2.0 * PI * u)
            } else {
                aUp = -gMps2; aFwd = 0.0; aLeft = 0.0
            }
            val totUp = aUp + gMps2
            val ax = ((totUp * eUp.first + aFwd * eFwd.first + aLeft * eLeft.first) / gMps2 * 1000.0).roundToInt()
            val ay = ((totUp * eUp.second + aFwd * eFwd.second + aLeft * eLeft.second) / gMps2 * 1000.0).roundToInt()
            val az = ((totUp * eUp.third + aFwd * eFwd.third + aLeft * eLeft.third) / gMps2 * 1000.0).roundToInt()
            estimator.onAccSample(ax, ay, az, tMs)
            tMs += 5L
        }
    }

    private fun feedRunningStream(
        estimator: PolarH10RunningDynamicsEstimator,
        startMs: Long,
        durationMs: Long,
        cadenceStepsPerMin: Double,
        trueVoCm: Double,
        tiltX: Double,
        tiltY: Double,
        tiltZ: Double
    ) {
        val fStepHz = cadenceStepsPerMin / 60.0
        val omega = 2.0 * PI * fStepHz
        val amplitudeMps2 = (trueVoCm / 100.0 / 2.0) * omega * omega
        val amplitudeMg = (amplitudeMps2 / 9.80665) * 1000.0

        var tMs = startMs
        while (tMs <= startMs + durationMs) {
            val tSec = tMs / 1000.0
            val aTotalMg = 1000.0 + amplitudeMg * cos(omega * tSec)
            estimator.onAccSample(
                (aTotalMg * tiltX).roundToInt(),
                (aTotalMg * tiltY).roundToInt(),
                (aTotalMg * tiltZ).roundToInt(),
                tMs
            )
            tMs += 5L // 200 Hz
        }
    }
}
