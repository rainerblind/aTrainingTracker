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
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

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
