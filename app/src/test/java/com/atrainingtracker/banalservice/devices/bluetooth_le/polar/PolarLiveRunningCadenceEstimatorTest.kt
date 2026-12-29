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
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure-JVM unit tests for [PolarLiveRunningCadenceEstimator] (`ATT-8017`, `REQ-SET-114`, `TST-SET-116`).
 */
class PolarLiveRunningCadenceEstimatorTest {

    @Test
    fun testH10_170StepsPerMin_outputsCanonical85StridesPerMinAndMonotonicStrides() {
        // TST-SET-116.1
        // TST-SET-116.5
        val emittedCadences = mutableListOf<Double>()
        val emittedStrides = mutableListOf<Int>()
        val estimator = PolarLiveRunningCadenceEstimator(
            mode = PolarLiveRunningCadenceEstimator.Mode.H10_CHEST,
            onCadence = { emittedCadences.add(it) },
            onStride = { emittedStrides.add(it) }
        )

        val stepFreqHz = 170.0 / 60.0 // 2.8333 steps/s -> 85.0 strides/min
        feedH10Sine(estimator, startMs = 0L, durationMs = 12_000L, sampleRateHz = 100, stepFreqHz = stepFreqHz, amplitudeMg = 650.0)

        assertTrue("Expected >= 10 1-Hz emissions over 12s, got ${emittedCadences.size}", emittedCadences.size >= 10)
        val steadyCadence = emittedCadences.last()
        assertEquals("170 steps/min must publish 85.0 strides/min", 85.0, steadyCadence, 1.0)
        assertTrue("First stride must start at 1", emittedStrides.first() == 1)
        assertTrue("Expected strictly monotonic stride increments", emittedStrides.zipWithNext().all { (a, b) -> b == a + 1 })
        assertTrue("Expected ~15-18 strides over 12s at 85 spm, got ${emittedStrides.last()}", emittedStrides.last() in 14..18)
    }

    @Test
    fun testH10_bandPassAndAutocorrelation_rejectsDriftImpactNoiseAnd2fHarmonics() {
        // TST-SET-116.1
        val cadences = mutableListOf<Double>()
        val estimator = PolarLiveRunningCadenceEstimator(
            mode = PolarLiveRunningCadenceEstimator.Mode.H10_CHEST,
            onCadence = { cadences.add(it) }
        )

        // 140 steps/min (70 strides/min) + 0.2 Hz drift + 18 Hz impact chatter
        feedH10Adversarial(
            estimator = estimator,
            durationMs = 10_000L,
            sampleRateHz = 100,
            stepFreqHz = 140.0 / 60.0,
            harmonic2fRatio = 0.0,
            driftAmplitudeMg = 250.0,
            noiseAmplitudeMg = 220.0
        )
        assertEquals("140 steps/min with drift & noise -> 70.0 strides/min", 70.0, cadences.last(), 1.2)

        // Strong 2f step harmonic inside 1.2-4.0 Hz band (116 steps/min = 58 strides/min; 2f = 3.867 Hz)
        estimator.reset()
        cadences.clear()
        feedH10Adversarial(
            estimator = estimator,
            durationMs = 10_000L,
            sampleRateHz = 100,
            stepFreqHz = 116.0 / 60.0,
            harmonic2fRatio = 0.85,
            driftAmplitudeMg = 200.0,
            noiseAmplitudeMg = 150.0
        )
        assertEquals("Strong 2f harmonic must not double reported cadence", 58.0, cadences.last(), 1.5)

        // 200 Hz high-rate running dynamics at 190 steps/min -> 95.0 strides/min
        estimator.reset()
        cadences.clear()
        feedH10Sine(estimator, startMs = 0L, durationMs = 10_000L, sampleRateHz = 200, stepFreqHz = 190.0 / 60.0, amplitudeMg = 700.0)
        assertEquals("190 steps/min at 200 Hz -> 95.0 strides/min", 95.0, cadences.last(), 1.0)
    }

    @Test
    fun testVeritySense_52HzArmSwingGyroAccFusion_rotationInvariantAndAccurate() {
        // TST-SET-116.2
        val cadences = mutableListOf<Double>()
        val strides = mutableListOf<Int>()
        val estimator = PolarLiveRunningCadenceEstimator(
            mode = PolarLiveRunningCadenceEstimator.Mode.VERITY_SENSE_ARM,
            onCadence = { cadences.add(it) },
            onStride = { strides.add(it) }
        )

        // Arbitrary rotated 3D mounting axis on arm/wrist at 90.0 strides/min (1.50 Hz arm swing)
        val ax = 0.48
        val ay = -0.71
        val az = 0.51429563 // unit vector length ~ 1.0
        feedVerityInterleaved(
            estimator = estimator,
            startMs = 0L,
            durationMs = 10_000L,
            strideFreqHz = 1.50,
            axisX = ax,
            axisY = ay,
            axisZ = az,
            gyroPeakDps = 180.0
        )

        assertEquals("1.50 Hz arm swing -> 90.0 strides/min", 90.0, cadences.last(), 1.0)
        assertTrue("Verity must emit 1 stride per full arm cycle (~13-16), got ${strides.lastOrNull()}", (strides.lastOrNull() ?: 0) in 12..16)

        // Check slower running (70.0 strides/min) under different orientation
        estimator.reset()
        cadences.clear()
        feedVerityInterleaved(
            estimator = estimator,
            startMs = 0L,
            durationMs = 10_000L,
            strideFreqHz = 70.0 / 60.0,
            axisX = -0.35,
            axisY = 0.25,
            axisZ = 0.9027735,
            gyroPeakDps = 150.0
        )
        assertEquals("70.0 strides/min arm swing -> 70.0 strides/min", 70.0, cadences.last(), 1.2)
    }

    @Test
    fun testCadenceEmission_steady1HzUpdatesAndDeterministicZeroingWithin3sStandstill() {
        // TST-SET-116.3
        val timeline = mutableListOf<Pair<Long, Double>>()
        val strideTimestamps = mutableListOf<Long>()
        var currentTs = 0L
        val estimator = PolarLiveRunningCadenceEstimator(
            mode = PolarLiveRunningCadenceEstimator.Mode.H10_CHEST,
            onCadence = { cadence -> timeline.add(currentTs to cadence) },
            onStride = { strideTimestamps.add(currentTs) }
        )

        // Active run: 0..8000 ms at 85 strides/min
        val dtMs = 10L
        var tMs = 0L
        while (tMs <= 8_000L) {
            currentTs = tMs
            val tSec = tMs / 1000.0
            val zMg = (1000.0 + 650.0 * sin(2.0 * PI * (170.0 / 60.0) * tSec)).roundToInt()
            estimator.onAccSample(0, 0, zMg, tMs)
            tMs += dtMs
        }

        val activeEmissions = timeline.filter { it.first in 3_000L..8_000L }
        assertTrue("Expected ~5-6 1-Hz active emissions in 3..8s, got ${activeEmissions.size}", activeEmissions.size in 5..6)
        assertTrue("Active emissions must stay near 85.0 spm", activeEmissions.all { it.second in 83.0..87.0 })
        val stridesBeforeStop = estimator.getTotalStrides()

        // Standstill: 8010..13000 ms (flat gravity + tiny 3 mG noise)
        while (tMs <= 13_000L) {
            currentTs = tMs
            val jitter = ((tMs / 10L) % 3L - 1L).toInt() * 3
            estimator.onAccSample(jitter, -jitter, 1000 + jitter, tMs)
            tMs += dtMs
        }

        val zeroTick = timeline.firstOrNull { it.first > 8_000L && it.second == 0.0 }
        assertTrue("Standstill must zero cadence to 0.0", zeroTick != null)
        assertTrue(
            "Zeroing must happen within 3 s of standstill (got ${zeroTick!!.first - 8_000L} ms)",
            zeroTick.first - 8_000L <= 3_000L
        )
        assertEquals("Zero phantom strides allowed after standstill begins", stridesBeforeStop, estimator.getTotalStrides())
        assertEquals(0.0, estimator.latestCadenceStridesPerMin, 0.0)
    }

    @Test
    fun testBoundaryCases_slowWalkSyntheticTimestampsAndReset() {
        // TST-SET-116.1
        // TST-SET-116.3
        val cadences = mutableListOf<Double>()
        val estimator = PolarLiveRunningCadenceEstimator(
            mode = PolarLiveRunningCadenceEstimator.Mode.H10_CHEST,
            onCadence = { cadences.add(it) }
        )

        // Slow walk: 100 steps/min = 50.0 strides/min using synthetic timestamp=0L
        for (i in 0 until 1_000) {
            val tSec = i * 0.01
            val zMg = (1000.0 + 350.0 * sin(2.0 * PI * (100.0 / 60.0) * tSec)).roundToInt()
            estimator.onAccSample(0, 0, zMg, 0L)
        }
        assertEquals("Slow walk 100 steps/min -> 50.0 strides/min", 50.0, cadences.last(), 1.5)

        estimator.reset()
        assertEquals(0, estimator.getTotalStrides())
        assertEquals(0.0, estimator.latestCadenceStridesPerMin, 0.0)
    }

    @Test
    @Tst("TST-SET-146", "TST-SET-146.1")
    fun testVeritySense_activeGyroSuppressesFallbackAndAccTapLeaksAndMidRunDropoutFallsBack_TST_SET_146_1() {
        // 1. Active quiet 52 Hz GYRO + <30 mG ringing & >=100 mG stationary phone taps must emit 0.0 & 0 strides
        val tapCadences = mutableListOf<Double>()
        val tapStrides = mutableListOf<Int>()
        val tapEstimator = PolarLiveRunningCadenceEstimator(
            mode = PolarLiveRunningCadenceEstimator.Mode.VERITY_SENSE_ARM,
            onCadence = { tapCadences.add(it) },
            onStride = { tapStrides.add(it) }
        )
        feedVerityQuietGyroWithAccTaps(tapEstimator, durationMs = 10_000L)
        assertTrue("Active quiet GYRO with ringing & stationary ACC taps must emit 0.0 (got $tapCadences)", tapCadences.all { it == 0.0 })
        assertEquals("Active quiet GYRO must prevent stationary ACC taps from emitting phantom strides", 0, tapEstimator.getTotalStrides())
        assertTrue("No onStride callbacks allowed for stationary ACC taps", tapStrides.isEmpty())

        // 2. ACC-only Verity (GYRO genuinely absent) still falls back cleanly after startup grace
        val accOnlyCadences = mutableListOf<Double>()
        val accOnlyEstimator = PolarLiveRunningCadenceEstimator(
            mode = PolarLiveRunningCadenceEstimator.Mode.VERITY_SENSE_ARM,
            onCadence = { accOnlyCadences.add(it) }
        )
        feedH10Sine(accOnlyEstimator, startMs = 0L, durationMs = 10_000L, sampleRateHz = 52, stepFreqHz = 170.0 / 60.0, amplitudeMg = 500.0)
        assertEquals("ACC-only Verity fallback must converge to 85.0 spm", 85.0, accOnlyCadences.last(), 1.5)

        // 3. Mid-run GYRO dropout (> 1.5 s) ignores stale gyroVecRing and tracks 90 -> 70 spm + standstill on live ACC
        val dropoutTimeline = mutableListOf<Pair<Long, Double>>()
        var dropoutTs = 0L
        val dropoutEstimator = PolarLiveRunningCadenceEstimator(
            mode = PolarLiveRunningCadenceEstimator.Mode.VERITY_SENSE_ARM,
            onCadence = { dropoutTimeline.add(dropoutTs to it) }
        )
        feedVerityInterleavedTracked(
            estimator = dropoutEstimator,
            startMs = 0L,
            durationMs = 7_000L,
            strideFreqHz = 1.50,
            gyroPeakDps = 160.0,
            onTime = { dropoutTs = it }
        )
        assertEquals("Pre-dropout Verity cadence must lock at 90.0 spm", 90.0, dropoutTimeline.last().second, 1.5)
        // Drop GYRO completely at t > 7 s while ACC continues at 70 spm (140 steps/min)
        val stepMs = 1000.0 / 52.0
        var idx = 1
        while (true) {
            val tMs = 7_000L + (idx * stepMs).roundToInt()
            if (tMs > 17_000L) break
            dropoutTs = tMs
            val tSec = tMs / 1000.0
            val phase = 2.0 * PI * (70.0 / 60.0) * tSec
            val ax = (420.0 * cos(phase)).roundToInt()
            val ay = (320.0 * sin(phase)).roundToInt()
            val az = (1000.0 + 480.0 * sin(2.0 * phase)).roundToInt()
            dropoutEstimator.onAccSample(ax, ay, az, tMs)
            idx++
        }
        assertEquals(
            "Mid-run GYRO dropout must track new live ACC cadence (70.0 spm) instead of freezing 90.0",
            70.0,
            dropoutTimeline.last().second,
            2.0
        )
        // Then stop moving on ACC-only -> must drop to 0.0 within 3 s
        var stopIdx = 1
        while (true) {
            val tMs = 17_000L + (stopIdx * stepMs).roundToInt()
            if (tMs > 21_000L) break
            dropoutTs = tMs
            dropoutEstimator.onAccSample(200, 960, -240, tMs)
            stopIdx++
        }
        assertEquals("Post-dropout standstill must zero cleanly to 0.0", 0.0, dropoutEstimator.latestCadenceStridesPerMin, 0.0)

        // 4. H10 quiet < 30 mG ringing noise is rejected & standstill resets h10StepCount
        val h10QuietCadences = mutableListOf<Double>()
        val h10Estimator = PolarLiveRunningCadenceEstimator(
            mode = PolarLiveRunningCadenceEstimator.Mode.H10_CHEST,
            onCadence = { h10QuietCadences.add(it) }
        )
        // Single 80 mG impulse (wakes motion) followed by 10 mG 3.2 Hz quiet ringing for 4 s
        for (i in 0 until 400) {
            val tMs = i * 10L
            val tSec = tMs / 1000.0
            val impulse = if (i in 5..7) 80.0 else 0.0
            val ringing = 10.0 * sin(2.0 * PI * 3.2 * tSec)
            h10Estimator.onAccSample(0, 0, (1000.0 + impulse + ringing).roundToInt(), tMs)
        }
        assertTrue("H10 must reject < 30 mG ringing noise (got $h10QuietCadences)", h10QuietCadences.all { it == 0.0 })
        // Standstill reset of odd h10StepCount prevents a single isolated post-stop tap from emitting +1 stride
        h10Estimator.reset()
        feedH10Sine(h10Estimator, startMs = 0L, durationMs = 4_000L, sampleRateHz = 100, stepFreqHz = 170.0 / 60.0, amplitudeMg = 650.0)
        // Standstill for 3 s triggers triggerStandstillZero()
        for (i in 1..300) {
            h10Estimator.onAccSample(0, 0, 1000, 4_000L + i * 10L)
        }
        val stridesAfterZero = h10Estimator.getTotalStrides()
        // One single isolated tap after standstill (only 1 step peak -> must NOT emit a stride!)
        for (i in 1..50) {
            val tap = if (i == 10) 140 else 0
            h10Estimator.onAccSample(0, 0, 1000 + tap, 7_000L + i * 10L)
        }
        assertEquals("Single tap after standstill reset must not emit a stride", stridesAfterZero, h10Estimator.getTotalStrides())
    }

    @Test
    @Tst("TST-SET-146", "TST-SET-146.2")
    fun testVeritySense_stationaryArmGesturesRejectedAndFullSpeedRangePreserved_TST_SET_146_2() {
        // 1. Stationary transient gestures: 1.0–2.5 cyc @ 60 spm & 1.0–3.0 cyc @ 96 spm across 40–120 deg/s
        val gestureCases = listOf(
            Triple(1.0, 1.0, 40.0), Triple(2.0, 1.0, 80.0), Triple(2.5, 1.0, 120.0),
            Triple(1.0, 1.6, 40.0), Triple(2.0, 1.6, 80.0), Triple(3.0, 1.6, 120.0)
        )
        for ((cycles, freqHz, peakDps) in gestureCases) {
            val cadences = mutableListOf<Double>()
            val estimator = PolarLiveRunningCadenceEstimator(
                mode = PolarLiveRunningCadenceEstimator.Mode.VERITY_SENSE_ARM,
                onCadence = { cadences.add(it) }
            )
            feedVerityStill(estimator, startMs = 0L, durationMs = 4_000L)
            feedVerityGesture(estimator, startMs = 4_020L, durationMs = 7_000L, cycles = cycles, freqHz = freqHz, gyroPeakDps = peakDps)
            assertTrue(
                "Gesture $cycles cyc @ ${freqHz * 60.0} spm ($peakDps dps) must emit 0.0 (max=${cadences.maxOrNull()})",
                cadences.all { it == 0.0 }
            )
            assertEquals(
                "Gesture $cycles cyc @ ${freqHz * 60.0} spm must emit 0 phantom strides",
                0,
                estimator.getTotalStrides()
            )
        }

        // 2. Full speed range preserved (50 slow walk, 65 low-amp jog, 70, 90, 105 sprint) + monotonic startup flush
        val speedCases = listOf(
            Triple(50.0, 50.0, 12_000L),
            Triple(65.0, 65.0, 10_000L),
            Triple(70.0, 140.0, 10_000L),
            Triple(90.0, 180.0, 10_000L),
            Triple(105.0, 240.0, 10_000L)
        )
        for ((expectedSpm, gyroPeak, durationMs) in speedCases) {
            val cadences = mutableListOf<Double>()
            val strides = mutableListOf<Int>()
            val estimator = PolarLiveRunningCadenceEstimator(
                mode = PolarLiveRunningCadenceEstimator.Mode.VERITY_SENSE_ARM,
                onCadence = { cadences.add(it) },
                onStride = { strides.add(it) }
            )
            feedVerityInterleaved(
                estimator = estimator,
                startMs = 0L,
                durationMs = durationMs,
                strideFreqHz = expectedSpm / 60.0,
                axisX = 0.48,
                axisY = -0.71,
                axisZ = 0.51429563,
                gyroPeakDps = gyroPeak
            )
            assertEquals("Verity must track $expectedSpm spm within ±1.5", expectedSpm, cadences.last(), 1.5)
            assertTrue("Strides must increment strictly monotonically +1", strides.zipWithNext().all { (a, b) -> b == a + 1 })
            if (expectedSpm == 90.0) {
                assertTrue("10s @ 90 spm must flush startup strides into 12..16 (got ${strides.lastOrNull()})", (strides.lastOrNull() ?: 0) in 12..16)
            }
        }
    }

    @Test
    @Tst("TST-SET-146", "TST-SET-146.3")
    fun testCadenceBoundedHold_dropsOnPostRunFidgetingBridgesWatchGlanceAndRecoversOnRestart_TST_SET_146_3() {
        val timeline = mutableListOf<Pair<Long, Double>>()
        var curTs = 0L
        val estimator = PolarLiveRunningCadenceEstimator(
            mode = PolarLiveRunningCadenceEstimator.Mode.VERITY_SENSE_ARM,
            onCadence = { timeline.add(curTs to it) }
        )

        // 1. Active 85 spm run (0..8 s) -> brief 1.4 s watch glance (8..9.4 s) -> resume run (9.4..14 s)
        feedVerityInterleavedTracked(estimator, 0L, 8_000L, 85.0 / 60.0, 160.0) { curTs = it }
        feedVerityStill(estimator, 8_020L, 1_400L) { curTs = it }
        feedVerityInterleavedTracked(estimator, 9_440L, 4_560L, 85.0 / 60.0, 160.0) { curTs = it }
        val glanceWindow = timeline.filter { it.first in 8_000L..12_000L }
        assertTrue("1.4 s watch glance must bridge cleanly without dropping to 0.0 (got $glanceWindow)", glanceWindow.all { it.second > 75.0 })

        // 2. Post-run continuous non-periodic fidgeting (keeps gyroMoving fresh) must drop to 0.0 via bounded hold
        val stepMs = 1000.0 / 52.0
        var idx = 1
        while (true) {
            val tMs = 14_000L + (idx * stepMs).roundToInt()
            if (tMs > 22_000L) break
            curTs = tMs
            val dtSec = (tMs - 14_000L) / 1000.0
            val fidget = 16.0 * sin(2.0 * PI * 0.25 * dtSec) + if (dtSec in 2.5..3.0 || dtSec in 5.0..5.4) 24.0 else 0.0
            estimator.onAccSample(200, 960, -240, tMs)
            estimator.onGyroSample(fidget.toFloat(), (-0.5 * fidget).toFloat(), (0.3 * fidget).toFloat(), tMs)
            idx++
        }
        val firstZeroAfterStop = timeline.firstOrNull { it.first > 14_000L && it.second == 0.0 }
        assertTrue("Continuous post-run fidgeting must drop to 0.0 rather than latching forever", firstZeroAfterStop != null)
        assertEquals("Cadence must remain 0.0 at end of fidgeting window", 0.0, estimator.latestCadenceStridesPerMin, 0.0)

        // 3. Restart running after stop must re-lock within <= 4.5 s
        val restartStartMs = 22_020L
        feedVerityInterleavedTracked(estimator, restartStartMs, 6_000L, 82.0 / 60.0, 160.0) { curTs = it }
        val relock = timeline.firstOrNull { it.first > restartStartMs && it.second > 70.0 }
        assertTrue("Restart must re-lock cleanly", relock != null)
        assertTrue(
            "Restart re-lock must complete within <= 4.5 s (got ${relock!!.first - restartStartMs} ms)",
            relock.first - restartStartMs <= 4_500L
        )
        assertEquals("Restarted cadence must settle at 82.0 spm", 82.0, estimator.latestCadenceStridesPerMin, 1.5)
    }

    @Test
    @Tst("TST-SET-146", "TST-SET-146.4")
    fun testVeritySense_archived20261207ForestRun_rejectsPhoneHandlingSpikesAndPreservesH10Mae_TST_SET_146_4() {
        val archiveFile = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry/2026-12-07_173436.polar_raw.csv.gz")
        assumeTrue("Archived raw telemetry 2026-12-07_173436 not present on host", archiveFile.exists())

        val session = PolarRawTelemetryReader.readFile(archiveFile)
        assertTrue("Archive must contain parsed rows", session.rows.isNotEmpty())

        var currentElapsedMs = 0L
        val verityEmissions = mutableListOf<Pair<Long, Double>>()
        val verityStrideElapsed = mutableListOf<Long>()
        val h10Emissions = mutableMapOf<Int, Double>()

        val verityEstimator = PolarLiveRunningCadenceEstimator(
            mode = PolarLiveRunningCadenceEstimator.Mode.VERITY_SENSE_ARM,
            onCadence = { verityEmissions.add(currentElapsedMs to it) },
            onStride = { verityStrideElapsed.add(currentElapsedMs) }
        )
        val h10Estimator = PolarLiveRunningCadenceEstimator(
            mode = PolarLiveRunningCadenceEstimator.Mode.H10_CHEST,
            onCadence = { h10Emissions[(currentElapsedMs / 1000.0).roundToInt()] = it }
        )

        for (row in session.rows) {
            currentElapsedMs = row.elapsedMs
            val tsMs = row.sensorTimestampNs / 1_000_000L
            when (row.deviceId) {
                "24825632" -> when (row.channel) {
                    RawTelemetryChannel.ACC -> {
                        val ax = row.axMg ?: continue
                        val ay = row.ayMg ?: continue
                        val az = row.azMg ?: continue
                        verityEstimator.onAccSample(ax, ay, az, tsMs)
                    }
                    RawTelemetryChannel.GYRO -> {
                        val gx = row.gxMdps ?: continue
                        val gy = row.gyMdps ?: continue
                        val gz = row.gzMdps ?: continue
                        verityEstimator.onGyroSample(gx, gy, gz, tsMs)
                    }
                    else -> Unit
                }
                "250FA637" -> if (row.channel == RawTelemetryChannel.ACC) {
                    val ax = row.axMg ?: continue
                    val ay = row.ayMg ?: continue
                    val az = row.azMg ?: continue
                    h10Estimator.onAccSample(ax, ay, az, tsMs)
                }
            }
        }

        val stopNonZero = verityEmissions.filter { (elMs, cad) -> elMs in 2_214_000L..2_260_000L && cad > 0.0 }
        assertEquals("Stop window 2214..2260 s must have 0 non-zero Verity emissions (got $stopNonZero)", 0, stopNonZero.size)

        val stopStrides = verityStrideElapsed.count { it in 2_214_000L..2_260_000L }
        assertEquals("Stop window 2214..2260 s must have 0 phantom Verity strides", 0, stopStrides)

        val sessionMax = verityEmissions.maxOfOrNull { it.second } ?: 0.0
        assertTrue("Verity session max must stay <= 88.0 spm (got $sessionMax)", sessionMax <= 88.0)

        var absErrSum = 0.0
        var pairedCount = 0
        for ((elMs, vCad) in verityEmissions) {
            val hCad = h10Emissions[(elMs / 1000.0).roundToInt()] ?: continue
            if (hCad > 0.0 && vCad > 0.0) {
                absErrSum += abs(vCad - hCad)
                pairedCount++
            }
        }
        assertTrue("Expected > 3,400 paired active seconds against H10, got $pairedCount", pairedCount > 3_400)
        val mae = absErrSum / pairedCount
        assertTrue("Active-running Verity vs H10 MAE must stay <= 0.50 spm (got $mae over n=$pairedCount)", mae <= 0.50)
    }

    private fun feedH10Sine(
        estimator: PolarLiveRunningCadenceEstimator,
        startMs: Long,
        durationMs: Long,
        sampleRateHz: Int,
        stepFreqHz: Double,
        amplitudeMg: Double
    ) {
        val stepMs = 1000L / sampleRateHz
        var tMs = startMs
        while (tMs <= startMs + durationMs) {
            val tSec = tMs / 1000.0
            val zMg = (1000.0 + amplitudeMg * sin(2.0 * PI * stepFreqHz * tSec)).roundToInt()
            estimator.onAccSample(0, 0, zMg, tMs)
            tMs += stepMs
        }
    }

    private fun feedH10Adversarial(
        estimator: PolarLiveRunningCadenceEstimator,
        durationMs: Long,
        sampleRateHz: Int,
        stepFreqHz: Double,
        harmonic2fRatio: Double,
        driftAmplitudeMg: Double,
        noiseAmplitudeMg: Double
    ) {
        val stepMs = 1000L / sampleRateHz
        var tMs = 0L
        while (tMs <= durationMs) {
            val tSec = tMs / 1000.0
            val fundamental = 600.0 * sin(2.0 * PI * stepFreqHz * tSec)
            val harmonic2f = 600.0 * harmonic2fRatio * sin(2.0 * PI * (2.0 * stepFreqHz) * tSec)
            val drift = driftAmplitudeMg * sin(2.0 * PI * 0.2 * tSec)
            val highFreqNoise = noiseAmplitudeMg * sin(2.0 * PI * 18.0 * tSec)
            val zMg = (1000.0 + fundamental + harmonic2f + drift + highFreqNoise).roundToInt()
            estimator.onAccSample(0, 0, zMg, tMs)
            tMs += stepMs
        }
    }

    private fun feedVerityInterleaved(
        estimator: PolarLiveRunningCadenceEstimator,
        startMs: Long,
        durationMs: Long,
        strideFreqHz: Double,
        axisX: Double,
        axisY: Double,
        axisZ: Double,
        gyroPeakDps: Double
    ) {
        val periodNsStepMs = 1000.0 / 52.0
        var idx = 0
        while (true) {
            val tMs = startMs + (idx * periodNsStepMs).roundToInt()
            if (tMs > startMs + durationMs) break
            val tSec = tMs / 1000.0
            val phase = 2.0 * PI * strideFreqHz * tSec
            val wave = sin(phase)
            val accGravityX = (1000.0 * axisX * cos(phase) * 0.3).roundToInt()
            val accGravityY = (1000.0 * axisY * cos(phase) * 0.3).roundToInt()
            val accGravityZ = (1000.0 + 400.0 * abs(wave) * axisZ * 0.2).roundToInt()
            estimator.onAccSample(accGravityX, accGravityY, accGravityZ, tMs)
            estimator.onGyroSample(
                (gyroPeakDps * axisX * wave).toFloat(),
                (gyroPeakDps * axisY * wave).toFloat(),
                (gyroPeakDps * axisZ * wave).toFloat(),
                tMs
            )
            idx++
        }
    }

    private fun feedVerityInterleavedTracked(
        estimator: PolarLiveRunningCadenceEstimator,
        startMs: Long,
        durationMs: Long,
        strideFreqHz: Double,
        gyroPeakDps: Double,
        onTime: (Long) -> Unit
    ) {
        val periodNsStepMs = 1000.0 / 52.0
        var idx = 0
        while (true) {
            val tMs = startMs + (idx * periodNsStepMs).roundToInt()
            if (tMs > startMs + durationMs) break
            onTime(tMs)
            val tSec = tMs / 1000.0
            val phase = 2.0 * PI * strideFreqHz * tSec
            val wave = sin(phase)
            val ax = (1000.0 * 0.48 * cos(phase) * 0.3).roundToInt()
            val ay = (1000.0 * -0.71 * cos(phase) * 0.3).roundToInt()
            val az = (1000.0 + 400.0 * abs(wave) * 0.51429563 * 0.2).roundToInt()
            estimator.onAccSample(ax, ay, az, tMs)
            estimator.onGyroSample(
                (gyroPeakDps * 0.48 * wave).toFloat(),
                (gyroPeakDps * -0.71 * wave).toFloat(),
                (gyroPeakDps * 0.51429563 * wave).toFloat(),
                tMs
            )
            idx++
        }
    }

    private fun feedVerityStill(
        estimator: PolarLiveRunningCadenceEstimator,
        startMs: Long,
        durationMs: Long,
        onTime: (Long) -> Unit = {}
    ) {
        val periodNsStepMs = 1000.0 / 52.0
        var idx = 0
        while (true) {
            val tMs = startMs + (idx * periodNsStepMs).roundToInt()
            if (tMs > startMs + durationMs) break
            onTime(tMs)
            estimator.onAccSample(200, 960, -240, tMs)
            estimator.onGyroSample(0.2f, -0.3f, 0.1f, tMs)
            idx++
        }
    }

    private fun feedVerityGesture(
        estimator: PolarLiveRunningCadenceEstimator,
        startMs: Long,
        durationMs: Long,
        cycles: Double,
        freqHz: Double,
        gyroPeakDps: Double
    ) {
        val periodNsStepMs = 1000.0 / 52.0
        val gestureDurSec = cycles / freqHz
        var idx = 0
        while (true) {
            val tMs = startMs + (idx * periodNsStepMs).roundToInt()
            if (tMs > startMs + durationMs) break
            val dtSec = (tMs - startMs) / 1000.0
            if (dtSec <= gestureDurSec) {
                val env = sin(PI * dtSec / gestureDurSec)
                val wave = env * sin(2.0 * PI * freqHz * dtSec)
                estimator.onAccSample(
                    (200.0 + 250.0 * wave).roundToInt(),
                    (960.0 + 180.0 * env).roundToInt(),
                    (-240.0 + 150.0 * wave).roundToInt(),
                    tMs
                )
                estimator.onGyroSample(
                    (gyroPeakDps * 0.6 * wave).toFloat(),
                    (gyroPeakDps * 0.8 * wave).toFloat(),
                    (gyroPeakDps * 0.2 * wave).toFloat(),
                    tMs
                )
            } else {
                estimator.onAccSample(200, 960, -240, tMs)
                estimator.onGyroSample(1.5f, -1.0f, 0.5f, tMs)
            }
            idx++
        }
    }

    private fun feedVerityQuietGyroWithAccTaps(
        estimator: PolarLiveRunningCadenceEstimator,
        durationMs: Long
    ) {
        val periodNsStepMs = 1000.0 / 52.0
        var idx = 0
        while (true) {
            val tMs = (idx * periodNsStepMs).roundToInt().toLong()
            if (tMs > durationMs) break
            val tSec = tMs / 1000.0
            val tap = if (idx % 40 == 15) 140 else 0
            val ringing = (10.0 * sin(2.0 * PI * 3.2 * tSec)).roundToInt()
            estimator.onAccSample(200, 960, -240 + tap + ringing, tMs)
            estimator.onGyroSample(0.8f, -0.6f, 0.4f, tMs)
            idx++
        }
    }

    private fun abs(value: Double): Double = if (value < 0) -value else value
}
