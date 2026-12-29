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
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Unit and simulation tests for [ExtendedRtsAltitudeSlopeSmoother]
 * (REQ-FIL-017.2, TST-FIL-017.2, ATT-7750).
 */
class ExtendedRtsAltitudeSlopeSmootherTest {

    @Test
    fun testDelayedAnchorConvergence_eliminatesInitialElevationBias() {
        // 120 seconds hill climb (+8% grade = 0.08) at 5 m/s -> true delta h = 5 * 0.08 = 0.4 m/s
        // Start true alt = 500.0 m
        // Barometer has +20m initial offset (starts at 520m, rises by 0.4 m/s)
        // First 60s: NO DEM reference available (null)
        // At t = 60s..120s: DEM reference lock available at true altitude (500 + t * 0.4)
        val samples = mutableListOf<RawAltitudeSample>()
        var tMs = 1000000L
        val speed = 5.0
        val trueSlope = 0.08
        val initialTrueAlt = 500.0
        val baroOffset = 20.0

        for (i in 0 until 120) {
            val tSec = i.toDouble()
            val trueAlt = initialTrueAlt + tSec * speed * trueSlope
            val baroAlt = trueAlt + baroOffset
            val demRef = if (i >= 60) trueAlt else null

            samples.add(
                RawAltitudeSample(
                    timestampMs = tMs,
                    rawAltitudeM = baroAlt,
                    referenceAltitudeM = demRef,
                    smoothedSpeedMps = speed
                )
            )
            tMs += 1000L
        }

        val smoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(samples)
        assertEquals(120, smoothed.size)

        // The RTS backward pass propagates the DEM anchor backward to t=0, eliminating the +20m initial offset
        val initialSmoothedAlt = smoothed[0].altitudeM
        val initialError = abs(initialSmoothedAlt - initialTrueAlt)
        assertTrue(
            "Initial smoothed alt was $initialSmoothedAlt (true $initialTrueAlt, baro was 520.0), error $initialError m",
            initialError < 5.0
        )

        // Verify slope grade converges near 8% (+/- 2%)
        val midSlope = smoothed[60].slopePercent
        assertTrue("Smoothed slope at t=60s was $midSlope%, expected ~8%", midSlope in 6.0..10.0)
    }

    @Test
    fun testStandstillClamping_suppressesFalseClimbAccumulation() {
        // 5-minute coffee stop (300 samples at 1 Hz, v = 0.0 m/s)
        // Barometric pressure drops, simulating a false +8.0 m elevation gain (1 hPa weather change)
        val samples = mutableListOf<RawAltitudeSample>()
        var tMs = 2000000L
        val baseAlt = 400.0

        for (i in 0 until 300) {
            val weatherDrift = (i.toDouble() / 300.0) * 8.0 // +8m drift over 5 mins
            samples.add(
                RawAltitudeSample(
                    timestampMs = tMs,
                    rawAltitudeM = baseAlt + weatherDrift,
                    referenceAltitudeM = null,
                    smoothedSpeedMps = 0.0,
                    isStandstill = true
                )
            )
            tMs += 1000L
        }

        val smoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(samples)
        assertEquals(300, smoothed.size)

        // Standstill clamping: Q_g = 0, dh = 0 -> smoothed slope and ascent accumulation must remain 0.0
        val finalAscent = smoothed.last().ascentM
        assertEquals("False climb accumulated during standstill coffee stop: $finalAscent m", 0.0, finalAscent, 0.01)

        val finalDescent = smoothed.last().descentM
        assertEquals("False descent accumulated during standstill: $finalDescent m", 0.0, finalDescent, 0.01)

        for (pt in smoothed) {
            assertEquals("Slope non-zero during standstill: ${pt.slopePercent}%", 0.0, pt.slopePercent, 0.01)
        }
    }

    // TST-FIL-027.5: 2.0 m anchor hysteresis rejects moving micro-ripples while preserving genuine climbs
    @Test
    fun testHysteresisDeadband_rejectsMicroRipplesWhilePreservingRealClimb_tstFil027_5() {
        // 1. Flat moving ride (5.0 m/s) with +-0.6 m elevation ripples (< 2.0 m hysteresis) -> 0.0 m ascent/descent
        val flatSamples = (0 until 120).map { sec ->
            val ripple = if (sec % 4 < 2) 0.6 else -0.6
            RawAltitudeSample(
                timestampMs = 1_000_000L + sec * 1000L,
                rawAltitudeM = 438.0 + ripple,
                referenceAltitudeM = 438.0 + ripple,
                smoothedSpeedMps = 5.0
            )
        }
        val flatSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(flatSamples)
        assertEquals("Flat micro-ripples must accumulate 0.0 m ascent", 0.0, flatSmoothed.last().ascentM, 1e-6)
        assertEquals("Flat micro-ripples must accumulate 0.0 m descent", 0.0, flatSmoothed.last().descentM, 1e-6)

        // 2. Genuine +20.0 m climb over 80s (0..80) at 5.0 m/s -> accumulates >= 17.0 m
        val climbSamples = (0..80).map { sec ->
            val alt = 438.0 + sec * 0.25
            RawAltitudeSample(
                timestampMs = 2_000_000L + sec * 1000L,
                rawAltitudeM = alt,
                referenceAltitudeM = alt,
                smoothedSpeedMps = 5.0
            )
        }
        val climbSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(climbSamples)
        assertTrue(
            "Genuine +20 m climb must accumulate >= 17.0 m ascent (was ${climbSmoothed.last().ascentM})",
            climbSmoothed.last().ascentM >= 17.0
        )
    }

    // TST-FIL-028.4: Carriage-aware baro noise scaling dampens pocket pulses vs handlebar fidelity
    @Test
    fun testCarriageModeBaroVarianceScaling_dampensPocketJitterVsHandlebar_tstFil028_4() {
        val baseSamples = (0 until 30).map { sec ->
            val pulse = if (sec in 10..12) 4.0 else 0.0
            RawAltitudeSample(
                timestampMs = 3_000_000L + sec * 1000L,
                rawAltitudeM = 400.0 + pulse,
                referenceAltitudeM = null,
                smoothedSpeedMps = 6.0
            )
        }
        val handlebarSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(
            baseSamples.map { it.copy(carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR) }
        )
        val pocketSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(
            baseSamples.map { it.copy(carriageMode = PhoneCarriageMode.BIKE_FRONT_POCKET) }
        )

        val handlebarPeakDeviation = handlebarSmoothed.maxOf { abs(it.altitudeM - 400.0) }
        val pocketPeakDeviation = pocketSmoothed.maxOf { abs(it.altitudeM - 400.0) }
        assertTrue(
            "Pocket mode (rBaro=2.0) must attenuate transient pressure pulse stronger than handlebar (pocket=$pocketPeakDeviation, handlebar=$handlebarPeakDeviation)",
            pocketPeakDeviation < handlebarPeakDeviation
        )
    }

    // TST-FIL-033.1: Zum Bäcker #58 closed-loop DEM grid step at slow start + 20s standstill
    @Test
    fun testZumBaeckerStartupDemGridStepAndStandstill_noSlopeBlowupOrInitialOvershoot_tstFil033_1() {
        val samples = mutableListOf<RawAltitudeSample>()
        var tMs = 4_000_000L

        for (sec in 0 until 180) {
            val speed: Double
            val isStandstill: Boolean
            val baroAlt: Double
            val demAlt: Double
            when {
                // Slow startup (~5 m travel over t=0..7 s) with integer DEM stepping 438 -> 435 at t=4 s
                sec < 4 -> {
                    speed = 0.8
                    isStandstill = false
                    baroAlt = 437.93 - sec * 0.05
                    demAlt = 438.0
                }
                sec < 8 -> {
                    speed = 0.7
                    isStandstill = false
                    baroAlt = 437.70 - (sec - 4) * 0.05
                    demAlt = 435.0
                }
                // 20 s standstill (t=8..28 s)
                sec < 29 -> {
                    speed = 0.0
                    isStandstill = true
                    baroAlt = 437.50
                    demAlt = if (sec < 18) 435.0 else 438.0
                }
                // Flat roll-away (t=29..49 s) at 438 m
                sec < 50 -> {
                    speed = 4.5
                    isStandstill = false
                    baroAlt = 437.50
                    demAlt = 438.0
                }
                // Genuine +20 m climb (t=50..114 s, 65 s at 5 m/s -> ~6.15% grade)
                sec < 115 -> {
                    val alt = 438.0 + ((sec - 49).toDouble() / 65.0) * 20.0
                    speed = 5.0
                    isStandstill = false
                    baroAlt = alt - 0.5
                    demAlt = kotlin.math.floor(alt)
                }
                // Genuine -20 m descent back to 438 m closed loop (t=115..179 s)
                else -> {
                    val alt = 458.0 - ((sec - 114).toDouble() / 65.0) * 20.0
                    speed = 5.0
                    isStandstill = false
                    baroAlt = alt - 0.5
                    demAlt = kotlin.math.floor(alt)
                }
            }
            samples.add(
                RawAltitudeSample(
                    timestampMs = tMs,
                    rawAltitudeM = baroAlt,
                    referenceAltitudeM = demAlt,
                    smoothedSpeedMps = speed,
                    isStandstill = isStandstill,
                    carriageMode = PhoneCarriageMode.BIKE_FRONT_POCKET
                )
            )
            tMs += 1000L
        }

        val smoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(samples)
        assertEquals(180, smoothed.size)

        val startAlt = smoothed[0].altitudeM
        assertTrue(
            "Initial smoothed altitude must stay within +-2.0 m of 438.0 m (was $startAlt m)",
            abs(startAlt - 438.0) <= 2.0
        )
        assertTrue(
            "All smoothed slopes must remain within +-35% (max=${smoothed.maxOf { abs(it.slopePercent) }}%)",
            smoothed.all { it.slopePercent.isFinite() && abs(it.slopePercent) <= 35.0 + 1e-6 }
        )
        val maxFlatStartSlope = smoothed.take(29).maxOf { abs(it.slopePercent) }
        assertTrue(
            "Flat-start slope must stay < 10% (was $maxFlatStartSlope%)",
            maxFlatStartSlope < 10.0
        )
        val finalAscent = smoothed.last().ascentM
        val finalDescent = smoothed.last().descentM
        assertTrue(
            "Genuine +20 m climb must be preserved (ascent=$finalAscent m)",
            finalAscent >= 16.0
        )
        assertTrue(
            "Closed-loop ascent/descent must match within 3.0 m (ascent=$finalAscent, descent=$finalDescent)",
            abs(finalAscent - finalDescent) <= 3.0
        )
    }

    // TST-FIL-033.1: Steep mountain transient -10 m DEM grid-boundary step stays bounded without +20 m overshoot
    @Test
    fun testSteepMountainTransientDemStepAndStandstill_staysBoundedWithoutOvershoot_tstFil033_1() {
        val samples = (0 until 120).map { sec ->
            val speed = when {
                sec < 8 -> 0.8
                sec < 29 -> 0.0
                else -> 5.0
            }
            val demAlt = if (sec in 4..7) 428.0 else 438.0
            RawAltitudeSample(
                timestampMs = 5_000_000L + sec * 1000L,
                rawAltitudeM = 437.5,
                referenceAltitudeM = demAlt,
                smoothedSpeedMps = speed,
                isStandstill = speed < 0.3,
                carriageMode = PhoneCarriageMode.BIKE_FRONT_POCKET
            )
        }

        val smoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(samples)
        assertEquals(120, smoothed.size)
        assertTrue(
            "Start altitude must stay bounded near 438 m without +20 m overshoot (was ${smoothed[0].altitudeM} m)",
            abs(smoothed[0].altitudeM - 438.0) <= 2.5
        )
        assertTrue(
            "All slopes must stay within +-35% (max=${smoothed.maxOf { abs(it.slopePercent) }}%)",
            smoothed.all { it.slopePercent.isFinite() && abs(it.slopePercent) <= 35.0 + 1e-6 }
        )
        assertTrue(
            "Flat-start slope must stay < 10% (max=${smoothed.take(29).maxOf { abs(it.slopePercent) }}%)",
            smoothed.take(29).all { abs(it.slopePercent) < 10.0 }
        )
    }

    // TST-FIL-033.1: Helper NaN/bounds guards and exact 3x3 Joseph SPD covariance update
    @Test
    fun testHelperGuards_lowSpeedGainClampAndJosephSpd_tstFil033_1() {
        assertEquals(0.0, ExtendedRtsAltitudeSlopeSmoother.lowSpeedSlopeGainFactor(Double.NaN), 1e-12)
        assertEquals(0.0, ExtendedRtsAltitudeSlopeSmoother.lowSpeedSlopeGainFactor(Double.POSITIVE_INFINITY), 1e-12)
        assertEquals(0.0, ExtendedRtsAltitudeSlopeSmoother.lowSpeedSlopeGainFactor(0.2), 1e-12)
        assertEquals(0.25, ExtendedRtsAltitudeSlopeSmoother.lowSpeedSlopeGainFactor(0.75), 1e-9)
        assertEquals(1.0, ExtendedRtsAltitudeSlopeSmoother.lowSpeedSlopeGainFactor(1.2), 1e-12)

        assertEquals(0.0, ExtendedRtsAltitudeSlopeSmoother.clampPhysicalSlope(Double.NaN), 1e-12)
        assertEquals(-0.35, ExtendedRtsAltitudeSlopeSmoother.clampPhysicalSlope(-0.91), 1e-12)
        assertEquals(0.35, ExtendedRtsAltitudeSlopeSmoother.clampPhysicalSlope(0.55), 1e-12)

        // Suboptimal gain k1=0.0 on correlated P must remain strictly symmetric and SPD
        val p = arrayOf(
            doubleArrayOf(4.0, 0.05, -0.5),
            doubleArrayOf(0.05, 0.0025, 0.01),
            doubleArrayOf(-0.5, 0.01, 40.0)
        )
        ExtendedRtsAltitudeSlopeSmoother.josephCovarianceUpdate3x3(
            p = p,
            kVec = doubleArrayOf(0.5, 0.0, -0.0625),
            hVec = doubleArrayOf(1.0, 0.0, 0.0),
            rVar = 4.0
        )
        for (i in 0 until 3) {
            assertTrue("Diagonal p[$i][$i] must stay positive", p[i][i] > 0.0)
            for (j in 0 until 3) {
                assertEquals("Joseph update must be symmetric at ($i,$j)", p[i][j], p[j][i], 1e-12)
            }
        }
        val det = p[0][0] * (p[1][1] * p[2][2] - p[1][2] * p[2][1]) -
            p[0][1] * (p[1][0] * p[2][2] - p[1][2] * p[2][0]) +
            p[0][2] * (p[1][0] * p[2][1] - p[1][1] * p[2][0])
        assertTrue("Joseph updated covariance must be strictly positive-definite (det=$det)", det > 0.0)
    }

    // TST-FIL-033.3: Barometer-free DEM/GPS-only stream, leading-null rows, and n==1 non-finite guard
    @Test
    fun testBarometerFreeDemOnlyLeadingNullAndSingleSample_finiteAndPhysicallyBounded_tstFil033_3() {
        // 1. Barometer-free phone (rawAltitudeM = Double.NaN, DEM/GPS climb +10% then descent -10%)
        val baroFreeSamples = (0 until 120).map { sec ->
            val speed = if (sec < 60) 4.0 else 6.0
            val alt = if (sec < 60) {
                500.0 + sec * 0.4 // +10% at 4 m/s
            } else {
                500.0 + 59 * 0.4 - (sec - 59) * 0.6 // -10% at 6 m/s
            }
            RawAltitudeSample(
                timestampMs = 6_000_000L + sec * 1000L,
                rawAltitudeM = Double.NaN,
                referenceAltitudeM = alt,
                smoothedSpeedMps = speed
            )
        }
        val baroFreeSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(baroFreeSamples)
        assertEquals(120, baroFreeSmoothed.size)
        assertTrue(
            "Barometer-free outputs must all be finite and physically bounded",
            baroFreeSmoothed.all {
                it.altitudeM.isFinite() &&
                    it.slopePercent.isFinite() &&
                    abs(it.slopePercent) <= 35.0 + 1e-6 &&
                    it.ascentM.isFinite() &&
                    it.descentM.isFinite()
            }
        )
        assertTrue(
            "Barometer-free climb must learn positive slope (mid-climb=${baroFreeSmoothed[35].slopePercent}%)",
            baroFreeSmoothed[35].slopePercent in 5.0..15.0
        )
        assertTrue(
            "Barometer-free descent must learn negative slope (mid-descent=${baroFreeSmoothed[95].slopePercent}%)",
            baroFreeSmoothed[95].slopePercent in -15.0..-5.0
        )
        assertTrue("Barometer-free climb must accumulate ascent (was ${baroFreeSmoothed.last().ascentM})", baroFreeSmoothed.last().ascentM >= 15.0)
        assertTrue("Barometer-free descent must accumulate descent (was ${baroFreeSmoothed.last().descentM})", baroFreeSmoothed.last().descentM >= 25.0)

        // 2. Leading-null rows must NOT poison state with NaN or 0.0 m sea-level spike
        val leadingNullSamples = (0 until 20).map { sec ->
            val hasData = sec >= 4
            RawAltitudeSample(
                timestampMs = 7_000_000L + sec * 1000L,
                rawAltitudeM = if (hasData) 438.0 else Double.NaN,
                referenceAltitudeM = if (hasData) 438.0 else null,
                smoothedSpeedMps = if (hasData) 5.0 else 0.0,
                isStandstill = !hasData
            )
        }
        val leadingNullSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(leadingNullSamples)
        assertTrue(
            "Leading-null workout must produce finite altitudes near 438 m (min=${leadingNullSmoothed.minOf { it.altitudeM }})",
            leadingNullSmoothed.all { it.altitudeM.isFinite() && abs(it.altitudeM - 438.0) <= 2.0 }
        )

        // 3. Single-sample n==1 with non-finite altitude must emit finite 0.0 (never NaN)
        val singleNaN = ExtendedRtsAltitudeSlopeSmoother.smooth(
            listOf(
                RawAltitudeSample(
                    timestampMs = 8_000_000L,
                    rawAltitudeM = Double.NaN,
                    referenceAltitudeM = null,
                    smoothedSpeedMps = Double.NaN
                )
            )
        )
        assertEquals(1, singleNaN.size)
        assertEquals(0.0, singleNaN[0].altitudeM, 1e-12)
        assertEquals(0.0, singleNaN[0].slopePercent, 1e-12)
    }

    // REQ-STB-025.4 / TST-STB-025.4: Direct ERTS smoother absorbs sustained +20.2 m barometer reset step into b_baro without slope spike
    @Test
    fun testSustainedBaroResetStep_absorbedIntoBiasWithoutSlopeSpike_TST_STB_025_4() {
        val baseTs = 9_000_000L
        val samples = (0 until 80).map { sec ->
            val ts = if (sec < 40) baseTs + sec * 1000L else baseTs + (sec + 3) * 1000L
            val baro = if (sec < 40) 430.6 else 450.8 // +20.2 m uncalibrated barometer step after 4 s restart gap
            RawAltitudeSample(
                timestampMs = ts,
                rawAltitudeM = baro,
                referenceAltitudeM = 430.6,
                smoothedSpeedMps = 3.4,
                isStandstill = false,
                carriageMode = PhoneCarriageMode.RUN_WAIST_HIP
            )
        }

        val detected = ExtendedRtsAltitudeSlopeSmoother.detectDirectBaroResetSteps(samples)
        assertTrue("Direct smoother must detect sustained +20.2 m reset step at idx=40", detected.contains(40))

        val smoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(samples)
        val maxAbsSlope = smoothed.maxOf { abs(it.slopePercent) }
        val maxAltDev = smoothed.maxOf { abs(it.altitudeM - 430.6) }

        assertTrue(
            "ERTS slope across sustained +20.2 m barometer step must stay < 5% (got $maxAbsSlope%)",
            maxAbsSlope < 5.0
        )
        assertTrue(
            "ERTS altitude across sustained +20.2 m barometer step must remain flat near 430.6 m (maxDev=$maxAltDev m)",
            maxAltDev < 3.0
        )
    }

    // REQ-FIL-040.4 / TST-FIL-040.4: Low-speed end-of-ride braking deceleration prevents -11% slope plunge
    // on flat road while preserving real -8% downhill braking and guarding sub-100ms dt jitter / pause gaps.
    @Test
    fun testLowSpeedBrakingProtection_eliminatesFlatBrakingPlungeAndPreservesDownhill_TST_FIL_040_4() {
        val baseTs = 10_000_000L

        // 1. Flat road (DEM = 438.0 m): 20 s steady cruise at 5.5 m/s, then 15 s braking 5.5 -> 0.6 m/s
        //    with simultaneous -2.0 m barometer decompression drop, followed by 5 s standstill.
        val flatBrakingSamples = (0 until 40).map { sec ->
            val speed = when {
                sec < 20 -> 5.5
                sec < 35 -> 5.5 - (4.9 * (sec - 19) / 15.0)
                else -> 0.0
            }
            val baroDrop = when {
                sec < 20 -> 0.0
                sec < 35 -> -2.0 * ((sec - 19) / 15.0)
                else -> -2.0
            }
            RawAltitudeSample(
                timestampMs = baseTs + sec * 1000L,
                rawAltitudeM = 438.0 + baroDrop,
                referenceAltitudeM = 438.0,
                smoothedSpeedMps = speed,
                isStandstill = speed < 0.3,
                carriageMode = PhoneCarriageMode.BIKE_FRONT_POCKET
            )
        }
        val flatSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(flatBrakingSamples)
        val brakingWindow = flatSmoothed.subList(20, 35)
        val maxAbsBrakingSlope = brakingWindow.maxOf { abs(it.slopePercent) }
        val maxAltDeviation = brakingWindow.maxOf { abs(it.altitudeM - 438.0) }
        assertTrue(
            "Flat braking slope must stay within |SLOPE| <= 4.0% (no -11% dip; got $maxAbsBrakingSlope%)",
            maxAbsBrakingSlope <= 4.0
        )
        assertTrue(
            "Flat braking altitude must remain anchored near 438.0 m (maxDev=$maxAltDeviation m)",
            maxAltDeviation <= 1.5
        )

        // 2. Real -8% downhill braking (5.5 -> 1.0 m/s): must preserve smooth negative slope (not clamped to 0%)
        var downhillAlt = 500.0
        val downhillSamples = (0 until 35).map { sec ->
            val speed = if (sec < 20) 5.5 else 5.5 - (4.5 * (sec - 19) / 15.0)
            if (sec > 0) downhillAlt += -0.08 * speed
            RawAltitudeSample(
                timestampMs = baseTs + 100_000L + sec * 1000L,
                rawAltitudeM = downhillAlt,
                referenceAltitudeM = downhillAlt,
                smoothedSpeedMps = speed,
                isStandstill = false,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }
        val downhillSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(downhillSamples)
        val midDownhillBrakingSlope = downhillSmoothed[28].slopePercent
        assertTrue(
            "Real -8% downhill braking must preserve smooth negative slope in -11%..-3% (got $midDownhillBrakingSlope%)",
            midDownhillBrakingSlope in -11.0..-3.0
        )

        // 3. Sub-100ms duplicate timestamp jitter & >5 s pause gap remain finite and well-behaved
        val jitterAndPauseSamples = listOf(
            RawAltitudeSample(baseTs, 440.0, 440.0, 5.0, false),
            RawAltitudeSample(baseTs + 1L, 440.0, 440.0, 4.9, false), // dt = 0.001 s -> accel ignored
            RawAltitudeSample(baseTs + 1_000L, 440.4, 440.4, 5.0, false),
            RawAltitudeSample(baseTs + 12_000L, 440.4, 440.4, 2.0, false), // 11 s pause gap -> clean decay
            RawAltitudeSample(baseTs + 13_000L, 440.5, 440.5, 2.0, false)
        )
        val jitterSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(jitterAndPauseSamples)
        assertTrue(
            "Sub-100ms jitter and >5 s pause gap must produce finite smooth outputs",
            jitterSmoothed.all { it.altitudeM.isFinite() && it.slopePercent.isFinite() }
        )
    }

    // REQ-FIL-045.3 / TST-FIL-045.3: Multi-pause altitude segmentation, zero phantom g*v*dt_pause jump,
    // trailing 1-sample ascent/descent/bias/fallback continuity, and DEM-only bias carryover.
    @Test
    fun testPauseGapSegmentation_zeroPhantomJumpAndTrailingSingleSampleAndBiasCarryover_TST_FIL_045_3() {
        // 1. Overflow-safe isTimestampPauseGap checks
        org.junit.Assert.assertFalse(ExtendedRtsAltitudeSlopeSmoother.isTimestampPauseGap(1_000L, 6_000L))
        assertTrue(ExtendedRtsAltitudeSlopeSmoother.isTimestampPauseGap(1_000L, 6_001L))
        assertTrue(ExtendedRtsAltitudeSlopeSmoother.isTimestampPauseGap(Long.MIN_VALUE, 0L))
        org.junit.Assert.assertFalse(ExtendedRtsAltitudeSlopeSmoother.isTimestampPauseGap(Long.MAX_VALUE - 1_000L, Long.MAX_VALUE))

        // 2. Multi-pause climb/descent:
        //    Seg 0 (0..59): +20 m climb at 5.0 m/s (+6.7% grade, 500 -> 520 m)
        //    4 s auto-pause (isPauseGap = true, dt = 5 s) -> Seg 1 (60..79): flat 520 m
        //    17 s auto-pause -> Seg 2 (80..99): flat 520 m
        //    134 s auto-pause (resume 3.84 m/s while prior climb was steep!) -> Seg 3 (100..139): -10 m descent (520 -> 510 m)
        //    610 s (> 10 min) manual pause with +12 m baro weather drift during pause -> Seg 4 (140..159): flat 510 m (DEM=510, baro=522)
        //    20 s pause -> Seg 5 (160): trailing 1-sample post-pause segment (must preserve cumulative ascent/descent!)
        val samples = mutableListOf<RawAltitudeSample>()
        var tMs = 20_000_000L

        // Seg 0: 60 s climb 500 -> 520 m (baro offset +5 m)
        for (i in 0 until 60) {
            if (i > 0) tMs += 1_000L
            val trueAlt = 500.0 + (20.0 * i / 59.0)
            samples.add(RawAltitudeSample(tMs, trueAlt + 5.0, trueAlt, 5.0, false))
        }
        val pause4s = samples.size
        tMs += 5_000L
        for (i in 0 until 20) {
            if (i > 0) tMs += 1_000L
            samples.add(RawAltitudeSample(tMs, 525.0, 520.0, 5.0, false, isPauseGap = (i == 0)))
        }
        val pause17s = samples.size
        tMs += 17_000L
        for (i in 0 until 20) {
            if (i > 0) tMs += 1_000L
            samples.add(RawAltitudeSample(tMs, 525.0, 520.0, 4.0, false))
        }
        val pause134s = samples.size
        tMs += 134_000L // 134 s pause resuming at 3.84 m/s
        for (i in 0 until 40) {
            if (i > 0) tMs += 1_000L
            val trueAlt = 520.0 - (10.0 * i / 39.0)
            val spd = if (i == 0) 3.84 else 5.0
            samples.add(RawAltitudeSample(tMs, trueAlt + 5.0, trueAlt, spd, false))
        }
        val pause610s = samples.size
        tMs += 610_000L // > 10 min manual pause with +12 m weather drift in baro (510 -> 522 m raw baro, DEM stays 510 m)
        for (i in 0 until 20) {
            if (i > 0) tMs += 1_000L
            samples.add(RawAltitudeSample(tMs, 522.0, 510.0, 5.0, false))
        }
        val pauseTrailingSingle = samples.size
        tMs += 20_000L // Trailing 1-sample segment after pause
        samples.add(RawAltitudeSample(tMs, 522.0, 510.0, 4.0, false))

        val smoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(samples)
        assertEquals(samples.size, smoothed.size)
        assertTrue(
            "All outputs must be finite and within +-35% slope",
            smoothed.all { it.altitudeM.isFinite() && it.slopePercent.isFinite() && abs(it.slopePercent) <= 35.0 + 1e-6 }
        )

        // Every pause-resume row must emit verticalSpeedMps == 0.0 and zero phantom altitude jump
        for (pIdx in listOf(pause4s, pause17s, pause134s, pause610s, pauseTrailingSingle)) {
            assertEquals("Pause boundary $pIdx must emit 0.0 m/s vertical speed", 0.0, smoothed[pIdx].verticalSpeedMps, 1e-12)
        }
        assertTrue(
            "134 s pause resume altitude must stay near 520 m without g*v*dt_pause jump (was ${smoothed[pause134s].altitudeM})",
            abs(smoothed[pause134s].altitudeM - 520.0) <= 2.5
        )
        assertTrue(
            "610 s manual pause with +12 m baro weather drift must stay near 510 m (was ${smoothed[pause610s].altitudeM})",
            abs(smoothed[pause610s].altitudeM - 510.0) <= 2.5
        )

        // Cumulative ascent/descent must remain monotonic and preserved on trailing 1-sample segment (never reset to 0!)
        for (i in 1 until smoothed.size) {
            assertTrue("Ascent must be non-decreasing at $i", smoothed[i].ascentM >= smoothed[i - 1].ascentM - 1e-9)
            assertTrue("Descent must be non-decreasing at $i", smoothed[i].descentM >= smoothed[i - 1].descentM - 1e-9)
        }
        assertTrue("Active climb (~20 m) preserved on trailing 1-sample tail (was ${smoothed.last().ascentM})", smoothed.last().ascentM >= 16.0)
        assertTrue("Active descent (~10 m) preserved on trailing 1-sample tail (was ${smoothed.last().descentM})", smoothed.last().descentM >= 7.0)
        assertEquals("Trailing 1-sample segment must carry exact prior ascent", smoothed[pauseTrailingSingle - 1].ascentM, smoothed.last().ascentM, 1e-9)
        assertEquals("Trailing 1-sample segment must carry exact prior descent", smoothed[pauseTrailingSingle - 1].descentM, smoothed.last().descentM, 1e-9)

        // 3. DEM-only middle segment forwarding learned +15 m baro bias to baro-only final segment + all-NaN fallback
        val biasHandoffSamples = mutableListOf<RawAltitudeSample>()
        var bt = 30_000_000L
        // Seg 0: baro = 515 m, DEM = 500 m -> learns b_baro ~= +15 m
        for (i in 0 until 40) {
            if (i > 0) bt += 1_000L
            biasHandoffSamples.add(RawAltitudeSample(bt, 515.0, 500.0, 5.0, false))
        }
        // Pause -> Seg 1: DEM-only (no baro) at 500 m
        bt += 30_000L
        for (i in 0 until 15) {
            if (i > 0) bt += 1_000L
            biasHandoffSamples.add(RawAltitudeSample(bt, Double.NaN, 500.0, 5.0, false))
        }
        // Pause -> Seg 2: Baro-only (no DEM) at raw 515 m -> must inherit +15 m bias and stay near 500 m!
        val baroOnlyStart = biasHandoffSamples.size
        bt += 30_000L
        for (i in 0 until 15) {
            if (i > 0) bt += 1_000L
            biasHandoffSamples.add(RawAltitudeSample(bt, 515.0, null, 5.0, false))
        }
        // Pause -> Seg 3: Single baro-only sample (n == 1) -> must also subtract inherited +15 m bias (~500 m)
        val singleBaroOnlyIdx = biasHandoffSamples.size
        bt += 30_000L
        biasHandoffSamples.add(RawAltitudeSample(bt, 515.0, null, 5.0, false))
        // Pause -> Seg 4: All-NaN multi-sample & single-sample segments -> must use fallbackInitialAlt (~500 m, never 0.0!)
        val allNaNMultiIdx = biasHandoffSamples.size
        bt += 30_000L
        biasHandoffSamples.add(RawAltitudeSample(bt, Double.NaN, null, 5.0, false))
        bt += 1_000L
        biasHandoffSamples.add(RawAltitudeSample(bt, Double.NaN, null, 5.0, false))
        val allNaNSingleIdx = biasHandoffSamples.size
        bt += 30_000L
        biasHandoffSamples.add(RawAltitudeSample(bt, Double.NaN, null, 5.0, false))

        val biasSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(biasHandoffSamples)
        assertTrue(
            "Baro-only segment after DEM-only bridge must inherit +15 m bias near 500 m (was ${biasSmoothed[baroOnlyStart].altitudeM})",
            abs(biasSmoothed[baroOnlyStart].altitudeM - 500.0) <= 3.0
        )
        assertTrue(
            "Single-sample baro-only segment must inherit +15 m bias near 500 m (was ${biasSmoothed[singleBaroOnlyIdx].altitudeM})",
            abs(biasSmoothed[singleBaroOnlyIdx].altitudeM - 500.0) <= 3.0
        )
        assertTrue(
            "All-NaN multi-sample segment must stay at fallback ~500 m (not 0.0 m; was ${biasSmoothed[allNaNMultiIdx].altitudeM})",
            abs(biasSmoothed[allNaNMultiIdx].altitudeM - 500.0) <= 3.0
        )
        assertTrue(
            "All-NaN single-sample segment must stay at fallback ~500 m (not 0.0 m; was ${biasSmoothed[allNaNSingleIdx].altitudeM})",
            abs(biasSmoothed[allNaNSingleIdx].altitudeM - 500.0) <= 3.0
        )
    }

    // REQ-FIL-048.2 / TST-FIL-048.2: Walking-speed q_g regularization helper bounds, initial >100 m QNH bias seeding,
    // baro-armed 16 m^2 DEM variance + step gating (incl. Gate 3 Watchpoints 1 & 2), and flat-city walk stability.
    @Test
    fun testWalkingSpeedSlopeRegularization_qnhSeedingAndUrbanDemPlateau_tstFil048_2() {
        // 1. Helper bounds & preservation of lowSpeedSlopeGainFactor (TST-FIL-033.1)
        assertEquals(0.0, ExtendedRtsAltitudeSlopeSmoother.walkingSpeedSlopeProcessScale(Double.NaN), 1e-12)
        assertEquals(0.0, ExtendedRtsAltitudeSlopeSmoother.walkingSpeedSlopeProcessScale(Double.POSITIVE_INFINITY), 1e-12)
        assertEquals(0.0, ExtendedRtsAltitudeSlopeSmoother.walkingSpeedSlopeProcessScale(0.2), 1e-12)
        assertEquals(0.04, ExtendedRtsAltitudeSlopeSmoother.walkingSpeedSlopeProcessScale(0.3), 1e-9)
        val scaleAt12 = ExtendedRtsAltitudeSlopeSmoother.walkingSpeedSlopeProcessScale(1.2)
        assertTrue("Scale at 1.2 m/s must damp strongly (was $scaleAt12)", scaleAt12 in 0.14..0.20)
        assertEquals(1.0, ExtendedRtsAltitudeSlopeSmoother.walkingSpeedSlopeProcessScale(2.8), 1e-12)
        assertEquals(1.0, ExtendedRtsAltitudeSlopeSmoother.walkingSpeedSlopeProcessScale(12.0), 1e-12)
        assertEquals(0.25, ExtendedRtsAltitudeSlopeSmoother.lowSpeedSlopeGainFactor(0.75), 1e-9)
        assertEquals(1.0, ExtendedRtsAltitudeSlopeSmoother.lowSpeedSlopeGainFactor(1.2), 1e-12)

        // 2. Flat 1.2 m/s city walk (1000 s) with 108 m initial ISA-vs-MSL QNH offset (-10 m baro vs 98 m ref),
        //    periodic 0.20 m/s baro noise puffs, and a 7-min +12 m urban SRTM DEM plateau (t=420..840)
        val rng = java.util.Random(42L)
        val walkSamples = (0 until 1000).map { t ->
            val puff = if (t % 60 < 10) 0.8 * kotlin.math.sin(2.0 * kotlin.math.PI * (t % 20) / 10.0) else 0.0
            val baro = -10.0 + puff + rng.nextGaussian() * 0.20
            val dem = if (t in 420 until 840) 110.0 else 98.0
            RawAltitudeSample(
                timestampMs = 40_000_000L + t * 1_000L,
                rawAltitudeM = baro,
                referenceAltitudeM = dem,
                smoothedSpeedMps = 1.2,
                isStandstill = false,
                carriageMode = PhoneCarriageMode.WALKING_TRANSITION
            )
        }
        val smoothedWalk = ExtendedRtsAltitudeSlopeSmoother.smooth(walkSamples)
        assertEquals(1000, smoothedWalk.size)
        val maxAbsWalkSlope = smoothedWalk.maxOf { abs(it.slopePercent) }
        assertTrue(
            "Flat city walk with 108 m QNH offset, 0.20 m/s noise, and +12 m DEM plateau must keep |slope| < 5% (max=$maxAbsWalkSlope%)",
            maxAbsWalkSlope < 5.0
        )

        // 3. Gate 3 Watchpoints 1 & 2: noisy tick-0 DEM (+10 m), single-tick baro NaN dropout,
        //    and baro reset step with concurrent DEM must remain bounded without spurious spikes
        val edgeSamples = (0 until 80).map { t ->
            val baro = when {
                t == 20 -> Double.NaN
                t >= 45 -> 455.0 // +15 m baro reset step
                else -> 440.0
            }
            val dem = if (t == 0) 450.0 else 440.0
            RawAltitudeSample(
                timestampMs = 45_000_000L + t * 1_000L,
                rawAltitudeM = baro,
                referenceAltitudeM = dem,
                smoothedSpeedMps = 1.3,
                isStandstill = false,
                carriageMode = PhoneCarriageMode.WALKING_TRANSITION,
                baroResetStep = (t == 45)
            )
        }
        val smoothedEdge = ExtendedRtsAltitudeSlopeSmoother.smooth(edgeSamples)
        assertTrue(
            "Noisy tick-0 DEM, NaN baro dropout, and baro reset step must keep |slope| < 5% (max=${smoothedEdge.maxOf { abs(it.slopePercent) }}%)",
            smoothedEdge.all { it.slopePercent.isFinite() && abs(it.slopePercent) < 5.0 }
        )

        // 4. Delayed tick-1 reference arrival with +121.5 m QNH offset (-24.5 m baro vs +97.0 m ref,
        //    mirroring 2026-11-23_171814) plus transient pocket baro spike on flat DEM must NOT Huber-truncate
        //    the initial anchor or veto flat DEM.
        val delayedQnhSamples = (0 until 60).map { t ->
            val baro = if (t == 25) -16.5 else -24.5 // +8 m single-tick pocket spike on flat DEM
            val ref = if (t == 0) null else 97.0
            RawAltitudeSample(
                timestampMs = 46_000_000L + t * 1_000L,
                rawAltitudeM = baro,
                referenceAltitudeM = ref,
                smoothedSpeedMps = 1.25,
                isStandstill = false,
                carriageMode = PhoneCarriageMode.WALKING_TRANSITION
            )
        }
        val smoothedDelayedQnh = ExtendedRtsAltitudeSlopeSmoother.smooth(delayedQnhSamples)
        assertTrue(
            "Delayed +121.5 m QNH lock must anchor altitude near 97 m from tick 0 (was ${smoothedDelayedQnh[0].altitudeM})",
            abs(smoothedDelayedQnh[0].altitudeM - 97.0) <= 3.0
        )
        assertTrue(
            "Delayed +121.5 m QNH lock + pocket baro spike must keep |slope| < 3% (max=${smoothedDelayedQnh.maxOf { abs(it.slopePercent) }}%)",
            smoothedDelayedQnh.all { it.slopePercent.isFinite() && abs(it.slopePercent) < 3.0 }
        )
    }

    // REQ-FIL-048.3 / TST-FIL-048.3: Genuine sustained +12% hiking climb (1.2 m/s, 100 s) and
    // -10% cycling descent (12.0 m/s, 100 s) converge cleanly in ERTS for both baro-equipped and baro-free phones.
    @Test
    fun testGenuineHikingClimbAndCyclingDescent_baroAndBaroFree_tstFil048_3() {
        for (hasBaro in listOf(true, false)) {
            // 1. Sustained +12% hiking climb at 1.2 m/s (+14.4 m over 100 s / 120 m)
            val hikeSamples = (0 until 100).map { t ->
                val trueAlt = 500.0 + 0.144 * t
                RawAltitudeSample(
                    timestampMs = 50_000_000L + t * 1_000L,
                    rawAltitudeM = if (hasBaro) trueAlt + 30.0 else Double.NaN,
                    referenceAltitudeM = trueAlt,
                    smoothedSpeedMps = 1.2,
                    isStandstill = false,
                    carriageMode = PhoneCarriageMode.WALKING_TRANSITION
                )
            }
            val smoothedHike = ExtendedRtsAltitudeSlopeSmoother.smooth(hikeSamples)
            assertTrue(
                "hasBaro=$hasBaro: ERTS +12% hiking climb at 1.2 m/s must converge to +10..+14% (mid=${smoothedHike[50].slopePercent}%)",
                smoothedHike[50].slopePercent in 10.0..14.0
            )
            assertTrue(
                "hasBaro=$hasBaro: ERTS +12% hiking climb end slope must stay +10..+14% (end=${smoothedHike.last().slopePercent}%)",
                smoothedHike.last().slopePercent in 10.0..14.0
            )

            // 2. Sustained -10% cycling descent at 12.0 m/s (-120 m over 100 s)
            val descentSamples = (0 until 100).map { t ->
                val trueAlt = 1000.0 - 1.2 * t
                RawAltitudeSample(
                    timestampMs = 60_000_000L + t * 1_000L,
                    rawAltitudeM = if (hasBaro) trueAlt + 30.0 else Double.NaN,
                    referenceAltitudeM = trueAlt,
                    smoothedSpeedMps = 12.0,
                    isStandstill = false,
                    carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
                )
            }
            val smoothedDescent = ExtendedRtsAltitudeSlopeSmoother.smooth(descentSamples)
            assertTrue(
                "hasBaro=$hasBaro: ERTS -10% cycling descent at 12 m/s must converge to -12..-8% (mid=${smoothedDescent[50].slopePercent}%)",
                smoothedDescent[50].slopePercent in -12.0..-8.0
            )
        }
    }

    // REQ-FIL-048.2 / TST-FIL-048.2 (Stage 6 Bounce 1/5): Ref-before-Baro (1-tick & 5-tick delay, 108 m & 140 m QNH,
    // moving & standstill), both-missing-at-tick-0 (108 m QNH), and multi-tick baro NaN dropout epoch alignment.
    @Test
    fun testRefBeforeBaroMissingTick0QnhAndEpochPairedBaroDropout_tstFil048_2() {
        // 1. Ref-before-Baro across (delayTicks, qnhOffsetM, standstillAtArrival)
        val refBeforeBaroConfigs = listOf(
            Triple(1, 108.0, false),
            Triple(5, 108.0, false),
            Triple(1, 140.0, false),
            Triple(5, 140.0, false),
            Triple(5, 140.0, true)
        )
        for ((delayTicks, qnhOffsetM, standstillAtArrival) in refBeforeBaroConfigs) {
            val samples = (0 until 60).map { t ->
                val speed = if (standstillAtArrival && t < 10) 0.0 else 1.25
                RawAltitudeSample(
                    timestampMs = 70_000_000L + t * 1_000L,
                    rawAltitudeM = if (t < delayTicks) Double.NaN else 98.0 - qnhOffsetM,
                    referenceAltitudeM = 98.0,
                    smoothedSpeedMps = speed,
                    isStandstill = speed < 0.3,
                    carriageMode = PhoneCarriageMode.WALKING_TRANSITION
                )
            }
            val smoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(samples)
            val maxAbsSlope = smoothed.maxOf { abs(it.slopePercent) }
            val maxAltErr = smoothed.maxOf { abs(it.altitudeM - 98.0) }
            assertTrue(
                "Ref-before-Baro(delay=$delayTicks, qnh=$qnhOffsetM, stat=$standstillAtArrival): |slope| must stay < 1.0% (max=$maxAbsSlope%)",
                maxAbsSlope < 1.0
            )
            assertTrue(
                "Ref-before-Baro(delay=$delayTicks, qnh=$qnhOffsetM, stat=$standstillAtArrival): alt error must stay <= 0.5 m (max=$maxAltErr m)",
                maxAltErr <= 0.5
            )
        }

        // 2. Both rawAltitudeM and referenceAltitudeM missing at tick 0 (and ticks 0..2), 108 m QNH offset
        for (missingPrefix in listOf(1, 3)) {
            val samples = (0 until 60).map { t ->
                RawAltitudeSample(
                    timestampMs = 75_000_000L + t * 1_000L,
                    rawAltitudeM = if (t < missingPrefix) Double.NaN else -10.0,
                    referenceAltitudeM = if (t < missingPrefix) null else 98.0,
                    smoothedSpeedMps = 1.25,
                    isStandstill = false,
                    carriageMode = PhoneCarriageMode.WALKING_TRANSITION
                )
            }
            val smoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(samples)
            val maxAbsSlope = smoothed.maxOf { abs(it.slopePercent) }
            val maxAltErr = smoothed.maxOf { abs(it.altitudeM - 98.0) }
            assertTrue(
                "Both-missing(prefix=$missingPrefix, qnh=108 m): |slope| must stay < 1.0% (max=$maxAbsSlope%)",
                maxAbsSlope < 1.0
            )
            assertTrue(
                "Both-missing(prefix=$missingPrefix, qnh=108 m): alt error must stay <= 0.5 m (max=$maxAltErr m)",
                maxAltErr <= 0.5
            )
        }

        // 3. Multi-tick baro NaN dropout during a climb: epoch-paired lastRefBaroAltM must reset to NaN during
        //    dropout so post-dropout reference recovery never compares a stale pre-dropout baro against new DEM.
        val dropoutClimb = (0 until 80).map { t ->
            val trueAlt = 500.0 + 0.144 * t // +12% climb at 1.2 m/s
            val baro = if (t in 25..49) Double.NaN else trueAlt + 30.0
            RawAltitudeSample(
                timestampMs = 80_000_000L + t * 1_000L,
                rawAltitudeM = baro,
                referenceAltitudeM = trueAlt,
                smoothedSpeedMps = 1.2,
                isStandstill = false,
                carriageMode = PhoneCarriageMode.WALKING_TRANSITION
            )
        }
        val smoothedDropout = ExtendedRtsAltitudeSlopeSmoother.smooth(dropoutClimb)
        assertTrue(
            "Post-dropout recovery on genuine +12% climb must stay near true altitude (t=55 err=${abs(smoothedDropout[55].altitudeM - (500.0 + 0.144 * 55))})",
            abs(smoothedDropout[55].altitudeM - (500.0 + 0.144 * 55)) <= 2.0
        )
        assertTrue(
            "Post-dropout +12% climb slope must remain smooth and positive (t=60=${smoothedDropout[60].slopePercent}%)",
            smoothedDropout[60].slopePercent in 8.0..15.0
        )
    }

    private fun buildClosedLoopShopPause(
        pauseSec: Long,
        depressM: Double,
        reboundDurationSec: Int,
        mode: PhoneCarriageMode,
        standstillResumeTicks: Int = 0
    ): Pair<List<RawAltitudeSample>, Int> {
        val samples = mutableListOf<RawAltitudeSample>()
        var tMs = 100_000_000L
        for (i in 0 until 60) {
            if (i > 0) tMs += 1_000L
            val dem = 438.0 + 11.0 * i / 59.0
            samples.add(RawAltitudeSample(tMs, dem, dem, 5.0, false, mode))
        }
        val pauseIdx = samples.size
        tMs += pauseSec * 1_000L
        val denom = reboundDurationSec.coerceAtLeast(1)
        for (s in 0 until standstillResumeTicks) {
            if (s > 0) tMs += 1_000L
            val baroOffset = -depressM * (1.0 - s.toDouble() / denom).coerceAtLeast(0.0)
            samples.add(
                RawAltitudeSample(
                    timestampMs = tMs,
                    rawAltitudeM = 449.0 + baroOffset,
                    referenceAltitudeM = 449.0,
                    smoothedSpeedMps = 0.0,
                    isStandstill = true,
                    carriageMode = mode,
                    isPauseGap = (s == 0),
                    pauseDisplacementMeters = if (s == 0) 3.0 else null
                )
            )
        }
        for (i in 0 until 60) {
            if (i > 0 || standstillResumeTicks > 0) tMs += 1_000L
            val dem = 449.0 - 11.0 * i / 59.0
            val frac = ((i + standstillResumeTicks).toDouble() / denom).coerceIn(0.0, 1.0)
            val isFirstPostPause = (standstillResumeTicks == 0 && i == 0)
            samples.add(
                RawAltitudeSample(
                    timestampMs = tMs,
                    rawAltitudeM = dem - depressM * (1.0 - frac),
                    referenceAltitudeM = dem,
                    smoothedSpeedMps = 5.0,
                    isStandstill = false,
                    carriageMode = mode,
                    isPauseGap = isFirstPostPause,
                    pauseDisplacementMeters = if (isFirstPostPause) 3.0 else null
                )
            )
        }
        return samples to pauseIdx
    }

    private fun assertShopPauseContinuity(
        label: String,
        samples: List<RawAltitudeSample>,
        pauseIdx: Int
    ) {
        val smoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(samples)
        val jumpM = abs(smoothed[pauseIdx].altitudeM - smoothed[pauseIdx - 1].altitudeM)
        val fakeAsc = smoothed.last().ascentM - smoothed[pauseIdx - 1].ascentM
        val symDiff = abs(smoothed.last().ascentM - smoothed.last().descentM)
        assertTrue("$label cross-pause |Δh| must be <= 1.5 m (was $jumpM)", jumpM <= 1.5)
        assertEquals("$label downhill fake ascent must be 0.0 m", 0.0, fakeAsc, 1e-9)
        assertEquals("$label resume v_z must be 0.0", 0.0, smoothed[pauseIdx].verticalSpeedMps, 1e-12)
        assertTrue(
            "$label |asc - desc| must be <= 2.0 m (asc=${smoothed.last().ascentM}, desc=${smoothed.last().descentM})",
            symDiff <= 2.0
        )
    }

    // REQ-FIL-060.1/.2 / TST-FIL-060.1: 114905 (3 modes), sharp +6.5 m standstill resume, and 090621 98 s pause.
    @Test
    fun testShopPause114905And090621AndStandstill_TST_FIL_060_1() {
        val modes = listOf(
            PhoneCarriageMode.BIKE_FRONT_POCKET,
            PhoneCarriageMode.BIKE_JERSEY_BACK,
            PhoneCarriageMode.BIKE_HANDLEBAR
        )
        for (mode in modes) {
            val (samples, pauseIdx) = buildClosedLoopShopPause(49L, 8.5, 35, mode)
            assertShopPauseContinuity("[$mode] 114905", samples, pauseIdx)
        }
        val (standstillSamples, standstillIdx) = buildClosedLoopShopPause(
            pauseSec = 49L,
            depressM = 6.5,
            reboundDurationSec = 10,
            mode = PhoneCarriageMode.BIKE_FRONT_POCKET,
            standstillResumeTicks = 5
        )
        assertShopPauseContinuity("Standstill-resume", standstillSamples, standstillIdx)

        val (samples090621, idx090621) = buildClosedLoopShopPause(98L, 8.0, 30, PhoneCarriageMode.BIKE_FRONT_POCKET)
        assertShopPauseContinuity("090621", samples090621, idx090621)
    }

    // REQ-FIL-060.3 / TST-FIL-060.1: 4-pause closed-loop ride preserving sub-hysteresis (< 2.0 m) anchor carryover.
    @Test
    fun testFourPauseClosedLoopAnchorCarryover_TST_FIL_060_1() {
        val loopSamples = mutableListOf<RawAltitudeSample>()
        val pauseIndices = mutableListOf<Int>()
        var lt = 110_000_000L
        val waypoints = listOf(438.0, 441.5, 445.0, 449.0, 445.5, 442.0, 438.0)
        for (leg in 0 until waypoints.size - 1) {
            val isPauseLeg = leg in 1..4
            if (isPauseLeg) {
                lt += 45_000L
                pauseIndices.add(loopSamples.size)
            }
            val startH = waypoints[leg]
            val endH = waypoints[leg + 1]
            for (i in 0 until 20) {
                val isPauseStart = isPauseLeg && i == 0
                if (loopSamples.isNotEmpty() && !isPauseStart) lt += 1_000L
                val h = startH + (endH - startH) * i / 19.0
                loopSamples.add(
                    RawAltitudeSample(
                        timestampMs = lt,
                        rawAltitudeM = h,
                        referenceAltitudeM = h,
                        smoothedSpeedMps = 5.0,
                        isStandstill = false,
                        carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR,
                        isPauseGap = isPauseStart,
                        pauseDisplacementMeters = if (isPauseStart) 1.5 else null
                    )
                )
            }
        }
        val smoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(loopSamples)
        for (pIdx in pauseIndices) {
            assertEquals("Pause $pIdx asc delta", smoothed[pIdx - 1].ascentM, smoothed[pIdx].ascentM, 1e-9)
            assertEquals("Pause $pIdx desc delta", smoothed[pIdx - 1].descentM, smoothed[pIdx].descentM, 1e-9)
            assertEquals("Pause $pIdx v_z must be 0", 0.0, smoothed[pIdx].verticalSpeedMps, 1e-12)
        }
        val last = smoothed.last()
        assertTrue("4-pause loop ascent >= 9.0 m (was ${last.ascentM})", last.ascentM >= 9.0)
        assertTrue("4-pause loop descent >= 9.0 m (was ${last.descentM})", last.descentM >= 9.0)
        assertTrue("4-pause loop |asc - desc| <= 2.0 m", abs(last.ascentM - last.descentM) <= 2.0)
    }

    private fun buildTwoFlatSegments(
        baseTs: Long,
        pauseMs: Long,
        preAlt: Double,
        postBaro: Double,
        postDem: Double,
        pauseDispM: Double
    ): Pair<List<RawAltitudeSample>, Int> {
        val list = mutableListOf<RawAltitudeSample>()
        var tMs = baseTs
        for (i in 0 until 30) {
            if (i > 0) tMs += 1_000L
            list.add(RawAltitudeSample(tMs, preAlt, preAlt, 5.0, false, PhoneCarriageMode.BIKE_HANDLEBAR))
        }
        val pauseIdx = list.size
        tMs += pauseMs
        for (i in 0 until 30) {
            if (i > 0) tMs += 1_000L
            list.add(
                RawAltitudeSample(
                    timestampMs = tMs,
                    rawAltitudeM = postBaro,
                    referenceAltitudeM = postDem,
                    smoothedSpeedMps = 5.0,
                    isStandstill = false,
                    carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR,
                    isPauseGap = (i == 0),
                    pauseDisplacementMeters = if (i == 0) pauseDispM else null
                )
            )
        }
        return list to pauseIdx
    }

    // REQ-FIL-060.1/.3 / TST-FIL-060.2: Ski-lift (+100 m) and 500 m horizontal transport re-anchoring.
    @Test
    fun testRelocatedPauseSkiLiftAndHorizontalTransport_TST_FIL_060_2() {
        val (skiSamples, skiIdx) = buildTwoFlatSegments(120_000_000L, 300_000L, 400.0, 500.0, 500.0, 800.0)
        val smoothedSki = ExtendedRtsAltitudeSlopeSmoother.smooth(skiSamples)
        assertTrue("Ski-lift re-anchor near 500 m", abs(smoothedSki[skiIdx].altitudeM - 500.0) <= 3.0)
        assertEquals("Ski-lift 0.0 m ascent", 0.0, smoothedSki.last().ascentM, 1e-6)
        assertEquals("Ski-lift 0.0 m descent", 0.0, smoothedSki.last().descentM, 1e-6)
        val skiMaxSlope = smoothedSki.subList(skiIdx, smoothedSki.size).maxOf { abs(it.slopePercent) }
        assertTrue("Ski-lift flat |slope| <= 2%", skiMaxSlope <= 2.0)

        val (transSamples, transIdx) = buildTwoFlatSegments(130_000_000L, 120_000L, 400.0, 408.0, 400.0, 500.0)
        val smoothedTrans = ExtendedRtsAltitudeSlopeSmoother.smooth(transSamples)
        assertTrue("500 m transport stays near 400 m", abs(smoothedTrans[transIdx].altitudeM - 400.0) <= 2.5)
        assertEquals("500 m transport 0.0 m ascent", 0.0, smoothedTrans.last().ascentM, 1e-6)
        assertEquals("500 m transport 0.0 m descent", 0.0, smoothedTrans.last().descentM, 1e-6)
        val transMaxSlope = smoothedTrans.subList(transIdx, smoothedTrans.size).maxOf { abs(it.slopePercent) }
        assertTrue("500 m transport flat |slope| <= 2%", transMaxSlope <= 2.0)
    }

    // REQ-FIL-060.1 / TST-FIL-060.2: Stale > 10 s prior DEM outage, delayed post-pause DEM, and Ref-before-Baro.
    @Test
    fun testStalePriorDemOutageAndDelayedSensors_TST_FIL_060_2() {
        val outageSamples = mutableListOf<RawAltitudeSample>()
        var tMs = 140_000_000L
        for (i in 0 until 60) {
            if (i > 0) tMs += 1_000L
            val trueAlt = 430.0 + 20.0 * i / 59.0
            val dem = if (i <= 25) trueAlt else null
            outageSamples.add(RawAltitudeSample(tMs, trueAlt, dem, 5.0, false, PhoneCarriageMode.BIKE_FRONT_POCKET))
        }
        val outagePauseIdx = outageSamples.size
        tMs += 60_000L
        for (i in 0 until 45) {
            if (i > 0) tMs += 1_000L
            val dem = 450.0 - 10.0 * i / 44.0
            val baro = dem - 7.0 * (1.0 - (i / 25.0).coerceIn(0.0, 1.0))
            outageSamples.add(
                RawAltitudeSample(
                    tMs, baro, dem, 5.0, false, PhoneCarriageMode.BIKE_FRONT_POCKET,
                    isPauseGap = (i == 0), pauseDisplacementMeters = if (i == 0) 2.0 else null
                )
            )
        }
        val smoothedOutage = ExtendedRtsAltitudeSlopeSmoother.smooth(outageSamples)
        val outageJump = abs(smoothedOutage[outagePauseIdx].altitudeM - smoothedOutage[outagePauseIdx - 1].altitudeM)
        assertTrue("Stale >10 s DEM outage must not veto summit pause (jump=$outageJump)", outageJump <= 1.5)
        assertEquals(0.0, smoothedOutage.last().ascentM - smoothedOutage[outagePauseIdx - 1].ascentM, 1e-9)

        val (delayedBase, delayedIdx) = buildTwoFlatSegments(150_000_000L, 45_000L, 449.0, 442.0, 449.0, 4.0)
        val delayedSamples = delayedBase.mapIndexed { idx, s ->
            if (idx in delayedIdx until delayedIdx + 15) s.copy(referenceAltitudeM = null) else s
        }
        val smoothedDelayed = ExtendedRtsAltitudeSlopeSmoother.smooth(delayedSamples)
        val delayedJump = abs(smoothedDelayed[delayedIdx].altitudeM - smoothedDelayed[delayedIdx - 1].altitudeM)
        assertTrue("Delayed post-pause DEM jump <= 1.5 m (was $delayedJump)", delayedJump <= 1.5)

        val (rbbBase, rbbIdx) = buildTwoFlatSegments(160_000_000L, 60_000L, 449.0, 474.0, 449.0, 2.0)
        val rbbSamples = rbbBase.mapIndexed { idx, s ->
            if (idx in rbbIdx until rbbIdx + 3) s.copy(rawAltitudeM = Double.NaN) else s
        }
        val smoothedRbb = ExtendedRtsAltitudeSlopeSmoother.smooth(rbbSamples)
        val rbbJump = abs(smoothedRbb[rbbIdx].altitudeM - smoothedRbb[rbbIdx - 1].altitudeM)
        assertTrue("Ref-before-Baro after pause jump <= 1.5 m (was $rbbJump)", rbbJump <= 1.5)
    }

    // REQ-FIL-060.2 / TST-FIL-060.3: 180 s window immunity against late-ride weather drift + early urban DEM plateaus.
    @Test
    fun testLateRideWeatherDriftAndUrbanDemPlateau_TST_FIL_060_3() {
        val baseTs = 170_000_000L
        val preSeg = (0 until 30).map { i ->
            RawAltitudeSample(baseTs + i * 1_000L, 450.0, 450.0, 5.0, false, PhoneCarriageMode.BIKE_HANDLEBAR)
        }
        val resumeTs = baseTs + 90_000L
        val resumedSeg = (0 until 2450).map { t ->
            val dem = if (t in 15..55) 462.0 else 450.0
            val drift = when {
                t in 1200..2400 -> 6.0 * (t - 1200) / 1200.0
                t > 2400 -> 6.0
                else -> 0.0
            }
            RawAltitudeSample(
                timestampMs = resumeTs + t * 1_000L,
                rawAltitudeM = 450.0 + drift,
                referenceAltitudeM = dem,
                smoothedSpeedMps = 5.0,
                isStandstill = false,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR,
                isPauseGap = (t == 0),
                pauseDisplacementMeters = if (t == 0) 2.0 else null
            )
        }
        val driftSpan = ExtendedRtsAltitudeSlopeSmoother.computePostPauseBaroBiasDriftM(resumedSeg)
        assertEquals("Late-ride weather drift + urban DEM cliff must yield 0.0 m bias drift", 0.0, driftSpan, 1e-9)

        val smoothedBike = ExtendedRtsAltitudeSlopeSmoother.smooth(preSeg + resumedSeg)
        val plateauSlice = smoothedBike.subList(45, 95)
        val plateauMaxSlope = plateauSlice.maxOf { abs(it.slopePercent) }
        val plateauAltSpan = plateauSlice.maxOf { it.altitudeM } - plateauSlice.minOf { it.altitudeM }
        assertTrue("Cycling +12 m DEM plateau slope < 5% (was $plateauMaxSlope%)", plateauMaxSlope < 5.0)
        assertTrue("Cycling +12 m DEM plateau alt span < 2 m (was $plateauAltSpan m)", plateauAltSpan < 2.0)

        val walkAll = (preSeg + resumedSeg).map {
            it.copy(smoothedSpeedMps = 1.2, carriageMode = PhoneCarriageMode.WALKING_TRANSITION)
        }
        val walkSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(walkAll)
        val walkMaxSlope = walkSmoothed.subList(30, 150).maxOf { abs(it.slopePercent) }
        assertTrue("Walking +12 m DEM plateau early window slope < 5% (was $walkMaxSlope%)", walkMaxSlope < 5.0)
    }

    // REQ-FIL-060.2 / TST-FIL-060.3: Unpaired & paired resets, 1-2 tick spikes, real climb, and single-segment parity.
    @Test
    fun testUnpairedResetSpikesRealClimbAndSingleSegmentParity_TST_FIL_060_3() {
        val baseTs = 175_000_000L
        val unpairedReset = (0 until 30).map { t ->
            RawAltitudeSample(
                timestampMs = baseTs + t * 1_000L,
                rawAltitudeM = if (t < 10) 450.0 else 470.2,
                referenceAltitudeM = if (t == 10) null else 450.0,
                smoothedSpeedMps = 5.0,
                isStandstill = false,
                baroResetStep = (t == 10)
            )
        }
        assertEquals(0.0, ExtendedRtsAltitudeSlopeSmoother.computePostPauseBaroBiasDriftM(unpairedReset), 1e-9)

        val pairedReset = (0 until 30).map { t ->
            RawAltitudeSample(baseTs + t * 1_000L, if (t < 10) 450.0 else 470.2, 450.0, 5.0, false)
        }
        val directSteps = ExtendedRtsAltitudeSlopeSmoother.detectDirectBaroResetSteps(pairedReset)
        assertTrue("detectDirectBaroResetSteps must detect +20.2 m step at 10", directSteps.contains(10))
        val pairedDrift = ExtendedRtsAltitudeSlopeSmoother.computePostPauseBaroBiasDriftM(pairedReset, directSteps)
        assertEquals(0.0, pairedDrift, 1e-9)

        val spikeSeg = (0 until 25).map { t ->
            RawAltitudeSample(baseTs + t * 1_000L, 450.0 + if (t in 10..11) 8.0 else 0.0, 450.0, 5.0, false)
        }
        assertEquals(0.0, ExtendedRtsAltitudeSlopeSmoother.computePostPauseBaroBiasDriftM(spikeSeg), 1e-9)

        val preFlat = (0 until 20).map { i ->
            RawAltitudeSample(baseTs + i * 1_000L, 450.0, 450.0, 5.0, false, PhoneCarriageMode.BIKE_HANDLEBAR)
        }
        val climbSeg = (0 until 60).map { t ->
            val alt = 450.0 + 20.0 * t / 59.0
            RawAltitudeSample(
                baseTs + 80_000L + t * 1_000L, alt, alt, 5.0, false, PhoneCarriageMode.BIKE_HANDLEBAR,
                isPauseGap = (t == 0), pauseDisplacementMeters = if (t == 0) 1.0 else null
            )
        }
        assertEquals(0.0, ExtendedRtsAltitudeSlopeSmoother.computePostPauseBaroBiasDriftM(climbSeg), 1e-9)
        val climbAsc = ExtendedRtsAltitudeSlopeSmoother.smooth(preFlat + climbSeg).last().ascentM
        assertTrue("Real +20 m post-pause climb ascent >= 17 m (was $climbAsc)", climbAsc >= 17.0)

        val singleBase = (0 until 60).map { t ->
            val alt = 500.0 + 15.0 * t / 59.0
            RawAltitudeSample(baseTs + t * 1_000L, alt + 4.0, alt, 5.0, false, PhoneCarriageMode.BIKE_FRONT_POCKET)
        }
        val singleWithDisp = singleBase.mapIndexed { idx, s ->
            if (idx == 0) s.copy(pauseDisplacementMeters = 0.0) else s
        }
        val outBase = ExtendedRtsAltitudeSlopeSmoother.smooth(singleBase)
        assertEquals(outBase, ExtendedRtsAltitudeSlopeSmoother.smooth(singleWithDisp))
    }

    // REQ-FIL-061.3 / TST-FIL-061.2: BIKE_JERSEY_BACK aligned baro profile (ertsBaroVarianceM2 = 1.5)
    // suppresses 1.5-3.5 m/s clothing baro pumping on a flat ride without elevation/ascent regression.
    @Test
    fun testBikeJerseyBackClothingBaroPumping_smoothsCleanlyWithoutElevationRegression_tstFil061_2() {
        val baseTs = 180_000_000L
        val samples = (0 until 120).map { t ->
            val pumpNoise = 2.4 * kotlin.math.sin(kotlin.math.PI * t) + 0.8 * kotlin.math.cos(0.7 * t)
            RawAltitudeSample(
                timestampMs = baseTs + t * 1_000L,
                rawAltitudeM = 445.0 + pumpNoise,
                referenceAltitudeM = 445.0,
                smoothedSpeedMps = 6.0,
                isStandstill = false,
                carriageMode = PhoneCarriageMode.BIKE_JERSEY_BACK
            )
        }
        val smoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(samples)
        val maxAltErr = smoothed.maxOf { abs(it.altitudeM - 445.0) }
        val totalAscent = smoothed.last().ascentM
        assertTrue(
            "BIKE_JERSEY_BACK clothing pumping max altitude error <= 2.5 m (was $maxAltErr m)",
            maxAltErr <= 2.5
        )
        assertTrue(
            "BIKE_JERSEY_BACK clothing pumping flat ride ascent <= 2.0 m (was $totalAscent m)",
            totalAscent <= 2.0
        )
    }

    // REQ-FIL-076.1 / TST-FIL-076.1: Replay 2026-12-08_060525 cold-start coarse GPS + 331 s pause -> zero cliff.
    @Test
    @Tst("TST-FIL-076.1")
    fun coldStartCoarseGpsBeforePause_propagatesConvergedBaroBiasBackwardWithoutCliff_tstFil076_1() {
        val baseTs = 200_000_000L
        val samples = mutableListOf<RawAltitudeSample>()
        // Segment 0: 10 s cold-start at home (flat baro ~259.2 m ISA, coarse GPS acc=18..23 m biased +10 m to 444.4 m)
        for (i in 0 until 10) {
            samples += RawAltitudeSample(
                timestampMs = baseTs + i * 1_000L,
                rawAltitudeM = 259.2 + (i % 2) * 0.05,
                referenceAltitudeM = 444.4,
                smoothedSpeedMps = 4.0,
                isStandstill = false,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR,
                referenceIsGps = true,
                referenceAccuracyMeters = 18.0 + (i % 6)
            )
        }
        // 331 s pause gap -> Segment 1: 173 s return leg with converged DEM 434.2 m & flat baro ~259.1 m ISA
        val seg1StartTs = baseTs + 9_000L + 331_000L
        for (i in 0 until 173) {
            val isFirst = i == 0
            samples += RawAltitudeSample(
                timestampMs = seg1StartTs + i * 1_000L,
                rawAltitudeM = 259.1 + (i % 3) * 0.05,
                referenceAltitudeM = 434.2,
                smoothedSpeedMps = if (i < 168) 5.5 else 0.0,
                isStandstill = i >= 168,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR,
                isPauseGap = isFirst,
                pauseDisplacementMeters = if (isFirst) 12.0 else null,
                referenceIsGps = false,
                referenceAccuracyMeters = 4.5
            )
        }
        val smoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(samples)
        val startAlt = smoothed.first().altitudeM
        val prePauseAlt = smoothed[9].altitudeM
        val postPauseAlt = smoothed[10].altitudeM
        val finishAlt = smoothed.last().altitudeM
        assertTrue(
            "Pre-pause startup ($startAlt m) must align <= 2.0 m with finish ($finishAlt m)",
            abs(startAlt - finishAlt) <= 2.0
        )
        assertTrue(
            "Cross-pause cliff |${postPauseAlt - prePauseAlt}| must be <= 2.0 m (was $prePauseAlt -> $postPauseAlt m)",
            abs(postPauseAlt - prePauseAlt) <= 2.0
        )
        assertEquals("Resume verticalSpeedMps must remain 0.0", 0.0, smoothed[10].verticalSpeedMps, 1e-12)
        assertTrue("Flat ride ascent must remain <= 2.0 m (was ${smoothed.last().ascentM})", smoothed.last().ascentM <= 2.0)
    }

    // REQ-FIL-076.1 / TST-FIL-076.1: Standstill-ending Segment 0 defeats P_b collapse via max(P_h, P_b).
    @Test
    @Tst("TST-FIL-076.1")
    fun standstillEndingColdStartSegment_usesMaxPhPbDatumVarianceWithoutCliff_tstFil076_1() {
        val baseTs = 210_000_000L
        val samples = mutableListOf<RawAltitudeSample>()
        // Segment 0: 10 s cold-start ending in 6 s of standstill (hVec=[0,0,1] crushes P_b, while P_h stays ~100 m^2)
        for (i in 0 until 10) {
            val stopped = i >= 4
            samples += RawAltitudeSample(
                timestampMs = baseTs + i * 1_000L,
                rawAltitudeM = 259.2,
                referenceAltitudeM = 444.4,
                smoothedSpeedMps = if (stopped) 0.0 else 2.5,
                isStandstill = stopped,
                carriageMode = if (stopped) PhoneCarriageMode.STATIONARY else PhoneCarriageMode.BIKE_HANDLEBAR,
                referenceIsGps = true,
                referenceAccuracyMeters = 22.0
            )
        }
        val seg1StartTs = baseTs + 9_000L + 331_000L
        for (i in 0 until 120) {
            samples += RawAltitudeSample(
                timestampMs = seg1StartTs + i * 1_000L,
                rawAltitudeM = 259.2,
                referenceAltitudeM = 434.2,
                smoothedSpeedMps = 5.5,
                isStandstill = false,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR,
                isPauseGap = i == 0,
                pauseDisplacementMeters = if (i == 0) 8.0 else null,
                referenceIsGps = false,
                referenceAccuracyMeters = 5.0
            )
        }
        val smoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(samples)
        val cliffM = abs(smoothed[10].altitudeM - smoothed[9].altitudeM)
        val startFinishDiffM = abs(smoothed.first().altitudeM - smoothed.last().altitudeM)
        assertTrue(
            "Standstill-ending Segment 0 must use max(P_h, P_b) to eliminate cliff <= 1.0 m (was $cliffM m)",
            cliffM <= 1.0
        )
        assertTrue(
            "Start (${smoothed.first().altitudeM}) vs finish (${smoothed.last().altitudeM}) must agree <= 1.0 m",
            startFinishDiffM <= 1.0
        )
    }

    // REQ-FIL-076.1 / TST-FIL-076.1: Unanchored baro start, trailing n==1 segment, and isSameLocationPause guard.
    @Test
    @Tst("TST-FIL-076.1")
    fun unanchoredBaroStartAndSingleSamplePause_propagateDatumSafelyWithoutDoubleCounting_tstFil076_1() {
        val baseTs = 220_000_000L
        val samples = mutableListOf<RawAltitudeSample>()
        // Seg 0: 10 s unanchored baro-only startup (no DEM/GPS ref yet, raw ISA 259.2 m)
        for (i in 0 until 10) {
            samples += RawAltitudeSample(
                timestampMs = baseTs + i * 1_000L,
                rawAltitudeM = 259.2,
                referenceAltitudeM = null,
                smoothedSpeedMps = 4.0,
                isStandstill = false,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }
        // 180 s pause -> Seg 1: 80 s converged DEM 434.2 m + baro 259.2 m
        val seg1Start = baseTs + 9_000L + 180_000L
        for (i in 0 until 80) {
            samples += RawAltitudeSample(
                timestampMs = seg1Start + i * 1_000L,
                rawAltitudeM = 259.2,
                referenceAltitudeM = 434.2,
                smoothedSpeedMps = 5.0,
                isStandstill = false,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR,
                isPauseGap = i == 0
            )
        }
        // 20 s pause -> Seg 2: trailing 1-sample segment (n == 1 metadata must stay finite & preserve ascent/descent)
        samples += RawAltitudeSample(
            timestampMs = seg1Start + 79_000L + 20_000L,
            rawAltitudeM = 259.2,
            referenceAltitudeM = 434.2,
            smoothedSpeedMps = 0.0,
            isStandstill = true,
            isPauseGap = true
        )
        val smoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(samples)
        assertEquals(samples.size, smoothed.size)
        assertTrue(
            "Unanchored baro Seg 0 must inherit converged post-pause datum ~434.2 m (was ${smoothed[0].altitudeM})",
            abs(smoothed[0].altitudeM - 434.2) <= 1.5
        )
        assertEquals(434.2, smoothed.last().altitudeM, 1.0)
        assertEquals(smoothed[smoothed.lastIndex - 1].ascentM, smoothed.last().ascentM, 1e-9)
    }

    // REQ-FIL-076.1 / TST-FIL-076.1: Baro-only n==1 Segment 0 must emit finite biasM=0.0 and couple backward across pause.
    @Test
    @Tst("TST-FIL-076.1")
    fun singleSampleBaroOnlySegment0BeforePause_propagatesConvergedDatumBackward_tstFil076_1() {
        val baseTs = 225_000_000L
        val samples = mutableListOf<RawAltitudeSample>()
        // Seg 0: single baro-only sample (n == 1, no reference, inheritedBaroBias = NaN -> raw ISA 259.2 m)
        samples += RawAltitudeSample(
            timestampMs = baseTs,
            rawAltitudeM = 259.2,
            referenceAltitudeM = null,
            smoothedSpeedMps = 0.0,
            isStandstill = true,
            carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
        )
        // 331 s pause -> Seg 1: converged 434.2 m DEM datum with same raw ISA pressure (true b_baro = -175.0 m)
        val seg1Start = baseTs + 331_000L
        for (i in 0 until 80) {
            samples += RawAltitudeSample(
                timestampMs = seg1Start + i * 1_000L,
                rawAltitudeM = 259.2,
                referenceAltitudeM = 434.2,
                referenceIsGps = false,
                smoothedSpeedMps = 5.0,
                isStandstill = false,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR,
                isPauseGap = i == 0
            )
        }
        val smoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(samples)
        assertEquals(samples.size, smoothed.size)
        assertTrue(
            "Baro-only n==1 Seg 0 must inherit converged 434.2 m datum backward (was ${smoothed[0].altitudeM})",
            abs(smoothed[0].altitudeM - 434.2) <= 1.5
        )
        assertEquals(0.0, smoothed[1].verticalSpeedMps, 1e-9)
        assertEquals(434.2, smoothed[1].altitudeM, 1.5)
    }

    // REQ-FIL-076.1 / TST-FIL-076.1: Multi-pause 610 s +12 m weather front & same-location shop rebound remain preserved.
    @Test
    @Tst("TST-FIL-076.1")
    fun multiPauseWeatherFrontAndShopRebound_remainPreservedUnderCrossPauseBiasCoupling_tstFil076_1() {
        val baseTs = 230_000_000L
        val weatherSamples = mutableListOf<RawAltitudeSample>()
        for (i in 0 until 60) {
            weatherSamples += RawAltitudeSample(baseTs + i * 1_000L, 510.0, 510.0, 5.0, false)
        }
        val postWeatherTs = baseTs + 59_000L + 610_000L
        for (i in 0 until 40) {
            weatherSamples += RawAltitudeSample(postWeatherTs + i * 1_000L, 522.0, 510.0, 5.0, false, isPauseGap = i == 0)
        }
        val weatherSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(weatherSamples)
        assertTrue(
            "Pre-pause well-anchored 510 m must resist 610 s +12 m weather front (was ${weatherSmoothed[59].altitudeM})",
            abs(weatherSmoothed[59].altitudeM - 510.0) <= 1.5
        )
        assertTrue(
            "Post-pause well-anchored 510 m must stay near 510 m (was ${weatherSmoothed[60].altitudeM})",
            abs(weatherSmoothed[60].altitudeM - 510.0) <= 1.5
        )
        val (shopSamples, shopPauseIdx) = buildClosedLoopShopPause(49L, 8.5, 35, PhoneCarriageMode.BIKE_HANDLEBAR)
        assertShopPauseContinuity("[ATT-10321 regression] shop-pause", shopSamples, shopPauseIdx)
    }

    // REQ-FIL-077.2 / TST-FIL-077.2: 70 s Baro-before-Ref startup with 35 s leading standstill (+255 m ISA offset)
    // must protect p[2][2]/p[0][0] from premature collapse, converge cleanly at first GPS ref, and emit zero +/-35% spikes.
    @Test
    @Tst("TST-FIL-077.2")
    fun unanchoredBaroBeforeRefWithLeadingStandstill_convergesImmediatelyWithout35PctSlopeSpikes_tstFil077_2() {
        val baseTs = 240_000_000L
        val trueAlt = 491.0
        val isaBaroAlt = 235.3 // +255.7 m ISA offset (exact 2026-12-07_173436 startup signature)
        val samples = mutableListOf<RawAltitudeSample>()
        for (t in 0 until 220) {
            val isStand = t in 5..39
            val speed = if (isStand) 0.0 else 2.5
            val ref = if (t >= 71) trueAlt else null
            samples += RawAltitudeSample(
                timestampMs = baseTs + t * 1_000L,
                rawAltitudeM = isaBaroAlt,
                referenceAltitudeM = ref,
                smoothedSpeedMps = speed,
                isStandstill = isStand,
                carriageMode = if (isStand) PhoneCarriageMode.STATIONARY else PhoneCarriageMode.RUN_WAIST_HIP,
                referenceIsGps = ref != null,
                referenceAccuracyMeters = if (ref != null) 14.0 else null
            )
        }
        val smoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(samples)
        assertEquals(samples.size, smoothed.size)
        val maxAbsSlope = smoothed.maxOf { abs(it.slopePercent) }
        assertTrue(
            "Baro-before-Ref + leading standstill must stay well below 18% (zero +/-35% clamp spikes, max=$maxAbsSlope%)",
            maxAbsSlope < 18.0
        )
        val maxAltErr = smoothed.maxOf { abs(it.altitudeM - trueAlt) }
        assertTrue(
            "All epochs must converge near true 491 m datum without 17-min ramp (maxErr=$maxAltErr m)",
            maxAltErr < 5.0
        )
        assertTrue(
            "Flat-terrain ascent must remain < 5.0 m (was ${smoothed.last().ascentM} m)",
            smoothed.last().ascentM < 5.0
        )
    }

    // REQ-FIL-077.2 / TST-FIL-077.2: Tick-0 rawAltitudeM=NaN followed by unanchored standstill finite baro must NOT
    // consume hasSeenBarometer, preserving isInitialBaroLock on first applied baro tick + resetting jitter on lock/NaN
    // + overflow-safe O(N) nearStandstillTransition sweep near Long.MAX_VALUE.
    @Test
    @Tst("TST-FIL-077.2")
    fun tick0NaNFollowedByUnanchoredStandstillBaro_preservesInitialBaroLockAndResetsJitterTracker_tstFil077_2() {
        val baseTs = Long.MAX_VALUE - 200_000L // Overflow-safe near Long.MAX_VALUE (TST-FIL-045.3 parity)
        val trueAlt = 491.0
        val isaBaro = 236.0 // -255 m QNH offset
        val samples = mutableListOf<RawAltitudeSample>()
        for (t in 0 until 120) {
            val isStand = t in 1..15
            val rawBaro = when {
                t == 0 -> Double.NaN // Tick 0 missing baro -> x[2] NOT pre-seeded at init
                t in 40..44 -> Double.NaN // Multi-tick baro NaN dropout -> jitter tracker reset
                else -> isaBaro
            }
            val ref = if (t >= 25) trueAlt else null
            samples += RawAltitudeSample(
                timestampMs = baseTs + t * 1_000L,
                rawAltitudeM = rawBaro,
                referenceAltitudeM = ref,
                smoothedSpeedMps = if (isStand) 0.0 else 2.5,
                isStandstill = isStand,
                carriageMode = if (isStand) PhoneCarriageMode.STATIONARY else PhoneCarriageMode.RUN_WAIST_HIP,
                referenceIsGps = ref != null,
                referenceAccuracyMeters = if (ref != null) 10.0 else null
            )
        }
        val smoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(samples)
        assertEquals(samples.size, smoothed.size)
        assertTrue("All smoothed altitudes must be finite", smoothed.all { it.altitudeM.isFinite() && it.slopePercent.isFinite() })
        val maxAbsSlope = smoothed.maxOf { abs(it.slopePercent) }
        assertTrue(
            "Preserved isInitialBaroLock must absorb -255 m QNH without Huber truncation or -35% spike (max=$maxAbsSlope%)",
            maxAbsSlope < 15.0
        )
        assertTrue(
            "Final altitude must lock onto true 491 m datum (was ${smoothed.last().altitudeM} m)",
            abs(smoothed.last().altitudeM - trueAlt) < 3.0
        )
    }

    // REQ-FIL-077.2 / TST-FIL-077.2: +/-15 m pocket-extraction bursts around STATIONARY <-> RUN_WAIST_HIP & cyclic
    // stride jitter must be damped while monotonic +8% / +12% climbs remain completely unattenuated.
    @Test
    @Tst("TST-FIL-077.2")
    fun pocketExtractionBaroBurstAroundStandstillAndCyclicJitter_suppressesSpikesWhilePreservingClimbs_tstFil077_2() {
        val baseTs = 250_000_000L
        // Part A: Flat run with standstill at t=40..55, +/-15 m pocket-extraction burst within +/-5 s of standstill,
        // and +/-1.5 m cyclic sign-reversing stride jitter at t=80..110.
        val flatSamples = mutableListOf<RawAltitudeSample>()
        for (t in 0 until 130) {
            val isStand = t in 40..55
            val burst = when (t) {
                37, 38 -> 15.0
                39 -> -12.0
                56, 57 -> -15.0
                58 -> 12.0
                else -> 0.0
            }
            val jitter = if (t in 80..110) (if (t % 2 == 0) 1.5 else -1.5) else 0.0
            flatSamples += RawAltitudeSample(
                timestampMs = baseTs + t * 1_000L,
                rawAltitudeM = 450.0 + burst + jitter,
                referenceAltitudeM = 450.0,
                smoothedSpeedMps = if (isStand) 0.0 else 2.5,
                isStandstill = isStand,
                carriageMode = if (isStand) PhoneCarriageMode.STATIONARY else PhoneCarriageMode.RUN_WAIST_HIP
            )
        }
        val flatSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(flatSamples)
        val maxFlatSlope = flatSmoothed.maxOf { abs(it.slopePercent) }
        assertTrue(
            "Pocket-extraction bursts & cyclic jitter must stay damped below 15% (max=$maxFlatSlope%)",
            maxFlatSlope < 15.0
        )
        assertTrue(
            "Flat run with extraction bursts & cyclic jitter must avoid phantom climb (ascent=${flatSmoothed.last().ascentM} m)",
            flatSmoothed.last().ascentM < 8.0
        )

        // Part B: Monotonic +8% climb (60 s at 4 m/s -> +19.2 m) followed by +12% climb (60 s at 3 m/s -> +21.6 m)
        val climbSamples = mutableListOf<RawAltitudeSample>()
        var alt = 400.0
        for (t in 0 until 120) {
            val speed = if (t < 60) 4.0 else 3.0
            val grade = if (t < 60) 0.08 else 0.12
            if (t > 0) alt += speed * grade
            climbSamples += RawAltitudeSample(
                timestampMs = baseTs + 500_000L + t * 1_000L,
                rawAltitudeM = alt,
                referenceAltitudeM = alt,
                smoothedSpeedMps = speed,
                isStandstill = false,
                carriageMode = PhoneCarriageMode.RUN_WAIST_HIP
            )
        }
        val climbSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(climbSamples)
        val trueGain = alt - 400.0
        assertTrue(
            "Monotonic +8%/+12% climb ascent (${climbSmoothed.last().ascentM} m) must track true gain ($trueGain m) unattenuated",
            abs(climbSmoothed.last().ascentM - trueGain) < 3.0
        )
        assertTrue(
            "Mid +8% slope must stay accurate (was ${climbSmoothed[35].slopePercent}%)",
            climbSmoothed[35].slopePercent in 6.5..9.5
        )
        assertTrue(
            "Mid +12% slope must stay accurate (was ${climbSmoothed[95].slopePercent}%)",
            climbSmoothed[95].slopePercent in 10.0..14.0
        )
    }

    // REQ-FIL-093.1 / TST-FIL-093.1: DEM-only post-pause thermal equilibration & bidirectional same-location RTS
    // across 2- and 3-segment GPS-referenced pauses (with multi-pause variance propagation & non-finite guards).
    @Tst("TST-FIL-093.1")
    @Test
    fun gpsReferencedPostPauseClimb_doesNotActivateThermalEquilibrationAndCouplesDatumBidirectionally_tstFil093_1() {
        val baseTs = 1_766_034_588_000L
        // Part A: Lagging GPS across a +4.5 m climb must return 0.0 m from computePostPauseBaroBiasDriftM()
        val gpsClimbSamples = (0 until 55).map { t ->
            val baro = 497.0 + 4.5 * (t / 54.0)
            val laggingGps = if (t < 35) 438.5 else 438.5 + 4.0 * ((t - 35) / 19.0)
            RawAltitudeSample(
                timestampMs = baseTs + t * 1_000L,
                rawAltitudeM = baro,
                referenceAltitudeM = laggingGps,
                smoothedSpeedMps = 4.5,
                isStandstill = false,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR,
                referenceIsGps = true,
                referenceAccuracyMeters = 6.0
            )
        }
        assertEquals(
            "GPS-referenced post-pause climb must yield 0.0 m thermal drift",
            0.0,
            ExtendedRtsAltitudeSlopeSmoother.computePostPauseBaroBiasDriftM(gpsClimbSamples),
            1e-9
        )
        // Control: identical profile with non-GPS DEM reference still detects drift (> 2.0 m)
        val demControl = gpsClimbSamples.map { it.copy(referenceIsGps = false) }
        assertTrue(
            "DEM-referenced post-pause drift must still exceed 2.0 m activation threshold",
            ExtendedRtsAltitudeSlopeSmoother.computePostPauseBaroBiasDriftM(demControl) >
                ExtendedRtsAltitudeSlopeSmoother.POST_PAUSE_DRIFT_ACTIVATION_M
        )

        // Part B: 2-segment closed loop with -5.2 m outbound-vs-return GPS datum swing & +4.2 m post-pause climb
        val twoSeg = mutableListOf<RawAltitudeSample>()
        for (t in 0 until 150) {
            val trueAlt = 440.0 + 2.0 * (t / 149.0)
            twoSeg.add(
                RawAltitudeSample(
                    timestampMs = baseTs + t * 1_000L,
                    rawAltitudeM = trueAlt + 58.0,
                    referenceAltitudeM = trueAlt + 1.0, // outbound GPS +1.0 m high
                    smoothedSpeedMps = 5.5,
                    isStandstill = false,
                    carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR,
                    referenceIsGps = true,
                    referenceAccuracyMeters = 5.5
                )
            )
        }
        val pauseIdx = twoSeg.size
        val seg2StartTs = baseTs + (150 + 277) * 1_000L
        for (t in 0 until 180) {
            // 5 s departure roll-out, then +4.2 m climb over 50 s, 15 s crest plateau, then -6.2 m descent to 440.0 m
            val trueAlt = when {
                t < 5 -> 442.0
                t <= 55 -> 442.0 + 4.2 * ((t - 5) / 50.0)
                t <= 70 -> 446.2
                else -> 446.2 - 6.2 * ((t - 70) / 109.0)
            }
            val gpsRef = if (t < 40) 437.8 else trueAlt - 4.2 // lagging & -4.2 m shifted return GPS
            twoSeg.add(
                RawAltitudeSample(
                    timestampMs = seg2StartTs + t * 1_000L,
                    rawAltitudeM = trueAlt + 59.0, // +1.0 m indoor pause weather/thermal shift
                    referenceAltitudeM = gpsRef,
                    smoothedSpeedMps = 5.0,
                    isStandstill = false,
                    carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR,
                    referenceIsGps = true,
                    referenceAccuracyMeters = 5.5,
                    isPauseGap = (t == 0),
                    pauseDisplacementMeters = if (t == 0) 3.0 else null
                )
            )
        }
        val smoothed2 = ExtendedRtsAltitudeSlopeSmoother.smooth(twoSeg)
        val pauseCliff = abs(smoothed2[pauseIdx].altitudeM - smoothed2[pauseIdx - 1].altitudeM)
        val loopErr = abs(smoothed2.last().altitudeM - smoothed2.first().altitudeM)
        val postPauseClimb = smoothed2[pauseIdx + 62].altitudeM - smoothed2[pauseIdx].altitudeM
        assertTrue("Cross-pause cliff must be <= 0.5 m (was $pauseCliff m)", pauseCliff <= 0.5)
        assertTrue("Closed-loop drift must be <= 1.5 m (was $loopErr m)", loopErr <= 1.5)
        assertTrue("Post-pause +4.2 m climb must preserve >= 75% (was $postPauseClimb m)", postPauseClimb >= 4.2 * 0.75)

        // Part C: 3-segment multi-pause chain propagates datum + posterior variance cleanly to Segment 0
        val threeSeg = mutableListOf<RawAltitudeSample>()
        var tMs = baseTs + 2_000_000L
        val segRefs = listOf(446.0, 440.0, 434.0) // progressive GPS datum shift across 3 flat same-location legs
        for ((segIdx, gpsAlt) in segRefs.withIndex()) {
            if (segIdx > 0) tMs += 180_000L
            for (k in 0 until 45) {
                if (k > 0) tMs += 1_000L
                threeSeg.add(
                    RawAltitudeSample(
                        timestampMs = tMs,
                        rawAltitudeM = 500.0,
                        referenceAltitudeM = gpsAlt,
                        smoothedSpeedMps = 5.0,
                        isStandstill = false,
                        carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR,
                        referenceIsGps = true,
                        referenceAccuracyMeters = 6.0,
                        isPauseGap = (segIdx > 0 && k == 0),
                        pauseDisplacementMeters = if (segIdx > 0 && k == 0) 2.0 else null
                    )
                )
            }
        }
        val smoothed3 = ExtendedRtsAltitudeSlopeSmoother.smooth(threeSeg)
        val cliff01 = abs(smoothed3[45].altitudeM - smoothed3[44].altitudeM)
        val cliff12 = abs(smoothed3[90].altitudeM - smoothed3[89].altitudeM)
        assertTrue("3-segment chain cliff 0->1 must be <= 0.5 m (was $cliff01 m)", cliff01 <= 0.5)
        assertTrue("3-segment chain cliff 1->2 must be <= 0.5 m (was $cliff12 m)", cliff12 <= 0.5)
        assertEquals("Flat 3-segment chain must preserve 0.0 m ascent", 0.0, smoothed3.last().ascentM, 1e-6)
        assertTrue(
            "Segment 0 must shift toward converged 3-segment mean ~440 m (was ${smoothed3.first().altitudeM} m)",
            smoothed3.first().altitudeM in 437.0..443.0
        )
    }

    // REQ-FIL-093.3 / TST-FIL-093.3: BIKE_HANDLEBAR 10-20 m 1-s aerodynamic wind spikes filtered & smoothed
    // without b_baro corruption or spurious slope spikes, while sustained climbs stay unattenuated.
    @Tst("TST-FIL-093.3")
    @Test
    fun bikeHandlebarWindGustSpikes10To20m_filteredAndSmoothedWithoutBiasOrSlopeSpikes_tstFil093_3() {
        val profile = PhoneCarriageMode.BIKE_HANDLEBAR.profile
        assertEquals(5, profile.baroMedianWindowSize)
        assertEquals(0.75, profile.rBaroM2, 1e-9)
        assertEquals(0.75, profile.ertsBaroVarianceM2, 1e-9)
        assertEquals(1.2, profile.baroMaxSlewRateMps, 1e-9)

        val baseTs = 1_766_040_000_000L
        val baroFilter = com.atrainingtracker.banalservice.devices.BarometricAltitudeFilter().apply {
            setFilterParameters(profile.baroMaxSlewRateMps, profile.baroMedianWindowSize)
        }
        // Flat handlebar ride with isolated 1-s +15 m, -12 m, and +20 m wind spikes
        val flatSamples = (0 until 90).map { t ->
            val gust = when (t) {
                25 -> 15.0
                45 -> -12.0
                65 -> 20.0
                else -> 0.0
            }
            val filtered = baroFilter.filterSlewOnly(497.0 + gust, baseTs + t * 1_000L, 6.0)
            RawAltitudeSample(
                timestampMs = baseTs + t * 1_000L,
                rawAltitudeM = filtered,
                referenceAltitudeM = 438.0,
                smoothedSpeedMps = 6.0,
                isStandstill = false,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR,
                referenceIsGps = true,
                referenceAccuracyMeters = 5.0
            )
        }
        val flatSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(flatSamples)
        val maxFlatAltErr = flatSmoothed.maxOf { abs(it.altitudeM - 438.0) }
        val maxFlatSlope = flatSmoothed.maxOf { abs(it.slopePercent) }
        assertTrue("Filtered flat handlebar gusts maxAltErr <= 0.5 m (was $maxFlatAltErr m)", maxFlatAltErr <= 0.5)
        assertTrue("Filtered flat handlebar gusts maxSlope <= 1.0% (was $maxFlatSlope%)", maxFlatSlope <= 1.0)
        assertEquals("Filtered flat handlebar gusts ascent == 0.0 m", 0.0, flatSmoothed.last().ascentM, 1e-6)

        // Direct unfiltered 1-s +15 m / +20 m wind spikes into ERTS stay damped by rBaro=0.75 + Huber
        val directSamples = (0 until 90).map { t ->
            val gust = when (t) {
                30 -> 15.0
                60 -> 20.0
                else -> 0.0
            }
            RawAltitudeSample(
                timestampMs = baseTs + 200_000L + t * 1_000L,
                rawAltitudeM = 497.0 + gust,
                referenceAltitudeM = 438.0,
                smoothedSpeedMps = 6.0,
                isStandstill = false,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR,
                referenceIsGps = true,
                referenceAccuracyMeters = 5.0
            )
        }
        val directSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(directSamples)
        assertTrue("Direct ERTS gust maxAltErr <= 1.5 m (was ${directSmoothed.maxOf { abs(it.altitudeM - 438.0) }})",
            directSmoothed.maxOf { abs(it.altitudeM - 438.0) } <= 1.5)
        assertTrue("Direct ERTS gust maxSlope <= 3.0% (was ${directSmoothed.maxOf { abs(it.slopePercent) }}%)",
            directSmoothed.maxOf { abs(it.slopePercent) } <= 3.0)
        assertTrue("Direct ERTS gust end drift <= 0.3 m",
            abs(directSmoothed.last().altitudeM - directSmoothed.first().altitudeM) <= 0.3)

        // Genuine +6% climb with an embedded +16 m 1-s wind gust stays unattenuated
        baroFilter.reset()
        val climbSamples = (0 until 80).map { t ->
            val trueAlt = 440.0 + t * 5.0 * 0.06
            val gust = if (t == 40) 16.0 else 0.0
            val filtered = baroFilter.filterSlewOnly(trueAlt + 58.0 + gust, baseTs + 400_000L + t * 1_000L, 5.0)
            RawAltitudeSample(
                timestampMs = baseTs + 400_000L + t * 1_000L,
                rawAltitudeM = filtered,
                referenceAltitudeM = trueAlt,
                smoothedSpeedMps = 5.0,
                isStandstill = false,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR,
                referenceIsGps = true,
                referenceAccuracyMeters = 5.0
            )
        }
        val climbSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(climbSamples)
        val expectedGain = 79 * 5.0 * 0.06
        val actualGain = climbSmoothed.last().altitudeM - climbSmoothed.first().altitudeM
        assertTrue(
            "Climbing handlebar ride with wind gust must retain >= 90% gain ($actualGain m vs $expectedGain m)",
            actualGain >= expectedGain * 0.90
        )
    }

    // REQ-FIL-093.4 / TST-FIL-093.4: Authentic 2026-12-18_060947 closed-loop handlebar ride replay.
    @Tst("TST-FIL-093.4")
    @Test
    fun closedLoopHandlebarRide20261218_preservesPostPauseClimbAndLoopClosure_tstFil093_4() {
        val stream = javaClass.classLoader?.getResourceAsStream("fixtures/att10705_2026-12-18_060947_compact.csv.gz")
        assertTrue("Compact 2026-12-18_060947 fixture must exist in test resources", stream != null)
        val rawRows = ArrayList<com.atrainingtracker.trainingtracker.database.ErtsPostWorkoutRecomputer.RawSampleRow>(360)
        java.io.BufferedReader(
            java.io.InputStreamReader(java.util.zip.GZIPInputStream(stream!!), java.nio.charset.StandardCharsets.UTF_8)
        ).use { reader ->
            reader.readLine() // header
            var prevTs = Long.MIN_VALUE
            var prevTt = Long.MIN_VALUE
            var prevTa = Long.MIN_VALUE
            var rowId = 1L
            reader.forEachLine { line ->
                if (line.isBlank()) return@forEachLine
                val c = line.split(',')
                val tsMs = c[0].toLong()
                val tt = c[1].toLongOrNull()
                val ta = c[2].toLongOrNull()
                val lat = c[3].toDoubleOrNull()
                val lon = c[4].toDoubleOrNull()
                val acc = c[5].toDoubleOrNull()
                val spd = c[6].toDoubleOrNull()
                val mode = c[7].toIntOrNull()?.let { PhoneCarriageMode.fromCode(it) }
                val altFused = c[8].toDoubleOrNull()
                val altGps = c[9].toDoubleOrNull()
                val baroIsa = c[10].toDoubleOrNull()
                val pauseGap = prevTs != Long.MIN_VALUE && (
                    tsMs - prevTs > 5_000L ||
                        (tt != null && ta != null && prevTt != Long.MIN_VALUE && prevTa != Long.MIN_VALUE &&
                            (tt - prevTt) - (ta - prevTa) > 2L)
                    )
                prevTs = tsMs
                if (tt != null) prevTt = tt
                if (ta != null) prevTa = ta
                rawRows.add(
                    com.atrainingtracker.trainingtracker.database.ErtsPostWorkoutRecomputer.RawSampleRow(
                        rowId = rowId++,
                        timestampMs = tsMs,
                        latitude = lat,
                        longitude = lon,
                        speedMps = spd,
                        bearingDeg = null,
                        accuracyM = acc,
                        yawRateRadPerSec = null,
                        rawAltitude = altFused,
                        rawBaroAltitude = baroIsa,
                        referenceAltitude = altGps,
                        referenceIsGps = altGps != null,
                        rawDistanceM = null,
                        wheelSpeedMps = null,
                        lapNr = 1L,
                        recordedCarriageMode = mode,
                        isPauseGap = pauseGap
                    )
                )
            }
        }
        assertEquals(340, rawRows.size)
        val filtered = com.atrainingtracker.trainingtracker.database.ErtsPostWorkoutRecomputer
            .resolveCarriageModesAndFilterBaro(rawRows, com.atrainingtracker.banalservice.BSportType.BIKE, usedSidecarRawBaro = true)
        val pauseIdx = (1 until filtered.size).firstOrNull { idx ->
            filtered[idx].isPauseGap && (filtered[idx].timestampMs - filtered[idx - 1].timestampMs) >= 60_000L
        } ?: -1
        assertTrue("Fixture must include 277 s bakery auto-pause boundary (was $pauseIdx)", pauseIdx in 140..190)

        val altInputs = filtered.mapIndexed { idx, row ->
            val prev = if (idx > 0) filtered[idx - 1] else null
            val dispM = if (row.isPauseGap && prev != null &&
                row.latitude != null && row.longitude != null &&
                prev.latitude != null && prev.longitude != null
            ) {
                com.atrainingtracker.trainingtracker.routes.GeoUtils.haversineDistanceMeters(
                    prev.latitude, prev.longitude, row.latitude, row.longitude
                )
            } else null
            RawAltitudeSample(
                timestampMs = row.timestampMs,
                rawAltitudeM = row.rawAltitude ?: Double.NaN,
                referenceAltitudeM = row.referenceAltitude,
                smoothedSpeedMps = row.speedMps ?: 0.0,
                isStandstill = (row.speedMps ?: 0.0) < 0.15,
                carriageMode = row.effectiveCarriageMode,
                referenceIsGps = row.referenceIsGps,
                referenceAccuracyMeters = row.accuracyM,
                baroResetStep = row.baroResetStep,
                isPauseGap = row.isPauseGap,
                pauseDisplacementMeters = dispM
            )
        }
        val smoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(altInputs)
        val loopDrift = abs(smoothed.last().altitudeM - smoothed.first().altitudeM)
        val ascDescDiff = abs(smoothed.last().ascentM - smoothed.last().descentM)
        val pauseJump = abs(smoothed[pauseIdx].altitudeM - smoothed[pauseIdx - 1].altitudeM)
        val climbEndIdx = (pauseIdx + 53).coerceAtMost(smoothed.size - 1)
        val baroClimbM = rawRows[climbEndIdx].rawBaroAltitude!! - rawRows[pauseIdx].rawBaroAltitude!!
        val ertsClimbM = smoothed[climbEndIdx].altitudeM - smoothed[pauseIdx].altitudeM
        val climbRatio = ertsClimbM / baroClimbM
        println(
            "ATT-10705_2026-12-18_060947: start=${"%.2f".format(java.util.Locale.US, smoothed.first().altitudeM)} " +
                "end=${"%.2f".format(java.util.Locale.US, smoothed.last().altitudeM)} " +
                "loopDrift=${"%.2f".format(java.util.Locale.US, loopDrift)}m " +
                "asc=${"%.1f".format(java.util.Locale.US, smoothed.last().ascentM)} " +
                "desc=${"%.1f".format(java.util.Locale.US, smoothed.last().descentM)} " +
                "pauseJump=${"%.2f".format(java.util.Locale.US, pauseJump)}m " +
                "postPauseClimb=${"%.2f".format(java.util.Locale.US, ertsClimbM)}m/${"%.2f".format(java.util.Locale.US, baroClimbM)}m " +
                "(${"%.1f".format(java.util.Locale.US, climbRatio * 100.0)}%)"
        )
        assertTrue("Closed-loop drift must be <= 2.5 m (was $loopDrift m)", loopDrift <= 2.5)
        assertTrue("|ASCENT - DESCENT| must be <= 3.0 m (was $ascDescDiff m)", ascDescDiff <= 3.0)
        assertTrue("Cross-pause bakery jump must be <= 1.0 m (was $pauseJump m)", pauseJump <= 1.0)
        assertTrue("Post-bakery climb must retain >= 75% (was ${climbRatio * 100.0}%)", climbRatio >= 0.75)
    }

    @Tst("TST-FIL-096.2")
    @Test
    fun testBikeFrontPocketWaveAnomalyInflation_rejectsPhantomHillAndPreservesRealClimb_tstFil096_2() {
        // 1. Carriage variance ordering invariant
        assertEquals(4.5, PhoneCarriageMode.BIKE_FRONT_POCKET.profile.ertsBaroVarianceM2, 1e-9)
        assertEquals(2.0, PhoneCarriageMode.BIKE_FRONT_POCKET.profile.rBaroM2, 1e-9)
        assertTrue(
            PhoneCarriageMode.BIKE_HANDLEBAR.profile.ertsBaroVarianceM2 <
                PhoneCarriageMode.BIKE_JERSEY_BACK.profile.ertsBaroVarianceM2 &&
                PhoneCarriageMode.BIKE_JERSEY_BACK.profile.ertsBaroVarianceM2 <
                PhoneCarriageMode.BIKE_FRONT_POCKET.profile.ertsBaroVarianceM2
        )

        val baseTs = 1_766_134_800_000L
        // 2. 30 s +5.7 m trouser-pocket pressure wave over flat 446.0 m DEM
        val pocketWaveSamples = (0 until 180).map { t ->
            val dt = t - 90.0
            val wave = 5.7 * kotlin.math.exp(-(dt * dt) / (2.0 * 9.0 * 9.0))
            RawAltitudeSample(
                timestampMs = baseTs + t * 1_000L,
                rawAltitudeM = 446.0 + 3.0 + wave,
                referenceAltitudeM = 446.0,
                smoothedSpeedMps = 5.0,
                carriageMode = PhoneCarriageMode.BIKE_FRONT_POCKET
            )
        }
        val waveExtraVar = ExtendedRtsAltitudeSlopeSmoother.computePocketWaveExtraVarM2(pocketWaveSamples, emptySet())
        assertTrue("Pocket compression peak must trigger anomaly variance > 50 m^2 (was ${waveExtraVar[90]})", waveExtraVar[90] > 50.0)
        val waveSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(pocketWaveSamples)
        val peakErr = abs(waveSmoothed[90].altitudeM - 446.0)
        val maxAbsSlope = waveSmoothed.subList(60, 120).maxOf { abs(it.slopePercent) }
        assertTrue("Pocket wave peak error must be <= 1.5 m (was $peakErr m)", peakErr <= 1.5)
        assertTrue("Pocket wave must not emit phantom +-8-9% slope (max |SLOPE| was $maxAbsSlope%)", maxAbsSlope < 4.0)

        // 3. BIKE_FRONT_POCKET 40 s +12 m urban DEM plateau over flat baro -> extraVar == 0.0 & flat output
        val plateauSamples = (0 until 180).map { t ->
            val dem = if (t in 70..109) 458.0 else 446.0
            RawAltitudeSample(
                timestampMs = baseTs + t * 1_000L,
                rawAltitudeM = 446.0 + 2.0,
                referenceAltitudeM = dem,
                smoothedSpeedMps = 5.0,
                carriageMode = PhoneCarriageMode.BIKE_FRONT_POCKET
            )
        }
        val plateauExtra = ExtendedRtsAltitudeSlopeSmoother.computePocketWaveExtraVarM2(plateauSamples, emptySet())
        assertEquals("Urban DEM plateau over flat baro must yield 0.0 extraVar", 0.0, plateauExtra.max(), 1e-9)
        val plateauSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(plateauSamples)
        val plateauSpan = plateauSmoothed.maxOf { it.altitudeM } - plateauSmoothed.minOf { it.altitudeM }
        assertTrue("Urban DEM plateau over flat baro must stay flat (< 2.0 m span, was $plateauSpan m)", plateauSpan < 2.0)
        assertTrue(
            "Urban DEM plateau max |SLOPE| must stay < 5.0% (was ${plateauSmoothed.maxOf { abs(it.slopePercent) }}%)",
            plateauSmoothed.maxOf { abs(it.slopePercent) } < 5.0
        )

        // 4. BIKE_FRONT_POCKET 40 s smooth -15 m bridge/gorge DEM dip over flat baro -> extraVar == 0.0 & flat output
        val bridgeSamples = (0 until 180).map { t ->
            val dem = if (t in 70..110) 446.0 - 15.0 * kotlin.math.sin(Math.PI * (t - 70.0) / 40.0) else 446.0
            RawAltitudeSample(
                timestampMs = baseTs + t * 1_000L,
                rawAltitudeM = 446.0 + 2.0,
                referenceAltitudeM = dem,
                smoothedSpeedMps = 5.0,
                carriageMode = PhoneCarriageMode.BIKE_FRONT_POCKET
            )
        }
        val bridgeExtra = ExtendedRtsAltitudeSlopeSmoother.computePocketWaveExtraVarM2(bridgeSamples, emptySet())
        assertEquals("Smooth bridge DEM dip over flat baro must yield 0.0 extraVar", 0.0, bridgeExtra.max(), 1e-9)
        val bridgeSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(bridgeSamples)
        val bridgeSpan = bridgeSmoothed.maxOf { it.altitudeM } - bridgeSmoothed.minOf { it.altitudeM }
        assertTrue("Smooth bridge DEM dip over flat baro must stay flat (< 2.0 m span, was $bridgeSpan m)", bridgeSpan < 2.0)
        assertTrue(
            "Smooth bridge DEM dip max |SLOPE| must stay < 5.0% (was ${bridgeSmoothed.maxOf { abs(it.slopePercent) }}%)",
            bridgeSmoothed.maxOf { abs(it.slopePercent) } < 5.0
        )

        // 5. +20.2 m baroResetStep partition isolation -> zero pocket inflation across reset
        val resetSamples = (0 until 140).map { t ->
            val offset = if (t >= 70) 20.2 else 0.0
            RawAltitudeSample(
                timestampMs = baseTs + t * 1_000L,
                rawAltitudeM = 446.0 + offset,
                referenceAltitudeM = 446.0,
                smoothedSpeedMps = 5.0,
                carriageMode = PhoneCarriageMode.BIKE_FRONT_POCKET,
                baroResetStep = (t == 70)
            )
        }
        val resetExtra = ExtendedRtsAltitudeSlopeSmoother.computePocketWaveExtraVarM2(resetSamples, emptySet())
        assertEquals("baroResetStep must partition pocket baseline cleanly (0.0 extraVar)", 0.0, resetExtra.max(), 1e-9)

        // 6. Genuine +8% climb in BIKE_FRONT_POCKET retains >= 90% gain & ~8% slope with zero extraVar
        val climbSamples = (0 until 120).map { t ->
            val trueAlt = 440.0 + t * 5.0 * 0.08
            RawAltitudeSample(
                timestampMs = baseTs + t * 1_000L,
                rawAltitudeM = trueAlt + 4.0,
                referenceAltitudeM = trueAlt,
                smoothedSpeedMps = 5.0,
                carriageMode = PhoneCarriageMode.BIKE_FRONT_POCKET
            )
        }
        val climbExtra = ExtendedRtsAltitudeSlopeSmoother.computePocketWaveExtraVarM2(climbSamples, emptySet())
        assertEquals("Linear +8% climb must yield 0.0 pocket extraVar", 0.0, climbExtra.max(), 1e-9)
        val climbSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(climbSamples)
        val expectedGain = 119 * 5.0 * 0.08
        val actualGain = climbSmoothed.last().altitudeM - climbSmoothed.first().altitudeM
        assertTrue("Genuine +8% pocket climb must retain >= 90% gain ($actualGain vs $expectedGain)", actualGain >= expectedGain * 0.90)
        assertEquals("Mid-climb slope must track +8.0%", 8.0, climbSmoothed[60].slopePercent, 1.0)
    }

    @Tst("TST-FIL-096.3")
    @Test
    fun testSameLocationAutoPauseExactVarianceCarryThroughAndResetStepContinuity_tstFil096_3() {
        val baseTs = 1_766_134_800_000L

        // 1. Tick-0 suppressed GPS (+18 m bias) followed by delayed DEM at k = 5 absorbs QNH without Huber truncation
        val delayedDemSamples = (0 until 40).map { t ->
            RawAltitudeSample(
                timestampMs = baseTs + t * 1_000L,
                rawAltitudeM = 438.0 + 12.0,
                referenceAltitudeM = if (t < 5) 456.0 else 438.0,
                referenceIsGps = t < 5,
                referenceAccuracyMeters = 6.0,
                smoothedSpeedMps = 4.0
            )
        }
        val delayedSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(delayedDemSamples)
        assertEquals(
            "Suppressed tick-0 GPS must not block QNH absorption at delayed DEM k = 5",
            438.0, delayedSmoothed.first().altitudeM, 0.5
        )

        // 2. DEM-anchored same-location pause with earlier curr.hasBaroResetStep + +0.7 m baro shift + mixed 12 m GPS resume spike
        val bakerSamples = ArrayList<RawAltitudeSample>(220)
        for (t in 0 until 100) {
            val resetOffset = if (t >= 30) 2.5 else 0.0
            bakerSamples.add(
                RawAltitudeSample(
                    timestampMs = baseTs + t * 1_000L,
                    rawAltitudeM = 442.0 - 2.1 + resetOffset,
                    referenceAltitudeM = 442.0,
                    referenceIsGps = false,
                    smoothedSpeedMps = 4.5,
                    carriageMode = PhoneCarriageMode.BIKE_FRONT_POCKET,
                    baroResetStep = (t == 30)
                )
            )
        }
        // 167 s baker auto-pause: same location (pauseDispM = 3.0 m), +0.7 m baro shift, 12 m GPS spike on resume tick
        for (t in 0 until 100) {
            val ts = baseTs + 99_000L + 167_000L + t * 1_000L
            val isFirst = (t == 0)
            bakerSamples.add(
                RawAltitudeSample(
                    timestampMs = ts,
                    rawAltitudeM = 442.0 - 1.4 + 2.5,
                    referenceAltitudeM = if (t < 15) 454.0 else 442.0,
                    referenceIsGps = t < 15,
                    referenceAccuracyMeters = 8.0,
                    smoothedSpeedMps = 4.5,
                    carriageMode = PhoneCarriageMode.BIKE_FRONT_POCKET,
                    isPauseGap = isFirst,
                    pauseDisplacementMeters = if (isFirst) 3.0 else null
                )
            )
        }
        val bakerSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(bakerSamples)
        val bakerStep = abs(bakerSmoothed[100].altitudeM - bakerSmoothed[99].altitudeM)
        assertTrue("Same-location baker pause step must be <= 0.5 m (was $bakerStep m)", bakerStep <= 0.5)
        assertEquals(442.0, bakerSmoothed[99].altitudeM, 1.0)
        assertEquals(442.0, bakerSmoothed[100].altitudeM, 1.0)

        // 3. 3-segment multi-stop transitive hasNonGpsAnchor chain (KnownLocation -> GPS-only -> GPS-only)
        val chainSamples = ArrayList<RawAltitudeSample>(180)
        for (seg in 0 until 3) {
            val segBaseTs = baseTs + seg * 250_000L
            for (t in 0 until 60) {
                val isFirstAfterPause = seg > 0 && t == 0
                val isKnownLoc = seg == 0 && t < 15
                chainSamples.add(
                    RawAltitudeSample(
                        timestampMs = segBaseTs + t * 1_000L,
                        rawAltitudeM = 438.0 + seg * 0.5,
                        referenceAltitudeM = if (isKnownLoc) 438.0 else 432.0, // -6 m biased GPS
                        referenceIsGps = !isKnownLoc,
                        referenceIsKnownLocation = isKnownLoc,
                        referenceAccuracyMeters = 6.0,
                        smoothedSpeedMps = 4.5,
                        isPauseGap = isFirstAfterPause,
                        pauseDisplacementMeters = if (isFirstAfterPause) 2.5 else null
                    )
                )
            }
        }
        val chainSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(chainSamples)
        val step1 = abs(chainSmoothed[60].altitudeM - chainSmoothed[59].altitudeM)
        val step2 = abs(chainSmoothed[120].altitudeM - chainSmoothed[119].altitudeM)
        assertTrue("Multi-stop pause 1 step must be <= 0.5 m (was $step1 m)", step1 <= 0.5)
        assertTrue("Multi-stop pause 2 step must be <= 0.5 m (was $step2 m)", step2 <= 0.5)
        assertEquals("Transitive anchor must resist -6 m GPS bias in Seg 2", 438.0, chainSmoothed.last().altitudeM, 1.0)

        // 4. Strict 10.0 m DEM-to-DEM / null-displacement ski-lift relocation (+100 m) still breaks coupling
        val skiSamples = ArrayList<RawAltitudeSample>(120)
        for (t in 0 until 60) {
            skiSamples.add(
                RawAltitudeSample(
                    timestampMs = baseTs + t * 1_000L,
                    rawAltitudeM = 440.0, referenceAltitudeM = 440.0,
                    referenceIsGps = false, smoothedSpeedMps = 4.0
                )
            )
        }
        for (t in 0 until 60) {
            skiSamples.add(
                RawAltitudeSample(
                    timestampMs = baseTs + 360_000L + t * 1_000L,
                    rawAltitudeM = 540.0, referenceAltitudeM = 540.0,
                    referenceIsGps = false, smoothedSpeedMps = 4.0,
                    isPauseGap = (t == 0), pauseDisplacementMeters = null
                )
            )
        }
        val skiSmoothed = ExtendedRtsAltitudeSlopeSmoother.smooth(skiSamples)
        assertEquals("Ski-lift lower station must stay near 440 m", 440.0, skiSmoothed[59].altitudeM, 1.5)
        assertTrue("Ski-lift upper station must re-anchor cleanly >= 535 m (was ${skiSmoothed[60].altitudeM})", skiSmoothed[60].altitudeM >= 535.0)
    }
}
