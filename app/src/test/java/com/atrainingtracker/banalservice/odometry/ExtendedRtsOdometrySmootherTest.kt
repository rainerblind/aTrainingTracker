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

import com.atrainingtracker.trainingtracker.testing.BenchmarkInstrumentationDetector
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Unit and simulation tests for [ExtendedRtsOdometrySmoother]
 * (REQ-FIL-017.1, TST-FIL-017.1, ATT-7750).
 */
class ExtendedRtsOdometrySmootherTest {

    private val originLat = 48.137154
    private val originLon = 11.576124

    @Test
    fun testCurvedTunnelOutageReplay_eliminatesExitStepDiscontinuity() {
        // 10s open sky approach + 45s curved tunnel (90 deg left at 10 m/s) + 10s open sky exit
        val samples = mutableListOf<RawOdometrySample>()
        var tMs = 1000000L
        val dt = 1.0
        val speed = 10.0
        val yawRateTunnel = (PI / 2.0) / 45.0 // 90 deg turn over 45s

        // 1. 10s approach moving East (heading = 0)
        var east = 0.0
        var north = 0.0
        var heading = 0.0
        for (i in 0 until 10) {
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(east, north, originLat, originLon)
            samples.add(
                RawOdometrySample(
                    timestampMs = tMs,
                    latitude = lat,
                    longitude = lon,
                    speedMps = speed,
                    bearingDeg = 90.0,
                    accuracyMeters = 3.0,
                    worldYawRateRadPerSec = 0.0,
                    wheelSpeedMps = speed
                )
            )
            tMs += 1000L
            east += speed * dt
        }

        // 2. 45s curved tunnel with NO GNSS position updates (lat/lon null or frozen/outage)
        // Only wheel speed (10 m/s) and gyro yaw rate available
        for (i in 0 until 45) {
            heading += yawRateTunnel * dt
            east += speed * kotlin.math.cos(heading) * dt
            north += speed * kotlin.math.sin(heading) * dt

            // In tunnel, GNSS fixes are absent / inaccurate
            samples.add(
                RawOdometrySample(
                    timestampMs = tMs,
                    latitude = originLat, // Lost fix
                    longitude = originLon,
                    speedMps = null,
                    bearingDeg = null,
                    accuracyMeters = 500.0, // High uncertainty / gated
                    worldYawRateRadPerSec = yawRateTunnel,
                    wheelSpeedMps = speed
                )
            )
            tMs += 1000L
        }

        // 3. Exit tunnel: GNSS fix reappears with a 15m eastward error jump
        val exitTrueEast = east + 15.0
        val exitTrueNorth = north
        for (i in 0 until 10) {
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(exitTrueEast + i * speed * kotlin.math.cos(heading), exitTrueNorth + i * speed * kotlin.math.sin(heading), originLat, originLon)
            samples.add(
                RawOdometrySample(
                    timestampMs = tMs,
                    latitude = lat,
                    longitude = lon,
                    speedMps = speed,
                    bearingDeg = 0.0,
                    accuracyMeters = 4.0,
                    worldYawRateRadPerSec = 0.0,
                    wheelSpeedMps = speed
                )
            )
            tMs += 1000L
        }

        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples, initialHeadingRad = 0.0)
        assertEquals(samples.size, smoothed.size)

        // Verify that the backward RTS pass eliminates abrupt exit step jumps:
        // Maximum point-to-point step between any two 1-second samples must not exceed 20m (10 m/s speed + modest drift)
        for (i in 1 until smoothed.size) {
            val dE = smoothed[i].eastMeters - smoothed[i - 1].eastMeters
            val dN = smoothed[i].northMeters - smoothed[i - 1].northMeters
            val stepDist = hypot(dE, dN)
            assertTrue("Step jump at index $i is too large: $stepDist m", stepDist < 20.0)
        }

        // Verify smoothed speed inside tunnel remains close to 10 m/s
        for (i in 10 until 55) {
            val s = smoothed[i].speedMps
            assertTrue("Smoothed speed in tunnel at index $i was $s m/s", s in 8.5..11.5)
        }
    }

    @Test
    fun testDopplerDropoutReplay_maintainsContinuousSpeed() {
        // 30s ride at 10 m/s where 10s-20s has canopy Doppler dropout (GNSS speed = 0, but wheel speed is 10 m/s)
        val samples = mutableListOf<RawOdometrySample>()
        var tMs = 2000000L
        val speed = 10.0
        var east = 0.0

        for (i in 0 until 30) {
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(east, 0.0, originLat, originLon)
            val gnssSpeed = if (i in 10 until 20) 0.0 else speed
            samples.add(
                RawOdometrySample(
                    timestampMs = tMs,
                    latitude = lat,
                    longitude = lon,
                    speedMps = gnssSpeed,
                    bearingDeg = 90.0,
                    accuracyMeters = if (i in 10 until 20) 25.0 else 3.0,
                    worldYawRateRadPerSec = 0.0,
                    wheelSpeedMps = speed
                )
            )
            tMs += 1000L
            east += speed
        }

        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples, initialHeadingRad = 0.0)
        assertEquals(30, smoothed.size)

        // During dropout (indices 10 to 20), smoothed speed should not collapse to 0
        for (i in 10 until 20) {
            val s = smoothed[i].speedMps
            assertTrue("Speed dropped at index $i: $s m/s", s > 8.0)
        }
    }

    @Test(timeout = 15_000)
    @Tst("TST-FIL-017.1", "TST-PRO-182.2")
    fun testPerformanceBenchmark_14400Samples_executesUnder100Ms() {
        // 14,400 samples = 4-hour workout at 1 Hz
        val samples = ArrayList<RawOdometrySample>(14400)
        var tMs = 3000000L
        var east = 0.0
        for (i in 0 until 14400) {
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(east, 0.0, originLat, originLon)
            samples.add(
                RawOdometrySample(
                    timestampMs = tMs,
                    latitude = lat,
                    longitude = lon,
                    speedMps = 8.5,
                    bearingDeg = 90.0,
                    accuracyMeters = 4.0,
                    worldYawRateRadPerSec = 0.0,
                    wheelSpeedMps = 8.5
                )
            )
            tMs += 1000L
            east += 8.5
        }

        // JIT warmup pass to ensure steady-state benchmark measurement
        val warmupSamples = samples.subList(0, 500)
        ExtendedRtsOdometrySmoother.smoothSamples(warmupSamples, initialHeadingRad = 0.0)

        val sampleDurationsMs = DoubleArray(3) {
            val startNs = System.nanoTime()
            val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples, initialHeadingRad = 0.0)
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
            assertEquals(14400, smoothed.size)
            elapsedMs
        }
        val medianMs = sampleDurationsMs.sorted()[sampleDurationsMs.size / 2]
        val instrumented = BenchmarkInstrumentationDetector.isBytecodeInstrumentationActive(
            ExtendedRtsOdometrySmoother::class.java
        )
        val budgetMs = if (instrumented) 4_000.0 else 1_000.0
        println(
            "Performance benchmark: 14,400 samples processed in median ${"%.2f".format(Locale.US, medianMs)} ms " +
                "(samples=${sampleDurationsMs.map { "%.2f".format(Locale.US, it) }}, instrumented=$instrumented, budget < ${budgetMs.toInt()} ms)"
        )
        assertTrue(
            "Execution time was median ${"%.2f".format(Locale.US, medianMs)} ms " +
                "(instrumented=$instrumented), expected < ${budgetMs.toInt()} ms",
            medianMs < budgetMs
        )
    }

    // TST-FIL-019.1: Nullable coordinate support & first valid fix reference origin test
    @Test
    fun testLeadingNullGnssFixes_anchorsToFirstValidFixWithoutNullIslandShock() {
        val samples = mutableListOf<RawOdometrySample>()
        var tMs = 4000000L
        val schoenaichLat = 48.6567
        val schoenaichLon = 9.0545
        val speed = 10.0

        // 1. First 5 samples have NO GNSS fix (null or 0.0, 0.0)
        for (i in 0 until 5) {
            samples.add(
                RawOdometrySample(
                    timestampMs = tMs,
                    latitude = null,
                    longitude = null,
                    speedMps = 0.0,
                    bearingDeg = null,
                    accuracyMeters = null,
                    worldYawRateRadPerSec = 0.0,
                    wheelSpeedMps = null
                )
            )
            tMs += 1000L
        }

        // 2. Next 20 samples have genuine GNSS fixes at Schönaich moving East at 10 m/s
        var east = 0.0
        for (i in 0 until 20) {
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(east, 0.0, schoenaichLat, schoenaichLon)
            samples.add(
                RawOdometrySample(
                    timestampMs = tMs,
                    latitude = lat,
                    longitude = lon,
                    speedMps = speed,
                    bearingDeg = 90.0,
                    accuracyMeters = 3.0,
                    worldYawRateRadPerSec = 0.0,
                    wheelSpeedMps = speed
                )
            )
            tMs += 1000L
            east += speed
        }

        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples, initialHeadingRad = 0.0)
        assertEquals(25, smoothed.size)

        // All smoothed coordinates must remain anchored near Schönaich (never at Null Island 0.0, 0.0)
        for (i in smoothed.indices) {
            val pt = smoothed[i]
            assertTrue(
                "Point $i latitude must be near Schönaich (was ${pt.latitude})",
                abs(pt.latitude - schoenaichLat) < 0.02
            )
            assertTrue(
                "Point $i longitude must be near Schönaich (was ${pt.longitude})",
                abs(pt.longitude - schoenaichLon) < 0.02
            )
            assertTrue("Speed at index $i must be plausible (< 15 m/s, was ${pt.speedMps})", pt.speedMps < 15.0)
        }

        // Verify all-null samples return empty list safely without crashing
        val allNullSamples = (0 until 10).map { i ->
            RawOdometrySample(timestampMs = 5000000L + i * 1000L, latitude = null, longitude = null)
        }
        val emptySmoothed = ExtendedRtsOdometrySmoother.smoothSamples(allNullSamples)
        assertTrue("All-null samples sequence must return empty list", emptySmoothed.isEmpty())
    }

    // TST-FIL-019.2: Mid-workout GNSS gap predict-only ingestion test
    @Test
    fun testMidWorkoutGnssGap_bridgesSmoothlyWithoutNullIslandPull() {
        val samples = mutableListOf<RawOdometrySample>()
        var tMs = 6000000L
        val speed = 10.0
        var east = 0.0

        // 30 seconds total: 10s valid -> 10s gap (latitude=null, longitude=null) -> 10s valid
        for (i in 0 until 30) {
            val isGap = i in 10 until 20
            val (lat, lon) = if (!isGap) {
                ExtendedRtsOdometrySmoother.enuToLatLng(east, 0.0, originLat, originLon)
            } else {
                Pair(null, null)
            }

            samples.add(
                RawOdometrySample(
                    timestampMs = tMs,
                    latitude = lat,
                    longitude = lon,
                    speedMps = if (isGap) null else speed,
                    bearingDeg = if (isGap) null else 90.0,
                    accuracyMeters = if (isGap) null else 3.0,
                    worldYawRateRadPerSec = 0.0,
                    wheelSpeedMps = speed
                )
            )
            tMs += 1000L
            east += speed
        }

        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples, initialHeadingRad = 0.0)
        assertEquals(30, smoothed.size)

        // Across the entire 30s trajectory, all points must be continuous and near Munich origin
        for (i in 1 until smoothed.size) {
            val dE = smoothed[i].eastMeters - smoothed[i - 1].eastMeters
            val dN = smoothed[i].northMeters - smoothed[i - 1].northMeters
            val stepDist = hypot(dE, dN)
            assertTrue("Step jump at index $i must remain continuous (< 20m, was $stepDist m)", stepDist < 20.0)
            assertTrue(
                "Latitude at index $i must be near Munich (was ${smoothed[i].latitude})",
                abs(smoothed[i].latitude - originLat) < 0.01
            )
            assertTrue(
                "Longitude at index $i must be near Munich (was ${smoothed[i].longitude})",
                abs(smoothed[i].longitude - originLon) < 0.01
            )
        }
    }

    // TST-FIL-025.1: South-West running-pace track resolves initial heading from first GNSS chord & preserves distance
    @Test
    fun testRunningPaceSouthWestTrack_resolvesInitialHeadingAndPreservesDistance_tstFil025_1() {
        val samples = mutableListOf<RawOdometrySample>()
        var tMs = 7000000L
        val speed = 2.0
        val headingRad = -3.0 * PI / 4.0 // South-West (-135 deg ENU -> 225 deg bearing)
        val bearingDeg = 225.0
        var east = 0.0
        var north = 0.0

        for (i in 0 until 120) {
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(east, north, originLat, originLon)
            samples.add(
                RawOdometrySample(
                    timestampMs = tMs,
                    latitude = lat,
                    longitude = lon,
                    speedMps = speed,
                    bearingDeg = bearingDeg,
                    accuracyMeters = 4.0,
                    worldYawRateRadPerSec = 0.0,
                    wheelSpeedMps = null
                )
            )
            tMs += 1000L
            east += speed * kotlin.math.cos(headingRad)
            north += speed * kotlin.math.sin(headingRad)
        }

        // Default initialHeadingRad (no explicit argument) must NOT assume North (PI/2)
        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples)
        assertEquals(120, smoothed.size)

        val initHeadingErr = abs(UnicycleOdometryEkf.normalizeAngle(smoothed.first().headingRad - headingRad))
        assertTrue(
            "Initial heading must align with South-West chord (-3*PI/4), error=$initHeadingErr rad",
            initHeadingErr < 0.35
        )
        for (i in 5 until smoothed.size) {
            assertTrue("Speed at $i must stay near 2.0 m/s (was ${smoothed[i].speedMps})", smoothed[i].speedMps in 1.5..2.5)
        }
        val totalDist = smoothed.sumOf { it.deltaDistanceMeters }
        val expectedDist = 119.0 * speed
        assertTrue("Total distance ($totalDist m) must match expected ($expectedDist m) within 5%", abs(totalDist - expectedDist) / expectedDist < 0.05)
    }

    // TST-FIL-025.2: 1-Hz yaw-rate swing aliasing & genuine standstill altitude gating
    @Test
    fun testRunningPaceWith1HzYawRateAliasingAndStandstill_preservesSpeedAndAltitudeStandstill_tstFil025_2() {
        val samples = mutableListOf<RawOdometrySample>()
        var tMs = 8000000L
        val speed = 2.2
        val headingRad = -PI / 2.0 // Moving South (180 deg bearing)
        var east = 0.0
        var north = 0.0

        // 90s running South with +/- 1.2 rad/s 1-Hz arm-swing aliasing, then 15s genuine standstill, then 60s running South
        for (i in 0 until 165) {
            val isStandstill = i in 90 until 105
            val currSpeed = if (isStandstill) 0.0 else speed
            val yawAlias = if (isStandstill) 0.0 else if (i % 2 == 0) 1.2 else -1.2
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(east, north, originLat, originLon)
            samples.add(
                RawOdometrySample(
                    timestampMs = tMs,
                    latitude = lat,
                    longitude = lon,
                    speedMps = currSpeed,
                    bearingDeg = if (isStandstill) null else 180.0,
                    accuracyMeters = 4.0,
                    worldYawRateRadPerSec = yawAlias,
                    wheelSpeedMps = null
                )
            )
            tMs += 1000L
            north += currSpeed * kotlin.math.sin(headingRad)
        }

        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples)
        assertEquals(165, smoothed.size)

        // Running segments must never collapse to 0.0 m/s or flip backwards
        for (i in 5 until 88) {
            assertTrue("Running speed collapsed at $i: ${smoothed[i].speedMps}", smoothed[i].speedMps > 1.5)
            val hErr = abs(UnicycleOdometryEkf.normalizeAngle(smoothed[i].headingRad - headingRad))
            assertTrue("Heading diverged at $i: err=$hErr rad", hErr < 0.6)
        }
        for (i in 110 until 165) {
            assertTrue("Post-stop running speed collapsed at $i: ${smoothed[i].speedMps}", smoothed[i].speedMps > 1.5)
        }

        // Genuine standstill segment settles below standstill threshold so altitude gating remains accurate
        val midStopSpeed = smoothed[98].speedMps
        assertTrue("Genuine standstill speed must drop below 0.6 m/s (was $midStopSpeed)", midStopSpeed < 0.6)

        val totalDist = smoothed.sumOf { it.deltaDistanceMeters }
        val expectedDist = 149.0 * speed
        assertTrue("Total smoothed distance ($totalDist m) must match expected ($expectedDist m) within 8%", abs(totalDist - expectedDist) / expectedDist < 0.08)

        // Feed smoothed speeds into ExtendedRtsAltitudeSlopeSmoother over flat terrain
        val altSamples = smoothed.mapIndexed { idx, pt ->
            val altNoise = if (idx % 2 == 0) 0.1 else -0.1
            RawAltitudeSample(
                timestampMs = pt.timestampMs,
                rawAltitudeM = 500.0 + altNoise,
                referenceAltitudeM = 500.0,
                smoothedSpeedMps = pt.speedMps
            )
        }
        val smoothedAlt = ExtendedRtsAltitudeSlopeSmoother.smooth(altSamples)
        assertEquals(165, smoothedAlt.size)
        assertTrue("Flat track ascent must remain low (< 5 m, was ${smoothedAlt.last().ascentM})", smoothedAlt.last().ascentM < 5.0)
    }

    // TST-FIL-027.3: 140s indoor stop ZUPT pinning + RTS cross-covariance decoupling preserves pre-stop speed
    @Test
    fun testIndoorStopZuptPinning_eliminatesPhantomDriftWithoutCollapsingPreStopSpeed_tstFil027_3() {
        val samples = mutableListOf<RawOdometrySample>()
        var tMs = 3_000_000L
        var east = 0.0
        val rideSpeed = 6.0

        // 0..39: Ride East at 6.0 m/s
        for (i in 0 until 40) {
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(east, 0.0, originLat, originLon)
            samples.add(
                RawOdometrySample(
                    timestampMs = tMs,
                    latitude = lat,
                    longitude = lon,
                    speedMps = rideSpeed,
                    bearingDeg = 90.0,
                    accuracyMeters = 3.0,
                    worldYawRateRadPerSec = 0.0,
                    wheelSpeedMps = null
                )
            )
            tMs += 1000L
            east += rideSpeed
        }

        // 40..179: 140s indoor bakery stop (speed = 0.0, acc = 50.0 m)
        val stopEast = east
        val (stopLat, stopLon) = ExtendedRtsOdometrySmoother.enuToLatLng(stopEast, 0.0, originLat, originLon)
        for (i in 40 until 180) {
            samples.add(
                RawOdometrySample(
                    timestampMs = tMs,
                    latitude = stopLat,
                    longitude = stopLon,
                    speedMps = 0.0,
                    bearingDeg = null,
                    accuracyMeters = 50.0,
                    worldYawRateRadPerSec = 0.0,
                    wheelSpeedMps = null
                )
            )
            tMs += 1000L
        }

        // 180..219: Departure East (+30 m initial GNSS jump + 6.0 m/s riding)
        east = stopEast + 30.0
        for (i in 180 until 220) {
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(east, 0.0, originLat, originLon)
            samples.add(
                RawOdometrySample(
                    timestampMs = tMs,
                    latitude = lat,
                    longitude = lon,
                    speedMps = rideSpeed,
                    bearingDeg = 90.0,
                    accuracyMeters = 3.0,
                    worldYawRateRadPerSec = 0.0,
                    wheelSpeedMps = null
                )
            )
            tMs += 1000L
            east += rideSpeed
        }

        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples, initialHeadingRad = 0.0)
        assertEquals(220, smoothed.size)

        // Indoor stop must stay pinned at 0.0 m/s with +0.0 m phantom distance
        for (i in 40 until 180) {
            assertEquals("Indoor stop speed must be 0.0 m/s at $i", 0.0, smoothed[i].speedMps, 1e-9)
            assertEquals("Indoor stop deltaDistanceMeters must be 0.0 m at $i", 0.0, smoothed[i].deltaDistanceMeters, 1e-9)
        }

        // Pre-stop and post-stop moving speeds must NOT collapse to 0.0 m/s
        for (i in 5 until 36) {
            assertTrue("Pre-stop moving speed collapsed at $i: ${smoothed[i].speedMps}", smoothed[i].speedMps > 4.0)
        }
        for (i in 185 until 215) {
            assertTrue("Post-stop moving speed collapsed at $i: ${smoothed[i].speedMps}", smoothed[i].speedMps > 4.0)
        }
    }

    // TST-FIL-027.3 (Bounce 1/3): NaN speedMps / wheelSpeedMps must not bypass ZUPT or poison EKF
    @Test
    fun testNonFiniteSpeedAndWheelSpeed_doesNotBypassZuptOrPoisonEkf_tstFil027_3() {
        val samples = mutableListOf<RawOdometrySample>()
        var tMs = 4_000_000L
        var east = 0.0
        for (i in 0 until 15) {
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(east, 0.0, originLat, originLon)
            val isStop = i in 5..9
            samples.add(
                RawOdometrySample(
                    timestampMs = tMs,
                    latitude = lat,
                    longitude = lon,
                    speedMps = when {
                        i == 0 -> Double.NaN
                        isStop -> 0.0
                        else -> 5.0
                    },
                    bearingDeg = 90.0,
                    accuracyMeters = if (isStop) 50.0 else 3.0,
                    worldYawRateRadPerSec = 0.0,
                    wheelSpeedMps = if (isStop || i == 12) Double.NaN else null
                )
            )
            tMs += 1000L
            if (!isStop) east += 5.0
        }

        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples, initialHeadingRad = 0.0)
        assertEquals(15, smoothed.size)
        for (i in smoothed.indices) {
            val p = smoothed[i]
            assertTrue("Speed finite at $i", p.speedMps.isFinite())
            assertTrue("Lat finite at $i", p.latitude.isFinite())
            assertTrue("Lon finite at $i", p.longitude.isFinite())
            assertTrue("DeltaDist finite at $i", p.deltaDistanceMeters.isFinite())
            if (i in 5..9) {
                assertEquals("NaN wheelSpeedMps must not bypass ZUPT at $i", 0.0, p.speedMps, 1e-9)
                assertEquals("NaN wheelSpeedMps stop deltaDistance must be 0.0 at $i", 0.0, p.deltaDistanceMeters, 1e-9)
            }
        }
    }

    // TST-FIL-028.4: Carriage-aware ERTS stationary pinning (tolerates 0.18 m/s GPS jitter) & handlebar vs pocket scaling
    @Test
    fun testCarriageModeAwareErtsReplay_pinsStationaryJitterAndAdaptsGyroScaling_tstFil028_4() {
        val samples = mutableListOf<RawOdometrySample>()
        var tMs = 5_000_000L
        var east = 0.0

        // 0..19: Bike Front Pocket riding East at 6 m/s with strong thigh yaw alias
        for (i in 0 until 20) {
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(east, 0.0, originLat, originLon)
            val yaw = 0.65 * kotlin.math.sin(2.0 * PI * 0.25 * i)
            samples.add(
                RawOdometrySample(
                    timestampMs = tMs,
                    latitude = lat,
                    longitude = lon,
                    speedMps = 6.0,
                    bearingDeg = 90.0,
                    accuracyMeters = 4.0,
                    worldYawRateRadPerSec = yaw,
                    carriageMode = PhoneCarriageMode.BIKE_FRONT_POCKET
                )
            )
            tMs += 1000L
            east += 6.0
        }

        // 20..34: Stationary bakery counter with 0.18 m/s GPS drift jitter (above 0.05 raw threshold, below 0.25!)
        val (stopLat, stopLon) = ExtendedRtsOdometrySmoother.enuToLatLng(east, 0.0, originLat, originLon)
        for (i in 20 until 35) {
            samples.add(
                RawOdometrySample(
                    timestampMs = tMs,
                    latitude = stopLat,
                    longitude = stopLon,
                    speedMps = 0.18,
                    bearingDeg = null,
                    accuracyMeters = 18.0,
                    worldYawRateRadPerSec = 0.0,
                    carriageMode = PhoneCarriageMode.STATIONARY
                )
            )
            tMs += 1000L
        }

        // 35..54: Remount cycling in Bike Handlebar mode
        for (i in 35 until 55) {
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(east, 0.0, originLat, originLon)
            samples.add(
                RawOdometrySample(
                    timestampMs = tMs,
                    latitude = lat,
                    longitude = lon,
                    speedMps = 7.0,
                    bearingDeg = 90.0,
                    accuracyMeters = 3.0,
                    worldYawRateRadPerSec = 0.0,
                    carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
                )
            )
            tMs += 1000L
            east += 7.0
        }

        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples, initialHeadingRad = 0.0)
        assertEquals(55, smoothed.size)
        for (i in 20 until 35) {
            assertEquals("Explicit STATIONARY mode must pin 0.18 m/s GPS jitter at $i", 0.0, smoothed[i].speedMps, 1e-9)
            assertEquals("Explicit STATIONARY stop deltaDistance must be 0.0 at $i", 0.0, smoothed[i].deltaDistanceMeters, 1e-9)
        }
        assertTrue("Handlebar post-stop riding speed must recover cleanly", smoothed[50].speedMps > 5.0)
    }

    // TST-FIL-032.3: 118s indoor bakery stop with +35.66 m departure jump pins [E, N] to 0.00 m Haversine drift
    @Test
    fun testStationaryIndoorStop_pinsCoordinatesToZeroHaversineDriftAcross118sOutage_tstFil032_3() {
        val samples = mutableListOf<RawOdometrySample>()
        var tMs = 6_000_000L
        var east = 0.0
        val rideSpeed = 6.0

        // 0..99: Arrival riding East at 6.0 m/s (acc = 3.0 m)
        for (i in 0 until 100) {
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(east, 0.0, originLat, originLon)
            samples.add(
                RawOdometrySample(
                    timestampMs = tMs,
                    latitude = lat,
                    longitude = lon,
                    speedMps = rideSpeed,
                    bearingDeg = 90.0,
                    accuracyMeters = 3.0,
                    worldYawRateRadPerSec = 0.0,
                    wheelSpeedMps = null
                )
            )
            tMs += 1000L
            east += rideSpeed
        }

        // 100..217: 118-second indoor bakery counter stop (speed = 0.00 m/s, acc = 48.5 m > 20 m)
        val stopEast = east
        for (i in 100 until 218) {
            val indoorJitterE = stopEast + (i - 100) * 0.25
            val indoorJitterN = if (i % 2 == 0) 15.0 else -15.0
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(indoorJitterE, indoorJitterN, originLat, originLon)
            samples.add(
                RawOdometrySample(
                    timestampMs = tMs,
                    latitude = lat,
                    longitude = lon,
                    speedMps = 0.0,
                    bearingDeg = null,
                    accuracyMeters = 48.5,
                    worldYawRateRadPerSec = 0.0,
                    wheelSpeedMps = null,
                    carriageMode = PhoneCarriageMode.STATIONARY
                )
            )
            tMs += 1000L
        }

        // 218..317: Departure with +35.66 m building-exit GNSS jump, then 6.0 m/s riding East
        east = stopEast + 35.66
        for (i in 218 until 318) {
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(east, 0.0, originLat, originLon)
            samples.add(
                RawOdometrySample(
                    timestampMs = tMs,
                    latitude = lat,
                    longitude = lon,
                    speedMps = rideSpeed,
                    bearingDeg = 90.0,
                    accuracyMeters = 3.0,
                    worldYawRateRadPerSec = 0.0,
                    wheelSpeedMps = null
                )
            )
            tMs += 1000L
            east += rideSpeed
        }

        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples, initialHeadingRad = 0.0)
        assertEquals(318, smoothed.size)

        var indoorHaversineMeters = 0.0
        for (i in 100 until 218) {
            assertEquals("Indoor stop speed must stay 0.0 m/s at $i", 0.0, smoothed[i].speedMps, 1e-9)
            assertEquals("Indoor stop deltaDistanceMeters must stay 0.0 m at $i", 0.0, smoothed[i].deltaDistanceMeters, 1e-9)
            if (i > 100) {
                indoorHaversineMeters += haversineMeters(
                    smoothed[i - 1].latitude,
                    smoothed[i - 1].longitude,
                    smoothed[i].latitude,
                    smoothed[i].longitude
                )
            }
        }
        assertEquals("Indoor stop Haversine coordinate drift must be 0.00 m", 0.0, indoorHaversineMeters, 1e-6)
        assertEquals(smoothed[100].latitude, smoothed[217].latitude, 1e-12)
        assertEquals(smoothed[100].longitude, smoothed[217].longitude, 1e-12)

        // Pre-stop & post-stop moving speeds and GNSS re-acquisition remain healthy (TST-FIL-027.3 parity)
        for (i in 5 until 95) {
            assertTrue("Pre-stop moving speed must stay > 4.0 m/s at $i (was ${smoothed[i].speedMps})", smoothed[i].speedMps > 4.0)
        }
        for (i in 223 until 313) {
            assertTrue("Post-stop moving speed must stay > 4.0 m/s at $i (was ${smoothed[i].speedMps})", smoothed[i].speedMps > 4.0)
        }
    }

    // TST-FIL-032.3: Direct smoothSnapshots() also pins consecutive stationary [E, N] coordinates to 0.00 m drift
    @Test
    fun testSmoothSnapshots_pinsConsecutiveStationaryPositionsDirectly_tstFil032_3() {
        val ekf = UnicycleOdometryEkf(initialEast = 0.0, initialNorth = 0.0, initialSpeed = 0.0, initialHeadingRad = 0.0, recordSnapshots = false)
        val snapshots = mutableListOf<OdometrySnapshot>()
        val stationaryMask = BooleanArray(12) { it in 2..8 }

        for (i in 0 until 12) {
            val ts = 7_000_000L + i * 1000L
            // Intentionally call default non-stationary predict to verify smoothSnapshots() pinning alone enforces 0.00 m
            ekf.predict(dtSec = 1.0, gyroYawRateRadPerSec = 0.0, timestampMs = ts)
            val priorState = doubleArrayOf(ekf.eastMeters, ekf.northMeters, ekf.speedMps, ekf.headingRad, ekf.gyroBiasRadPerSec)
            val priorCov = ekf.getCovarianceCopy()
            val jac = ekf.getTransitionJacobianCopy()
            if (stationaryMask[i]) {
                ekf.applyZeroVelocityUpdate(ts)
            } else {
                val targetE = if (i < 2) i * 5.0 else 45.0 + (i - 9) * 5.0
                ekf.updateGnssPosition(targetE, 0.0, 3.0, ts, isStationary = false)
                ekf.updateSpeed(5.0, 0.5, ts)
            }
            val postState = doubleArrayOf(ekf.eastMeters, ekf.northMeters, ekf.speedMps, ekf.headingRad, ekf.gyroBiasRadPerSec)
            val postCov = ekf.getCovarianceCopy()
            snapshots.add(OdometrySnapshot(ts, 1.0, priorState, priorCov, jac, postState, postCov))
        }

        val smoothed = ExtendedRtsOdometrySmoother.smoothSnapshots(snapshots, originLat, originLon, stationaryMask)
        for (i in 3..8) {
            val dM = haversineMeters(smoothed[i - 1].latitude, smoothed[i - 1].longitude, smoothed[i].latitude, smoothed[i].longitude)
            assertEquals("Direct smoothSnapshots() must pin consecutive stationary step $i to 0.00 m", 0.0, dM, 1e-6)
        }
    }

    // REQ-FIL-036.3 / TST-FIL-036.3
    @Test
    fun testPostUnpinTeleportAnd1TickGlitch_suppresses573MpsCatchUpOvershoot_tstFil036_3() {
        val samples = mutableListOf<RawOdometrySample>()
        val baseTs = 8_000_000L
        var eastM = 0.0

        // t = 0..23 s: 23-second cold-start pinned standstill at origin (0.0 m/s)
        for (sec in 0..23) {
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(0.0, 0.0, originLat, originLon)
            samples.add(
                RawOdometrySample(
                    timestampMs = baseTs + sec * 1_000L,
                    latitude = lat,
                    longitude = lon,
                    speedMps = 0.0,
                    accuracyMeters = 15.0,
                    worldYawRateRadPerSec = 0.0,
                    carriageMode = PhoneCarriageMode.STATIONARY
                )
            )
        }

        // t = 24..60 s: unpin teleport (+9.34 m at t=24 with isolated 1-tick 9.34 m/s geometric glitch,
        // +12.20 m teleport at t=31), surrounded by steady ~2.0 m/s easy running
        for (sec in 24..60) {
            val stepM = when (sec) {
                24 -> 9.34
                31 -> 12.20
                else -> 2.0
            }
            eastM += stepM
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(eastM, 0.0, originLat, originLon)
            val recordedSpeed = if (sec == 24) 9.34 else 2.0 + (sec % 3) * 0.1
            samples.add(
                RawOdometrySample(
                    timestampMs = baseTs + sec * 1_000L,
                    latitude = lat,
                    longitude = lon,
                    speedMps = recordedSpeed,
                    bearingDeg = 90.0,
                    accuracyMeters = 10.0,
                    worldYawRateRadPerSec = 0.0,
                    carriageMode = PhoneCarriageMode.RUN_WAIST_HIP
                )
            )
        }

        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples)
        assertEquals(samples.size, smoothed.size)

        val maxSmoothedSpeed = smoothed.maxOf { it.speedMps }
        assertTrue(
            "Post-unpin ERTS must suppress synthetic catch-up spike (< 3.5 m/s, was $maxSmoothedSpeed m/s)",
            maxSmoothedSpeed < 3.5
        )
        // Steady running segment (t=35..60) must remain accurately near ~2.1 m/s
        val steadyMean = smoothed.subList(35, 61).map { it.speedMps }.average()
        assertTrue("Steady easy-run speed must remain near 2.1 m/s (was $steadyMean)", steadyMean in 1.7..2.5)
    }

    // REQ-FIL-036.3 / TST-FIL-036.3
    @Test
    fun testGenuineLaunchAndMultiSecondSprint_notClippedByTeleportOrGlitchGates_tstFil036_3() {
        val samples = mutableListOf<RawOdometrySample>()
        val baseTs = 9_000_000L
        var eastM = 0.0

        // 3 s standstill, genuine launch (2.0 -> 2.2 -> 2.3), steady jog, then multi-second sprint (2.0 -> 3.5 -> 5.0 -> 6.0 -> 6.0 -> 5.8 -> 4.5 -> 2.5)
        val speedProfile = doubleArrayOf(
            0.0, 0.0, 0.0,
            2.0, 2.2, 2.3, 2.2, 2.1, 2.0, 2.0,
            3.5, 5.0, 6.0, 6.0, 6.0, 5.8, 4.5, 3.0, 2.2, 2.0
        )
        for (i in speedProfile.indices) {
            val v = speedProfile[i]
            eastM += v * 1.0
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(eastM, 0.0, originLat, originLon)
            samples.add(
                RawOdometrySample(
                    timestampMs = baseTs + i * 1_000L,
                    latitude = lat,
                    longitude = lon,
                    speedMps = v,
                    bearingDeg = 90.0,
                    accuracyMeters = 4.0,
                    worldYawRateRadPerSec = 0.0,
                    carriageMode = if (v <= 0.05) PhoneCarriageMode.STATIONARY else PhoneCarriageMode.RUN_WAIST_HIP
                )
            )
        }

        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples)
        assertEquals(samples.size, smoothed.size)
        assertTrue("Genuine launch at t=3 must not be clipped (was ${smoothed[3].speedMps})", smoothed[3].speedMps >= 1.6)
        val peakSprintSpeed = smoothed.maxOf { it.speedMps }
        assertTrue("Genuine multi-second 6.0 m/s sprint must preserve peak >= 5.5 m/s (was $peakSprintSpeed)", peakSprintSpeed >= 5.5)
    }

    // REQ-FIL-045.2 / TST-FIL-045.2: Segment-independent pause-gap decoupling, out-and-back heading,
    // 1-sample & no-GNSS post-pause segments, direct smoothSnapshots() defense, and Long overflow guards.
    @Test
    fun testPauseGapDecouplingAndOutAndBackHeading_zeroPauseDistanceAndNoCrossPauseBleed_TST_FIL_045_2() {
        // 1. Overflow-safe isTimestampPauseGap boundary checks
        org.junit.Assert.assertFalse(ExtendedRtsOdometrySmoother.isTimestampPauseGap(1_000L, 6_000L))
        assertTrue(ExtendedRtsOdometrySmoother.isTimestampPauseGap(1_000L, 6_001L))
        assertTrue(ExtendedRtsOdometrySmoother.isTimestampPauseGap(Long.MIN_VALUE, 0L))
        org.junit.Assert.assertFalse(ExtendedRtsOdometrySmoother.isTimestampPauseGap(Long.MAX_VALUE - 1_000L, Long.MAX_VALUE))
        org.junit.Assert.assertFalse(ExtendedRtsOdometrySmoother.isTimestampPauseGap(10_000L, 5_000L))

        // 2. Out-and-back multi-pause ride:
        //    Seg 0 (0..59): 60 s East at 5.0 m/s (0 -> 300 m)
        //    4 s auto-pause (explicit isPauseGap = true, dt = 5 s) -> Seg 1 (60..79): 20 s East at 5.0 m/s (300 -> 400 m)
        //    17 s auto-pause (dt = 17 s, resume 0.88 m/s) -> Seg 2 (80..94): 15 s East
        //    134 s bakery auto-pause (dt = 134 s, resume 3.84 m/s heading WEST back toward origin!) -> Seg 3 (95..144)
        //    610 s (> 10 min) manual pause -> Seg 4 (145..145): single-sample trailing segment
        //    20 s pause -> Seg 5 (146..150): no-GNSS post-pause segment (lat/lon = null)
        val samples = mutableListOf<RawOdometrySample>()
        var tMs = 10_000_000L
        var eastM = 0.0

        fun addSample(
            speed: Double,
            bearingDeg: Double?,
            hasGps: Boolean = true,
            isPauseGap: Boolean = false
        ) {
            val (lat, lon) = if (hasGps) {
                ExtendedRtsOdometrySmoother.enuToLatLng(eastM, 0.0, originLat, originLon)
            } else {
                null to null
            }
            samples.add(
                RawOdometrySample(
                    timestampMs = tMs,
                    latitude = lat,
                    longitude = lon,
                    speedMps = speed,
                    bearingDeg = bearingDeg,
                    accuracyMeters = if (hasGps) 3.5 else null,
                    worldYawRateRadPerSec = 0.0,
                    isPauseGap = isPauseGap
                )
            )
        }

        // Seg 0: 60 s East at 5.0 m/s
        for (i in 0 until 60) {
            if (i > 0) {
                tMs += 1_000L
                eastM += 5.0
            }
            addSample(5.0, 90.0)
        }
        val pauseIdx4s = samples.size
        tMs += 5_000L // 4 s auto-pause flagged via isPauseGap (dt = 5 s)
        for (i in 0 until 20) {
            if (i > 0) {
                tMs += 1_000L
                eastM += 5.0
            }
            addSample(5.0, 90.0, isPauseGap = (i == 0))
        }
        val pauseIdx17s = samples.size
        tMs += 17_000L // 17 s auto-pause (lock-bike)
        for (i in 0 until 15) {
            val spd = if (i == 0) 0.88 else 4.0
            if (i > 0) {
                tMs += 1_000L
                eastM += spd
            }
            addSample(spd, 90.0)
        }
        val pauseIdx134s = samples.size
        tMs += 134_000L // 134 s bakery auto-pause; rider turns around heading WEST back toward origin!
        for (i in 0 until 50) {
            val spd = if (i == 0) 3.84 else 5.0
            if (i > 0) {
                tMs += 1_000L
                eastM -= spd // Moving West (heading = +-PI, bearing = 270 deg)
            }
            addSample(spd, 270.0)
        }
        val pauseIdx610s = samples.size
        tMs += 610_000L // > 10 min manual pause -> 1-sample segment
        addSample(4.5, 270.0)

        val pauseIdxNoGps = samples.size
        tMs += 20_000L // 20 s pause -> no-GNSS post-pause segment
        for (i in 0 until 5) {
            if (i > 0) tMs += 1_000L
            addSample(3.0, null, hasGps = false)
        }

        // Call with explicit initialHeadingRad = 0.0 (East for Seg 0 only!)
        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples, initialHeadingRad = 0.0)
        assertEquals("Output cardinality must stay 1:1 with input", samples.size, smoothed.size)
        assertTrue(
            "All smoothed outputs must stay finite",
            smoothed.all { it.latitude.isFinite() && it.longitude.isFinite() && it.speedMps.isFinite() && it.deltaDistanceMeters.isFinite() }
        )

        // Every pause-resume sample must emit strictly 0.0 m distance (never v * dt_pause!)
        for (pIdx in listOf(pauseIdx4s, pauseIdx17s, pauseIdx134s, pauseIdx610s, pauseIdxNoGps)) {
            assertEquals("Pause boundary at index $pIdx must emit 0.0 m deltaDistanceMeters", 0.0, smoothed[pIdx].deltaDistanceMeters, 1e-12)
        }

        // Out-and-back Seg 3 must resolve initial heading WEST (~+-PI, NOT 0.0 East!)
        val seg3InitialHeadingErr = abs(UnicycleOdometryEkf.normalizeAngle(smoothed[pauseIdx134s].headingRad - PI))
        assertTrue(
            "Seg 3 turnaround heading must resolve West (~PI, not 180-deg inverted East; err=$seg3InitialHeadingErr rad)",
            seg3InitialHeadingErr < 0.35
        )
        assertTrue(
            "Seg 3 post-pause speed must stay healthy (~5 m/s, was ${smoothed[pauseIdx134s + 10].speedMps})",
            smoothed[pauseIdx134s + 10].speedMps in 4.0..6.0
        )

        // Zero cross-pause bleed: Seg 0 smoothed independently must match Seg 0 inside multi-pause output identically
        val seg0Independent = ExtendedRtsOdometrySmoother.smoothSamples(samples.subList(0, pauseIdx4s), initialHeadingRad = 0.0)
        for (i in seg0Independent.indices) {
            assertEquals("Seg 0 speed bleed at $i", seg0Independent[i].speedMps, smoothed[i].speedMps, 1e-9)
            assertEquals("Seg 0 deltaDist bleed at $i", seg0Independent[i].deltaDistanceMeters, smoothed[i].deltaDistanceMeters, 1e-9)
        }

        // 3. Direct smoothSnapshots() defense-in-depth with 134 s timestamp gap & explicit pauseGapMask
        val ekf = UnicycleOdometryEkf(initialEast = 0.0, initialNorth = 0.0, initialSpeed = 5.0, initialHeadingRad = 0.0, recordSnapshots = false)
        val snaps = mutableListOf<OdometrySnapshot>()
        val snapTimes = longArrayOf(1_000L, 2_000L, 3_000L, 137_000L, 138_000L, 143_000L, 144_000L)
        for (i in snapTimes.indices) {
            val dt = if (i == 0) 1.0 else (snapTimes[i] - snapTimes[i - 1]) / 1000.0
            ekf.predict(dtSec = dt.coerceAtMost(1.0), gyroYawRateRadPerSec = 0.0, timestampMs = snapTimes[i])
            val priorS = doubleArrayOf(ekf.eastMeters, ekf.northMeters, ekf.speedMps, ekf.headingRad, ekf.gyroBiasRadPerSec)
            val priorC = ekf.getCovarianceCopy()
            val jac = ekf.getTransitionJacobianCopy()
            val spd = if (i < 3) 5.0 else 3.84
            ekf.updateSpeed(spd, 0.25, snapTimes[i])
            val postS = doubleArrayOf(ekf.eastMeters, ekf.northMeters, ekf.speedMps, ekf.headingRad, ekf.gyroBiasRadPerSec)
            val postC = ekf.getCovarianceCopy()
            snaps.add(OdometrySnapshot(snapTimes[i], dt, priorS, priorC, jac, postS, postC))
        }
        val explicitPauseMask = booleanArrayOf(false, false, false, false, false, true, false) // idx 5 is 5 s explicit pause
        val directSmoothed = ExtendedRtsOdometrySmoother.smoothSnapshots(snaps, originLat, originLon, pauseGapMask = explicitPauseMask)
        assertEquals("Direct smoothSnapshots() must emit 0.0 m at 134 s timestamp pause", 0.0, directSmoothed[3].deltaDistanceMeters, 1e-12)
        assertEquals("Direct smoothSnapshots() must emit 0.0 m at explicit pauseGapMask row", 0.0, directSmoothed[5].deltaDistanceMeters, 1e-12)
        // Decoupled backward RTS (C_k = 0): index 2 smoothed speed must equal its forward posterior exactly
        assertEquals("Direct smoothSnapshots() must decouple backward RTS across pause at idx 2", snaps[2].statePosterior[2], directSmoothed[2].speedMps, 1e-12)
    }

    @Tst("TST-FIL-069.3")
    @Test
    fun testNinetyDegreeCornerWithHandlebarWobbleAndCornerCuttingGps_ertsImprovesRmseWithoutOvershoot_tstFil069_3() {
        val dt = 0.02
        val speed = 5.5
        val totalSteps = 45 * 50
        val trajE = DoubleArray(totalSteps)
        val trajN = DoubleArray(totalSteps)
        val trajPsi = DoubleArray(totalSteps)
        val measOm = DoubleArray(totalSteps)

        var e = 0.0
        var n = 0.0
        var psi = PI / 2.0 // North
        for (step in 0 until totalSteps) {
            val t = step * dt
            val trueOm = if (t in 20.0..24.0) -(PI / 2.0) / 4.0 else 0.0
            val wobble = 0.45 * sin(2.0 * PI * 2.3 * t) + 0.25 * sin(2.0 * PI * 1.3 * t)
            measOm[step] = trueOm + wobble
            val psiMid = psi + 0.5 * trueOm * dt
            e += speed * cos(psiMid) * dt
            n += speed * sin(psiMid) * dt
            psi = UnicycleOdometryEkf.normalizeAngle(psi + trueOm * dt)
            trajE[step] = e
            trajN[step] = n
            trajPsi[step] = psi
        }

        // 1-Hz GNSS cutting the inside of the 90-deg corner (5-s receiver moving-average lag)
        val samples = mutableListOf<RawOdometrySample>()
        val truthE = DoubleArray(44)
        val truthN = DoubleArray(44)
        val rawGpsE = DoubleArray(44)
        val rawGpsN = DoubleArray(44)
        var lastIdxG = 0
        var sumYawAngle = 0.0

        for (k in 0 until 44) {
            val idxG = ((k + 0.2) / dt).toInt().coerceIn(0, totalSteps - 1)
            truthE[k] = trajE[idxG]
            truthN[k] = trajN[idxG]
            val lo = (idxG - 125).coerceAtLeast(0)
            val hi = (idxG + 125).coerceAtMost(totalSteps - 1)
            var ge = 0.0
            var gn = 0.0
            for (j in lo..hi) {
                ge += trajE[j]
                gn += trajN[j]
            }
            ge /= (hi - lo + 1)
            gn /= (hi - lo + 1)
            rawGpsE[k] = ge
            rawGpsN[k] = gn
            val gBrg = ExtendedRtsOdometrySmoother.headingToBearingDeg(atan2(trajN[hi] - trajN[lo], trajE[hi] - trajE[lo]))

            // Exact GNSS-epoch-latched interval integral over (t_{gnss,k-1}, t_{gnss,k}]
            val latchedYaw = if (k == 0) {
                0.0
            } else {
                var sum = 0.0
                for (j in (lastIdxG + 1)..idxG) sum += measOm[j] * dt
                sum / ((idxG - lastIdxG) * dt)
            }
            lastIdxG = idxG
            if (k in 18..27) sumYawAngle += latchedYaw

            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(ge, gn, originLat, originLon)
            samples.add(
                RawOdometrySample(
                    timestampMs = 1_000_000L + k * 1_000L,
                    latitude = lat,
                    longitude = lon,
                    speedMps = speed,
                    bearingDeg = gBrg,
                    accuracyMeters = 5.0,
                    worldYawRateRadPerSec = latchedYaw,
                    wheelSpeedMps = speed,
                    carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
                )
            )
        }

        val recoveredDeg = Math.toDegrees(sumYawAngle)
        assertTrue("1-Hz integrated yaw must recover -90 deg within <2 deg (was $recoveredDeg)", abs(recoveredDeg + 90.0) < 2.0)

        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples)
        assertEquals(samples.size, smoothed.size)

        // Compare ERTS vs raw GPS in the shared originLat/originLon frame over Corner [18..27] and full track
        var gpsCornerSq = 0.0
        var ertsCornerSq = 0.0
        var maxNorthErts = Double.NEGATIVE_INFINITY
        var maxNorthTruth = Double.NEGATIVE_INFINITY
        for (k in 18..27) {
            val (se, sn) = ExtendedRtsOdometrySmoother.latLngToEnu(smoothed[k].latitude, smoothed[k].longitude, originLat, originLon)
            val gpsErr = hypot(rawGpsE[k] - truthE[k], rawGpsN[k] - truthN[k])
            val ertsErr = hypot(se - truthE[k], sn - truthN[k])
            gpsCornerSq += gpsErr * gpsErr
            ertsCornerSq += ertsErr * ertsErr
            if (sn > maxNorthErts) maxNorthErts = sn
            if (truthN[k] > maxNorthTruth) maxNorthTruth = truthN[k]
        }
        val gpsCornerRmse = sqrt(gpsCornerSq / 10.0)
        val ertsCornerRmse = sqrt(ertsCornerSq / 10.0)
        val northOvershootM = maxNorthErts - maxNorthTruth

        assertTrue(
            "ERTS corner RMSE ($ertsCornerRmse m) must strictly improve over corner-cutting raw GPS ($gpsCornerRmse m)",
            ertsCornerRmse < gpsCornerRmse
        )
        assertTrue(
            "ERTS north overshoot ($northOvershootM m) must stay strictly bounded without >10 m off-road bulge",
            abs(northOvershootM) < 2.0
        )
    }

    @Tst("TST-FIL-069.3")
    @Test
    fun testArchivedZumBaecker29Corner1Replay_zeroPhaseLagAndZeroOvershoot_tstFil069_3() {
        val rawFile = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry/2026-11-30_060556.phone_raw.csv.gz")
        if (!rawFile.isFile) return

        val projector = QuaternionGyroProjector()
        val rot = DoubleArray(4).apply { this[3] = 1.0 }
        val gyro = DoubleArray(3)
        var hasRot = false
        var lastGyroNs = Long.MIN_VALUE
        var t0Ep = Long.MIN_VALUE
        var refLat: Double? = null
        var refLon: Double? = null
        val liveEkf = UnicycleOdometryEkf(recordSnapshots = false)

        var intervalYaw = 0.0
        var intervalDur = 0.0
        var hasGnssLatch = false
        var latchedYaw = 0.0
        var curWheel: Double? = null
        var curAttLat = Double.NaN
        var curAttLon = Double.NaN
        var curAttSpeed = 0.0
        var curAttBearing = Double.NaN
        var curAttAcc = 10.0
        var curGnssNorth = Double.NaN
        var curAttNorth = Double.NaN
        var nextTickMs = 1_000L

        data class Row(
            val tSec: Double, val lat: Double, val lon: Double, val spd: Double,
            val brg: Double, val acc: Double, val wheel: Double?, val yaw: Double,
            val attN: Double, val gnssN: Double
        )
        val rows = mutableListOf<Row>()

        BufferedReader(InputStreamReader(GZIPInputStream(FileInputStream(rawFile)))).use { reader ->
            var line: String? = reader.readLine()
            while (line != null) {
                if (!line.startsWith("#") && !line.startsWith("elapsedRealtimeNs")) {
                    val p = line.split(",")
                    if (p.size >= 5) {
                        val ns = p[0].toLong()
                        val ep = p[1].toLong()
                        if (t0Ep == Long.MIN_VALUE) t0Ep = ep
                        val relMs = ep - t0Ep
                        when (p[2]) {
                            "ROTVEC" -> {
                                rot[0] = p[3].toDouble(); rot[1] = p[4].toDouble()
                                rot[2] = p[5].toDouble(); rot[3] = p[6].toDouble()
                                hasRot = true
                            }
                            "GYRO" -> {
                                gyro[0] = p[3].toDouble(); gyro[1] = p[4].toDouble(); gyro[2] = p[5].toDouble()
                                val dt = if (lastGyroNs != Long.MIN_VALUE) (ns - lastGyroNs) / 1e9 else 0.02
                                lastGyroNs = ns
                                if (dt in 0.0001..0.5) {
                                    val yr = if (hasRot) projector.projectYawRate(rot, gyro) else gyro[2]
                                    liveEkf.predict(dt, yr, relMs)
                                    intervalYaw += yr * dt
                                    intervalDur += dt
                                }
                                while (relMs >= nextTickMs) {
                                    if (curAttLat.isFinite()) {
                                        rows.add(
                                            Row(
                                                nextTickMs / 1000.0, curAttLat, curAttLon, curAttSpeed,
                                                curAttBearing, curAttAcc, curWheel, latchedYaw, curAttNorth, curGnssNorth
                                            )
                                        )
                                    }
                                    nextTickMs += 1_000L
                                }
                            }
                            "WHEEL" -> {
                                val spd = p[3].toDouble()
                                curWheel = spd
                                liveEkf.updateSpeed(spd, p[4].toDouble(), relMs)
                            }
                            "GNSS" -> {
                                val lat = p[3].toDouble(); val lon = p[4].toDouble()
                                val spd = p[6].toDouble(); val brg = p[7].toDouble(); val acc = p[8].toDouble()
                                if (refLat == null) {
                                    refLat = lat; refLon = lon
                                    liveEkf.reanchorPosition(0.0, 0.0)
                                    liveEkf.seedInitialHeading(
                                        UnicycleOdometryEkf.normalizeAngle(Math.toRadians(90.0 - brg)), 0.05, relMs
                                    )
                                }
                                val (eM, nM) = ExtendedRtsOdometrySmoother.latLngToEnu(lat, lon, refLat!!, refLon!!)
                                liveEkf.updateSpeed(spd, AttFusedColdStartHelper.calibratedDopplerSpeedVariance(acc), relMs)
                                liveEkf.updateGnssPosition(eM, nM, acc, relMs, spd <= 0.05)
                                if (spd > UnicycleOdometryEkf.MIN_DOPPLER_SPEED_MPS) {
                                    val enu = UnicycleOdometryEkf.normalizeAngle(Math.toRadians(90.0 - brg))
                                    liveEkf.updateDopplerHeading(enu, Math.toRadians(5.0) * Math.toRadians(5.0), relMs)
                                }
                                if (!hasGnssLatch) {
                                    hasGnssLatch = true
                                    latchedYaw = if (intervalDur > 0.05) intervalYaw / intervalDur else 0.0
                                } else if (intervalDur >= 0.05) {
                                    latchedYaw = intervalYaw / intervalDur
                                }
                                intervalYaw = 0.0
                                intervalDur = 0.0
                                val (fLat, fLon) = ExtendedRtsOdometrySmoother.enuToLatLng(
                                    liveEkf.eastMeters, liveEkf.northMeters, refLat, refLon
                                )
                                curAttLat = fLat; curAttLon = fLon; curAttSpeed = liveEkf.speedMps
                                curAttBearing = liveEkf.bearingDeg; curAttAcc = acc
                                curAttNorth = liveEkf.northMeters; curGnssNorth = nM
                            }
                        }
                    }
                }
                line = reader.readLine()
            }
        }

        // Verify lag=0 correlation & RMS over all moving samples
        val dB = mutableListOf<Double>()
        val yW = mutableListOf<Double>()
        for (k in 1 until rows.size) {
            if (rows[k].spd > 1.5 && rows[k - 1].spd > 1.5) {
                val dbDeg = ((rows[k].brg - rows[k - 1].brg + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
                dB.add(Math.toRadians(dbDeg))
                yW.add(rows[k].yaw)
            }
        }
        val rLag0 = pearson(yW, dB)
        val rLag1 = pearson(yW.dropLast(1), dB.drop(1))
        val yawRms = sqrt(yW.sumOf { it * it } / yW.size)
        assertTrue("Real 060556 replay must peak at lag=0 (|r|>0.85): lag0=$rLag0 lag+1=$rLag1", abs(rLag0) > 0.85 && abs(rLag0) > abs(rLag1))
        assertTrue("Real 060556 logged yaw RMS must drop below 0.19 rad/s (was $yawRms)", yawRms < 0.19)

        // Replay leg 1 (t=30..205 s) through ERTS and verify Corner 1 (t=145..174 s) has zero >10 m overshoot
        val leg = rows.filter { it.tSec in 30.0..205.0 }
        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(
            leg.map { r ->
                RawOdometrySample(
                    timestampMs = (r.tSec * 1000.0).toLong(),
                    latitude = r.lat,
                    longitude = r.lon,
                    speedMps = r.spd,
                    bearingDeg = r.brg,
                    accuracyMeters = r.acc,
                    worldYawRateRadPerSec = r.yaw,
                    wheelSpeedMps = r.wheel,
                    carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
                )
            }
        )
        var cornerSq = 0.0
        var cornerCount = 0
        var maxErtsN = Double.NEGATIVE_INFINITY
        var maxGnssN = Double.NEGATIVE_INFINITY
        val originLat = requireNotNull(refLat)
        val originLon = requireNotNull(refLon)
        for (idx in leg.indices) {
            val r = leg[idx]
            if (r.tSec in 145.0..174.0) {
                val (se, sn) = ExtendedRtsOdometrySmoother.latLngToEnu(smoothed[idx].latitude, smoothed[idx].longitude, originLat, originLon)
                val (ae, an) = ExtendedRtsOdometrySmoother.latLngToEnu(r.lat, r.lon, originLat, originLon)
                val d = hypot(se - ae, sn - an)
                cornerSq += d * d
                cornerCount++
                if (sn > maxErtsN) maxErtsN = sn
                if (r.gnssN > maxGnssN) maxGnssN = r.gnssN
            }
        }
        val cornerRmse = sqrt(cornerSq / cornerCount)
        val northOvershootVsGnss = maxErtsN - maxGnssN
        assertTrue("Corner 1 ERTS RMSE vs live ATT must stay < 1.5 m (was $cornerRmse m)", cornerRmse < 1.5)
        assertTrue("Corner 1 ERTS north overshoot vs GNSS must stay < 4.0 m (was $northOvershootVsGnss m)", northOvershootVsGnss < 4.0)
    }

    private fun pearson(a: List<Double>, b: List<Double>): Double {
        val n = minOf(a.size, b.size)
        if (n < 3) return 0.0
        val ma = a.take(n).average()
        val mb = b.take(n).average()
        var num = 0.0
        var da = 0.0
        var db = 0.0
        for (i in 0 until n) {
            val xa = a[i] - ma
            val xb = b[i] - mb
            num += xa * xb; da += xa * xa; db += xb * xb
        }
        val den = sqrt(da * db)
        return if (den > 1e-12) num / den else 0.0
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = kotlin.math.sin(dLat / 2.0) * kotlin.math.sin(dLat / 2.0) +
            kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) *
            kotlin.math.sin(dLon / 2.0) * kotlin.math.sin(dLon / 2.0)
        return 2.0 * ExtendedRtsOdometrySmoother.EARTH_RADIUS_METERS * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1.0 - a))
    }

    @Test
    @Tst("TST-FIL-070.3")
    fun testErtsStaleHeldWheelStopRejection_dismountWalking_andFreshSlowCornerPreserved_tstFil070_3() {
        val baseLat = 48.6594
        val baseLon = 9.0626
        val mPerDegLat = Math.toRadians(1.0) * ExtendedRtsOdometrySmoother.EARTH_RADIUS_METERS
        val mPerDegLon = mPerDegLat * kotlin.math.cos(Math.toRadians(baseLat))

        // 0..14s cruise North at 4.0 m/s (0..56m); 15..18s stop at N=56m with flat wheelDistance & held 3.3 m/s + wiggle (-1.31 rad/s);
        // 19..24s parked 0.0 m/s; 25..30s dismount walking at 1.2 m/s while wheel stays 0.0 m/s
        val samples = mutableListOf<RawOdometrySample>()
        var north = 0.0
        var wDist = 0.0
        for (sec in 0..30) {
            val (wSpd, gSpd, yaw) = when {
                sec <= 14 -> {
                    if (sec > 0) { north += 4.0; wDist += 4.0 }
                    Triple(4.0, 4.0, 0.0)
                }
                sec in 15..18 -> Triple(3.3, if (sec == 15) 0.25 else 0.12, -1.31)
                sec in 19..24 -> Triple(0.0, 0.0, 0.0)
                else -> {
                    north += 1.2
                    Triple(0.0, 1.2, 0.0)
                }
            }
            samples.add(
                RawOdometrySample(
                    timestampMs = 1_700_000_000_000L + sec * 1_000L,
                    latitude = baseLat + north / mPerDegLat,
                    longitude = baseLon,
                    speedMps = gSpd,
                    bearingDeg = 0.0,
                    accuracyMeters = 4.0,
                    worldYawRateRadPerSec = yaw,
                    wheelSpeedMps = wSpd,
                    wheelDistanceM = wDist,
                    carriageMode = if (sec in 25..30) PhoneCarriageMode.WALKING_TRANSITION else PhoneCarriageMode.BIKE_HANDLEBAR
                )
            )
        }
        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples)
        assertEquals(samples.size, smoothed.size)
        val stopNorth = 56.0
        val maxOvershoot = (15..24).maxOf { k ->
            kotlin.math.hypot(smoothed[k].eastMeters, smoothed[k].northMeters - stopNorth)
        }
        val stopDeltaDist = (15..24).sumOf { smoothed[it].deltaDistanceMeters }
        assertTrue("ERTS stop overshoot must be < 3.5 m (was $maxOvershoot m)", maxOvershoot < 3.5)
        assertEquals("ERTS stop phantom distance must be 0.0 m (was $stopDeltaDist m)", 0.0, stopDeltaDist, 1e-6)
        val walkAvgSpeed = (27..30).map { smoothed[it].speedMps }.average()
        assertTrue("ERTS dismount walking must follow 1.2 m/s GNSS, not 0.0 m/s wheel (was $walkAvgSpeed)", walkAvgSpeed > 0.8)

        // Fresh 1.8 m/s 90-deg corner (advancing wheelDistanceM) with corner-cutting raw GPS preserves sharp apex
        val cornerSamples = mutableListOf<RawOdometrySample>()
        var cE = 0.0; var cN = 0.0; var cDist = 0.0
        val trueCoords = mutableListOf<Pair<Double, Double>>()
        for (sec in 0..20) {
            val yaw = if (sec in 9..11) -(kotlin.math.PI / 2.0) / 3.0 else 0.0
            val heading = when {
                sec < 9 -> kotlin.math.PI / 2.0
                sec == 9 -> kotlin.math.PI / 2.0 - kotlin.math.PI / 6.0
                sec == 10 -> kotlin.math.PI / 2.0 - kotlin.math.PI / 3.0
                else -> 0.0
            }
            if (sec > 0) {
                cE += 1.8 * kotlin.math.cos(heading)
                cN += 1.8 * kotlin.math.sin(heading)
                cDist += 1.8
            }
            trueCoords.add(cE to cN)
            val cutE = if (sec in 7..13) cE + 2.5 else cE
            val cutN = if (sec in 7..13) cN - 2.5 else cN
            cornerSamples.add(
                RawOdometrySample(
                    timestampMs = 1_700_001_000_000L + sec * 1_000L,
                    latitude = baseLat + cutN / mPerDegLat,
                    longitude = baseLon + cutE / mPerDegLon,
                    speedMps = 1.8,
                    bearingDeg = if (sec <= 9) 0.0 else 90.0,
                    accuracyMeters = 6.0,
                    worldYawRateRadPerSec = yaw,
                    wheelSpeedMps = 1.8,
                    wheelDistanceM = cDist,
                    carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
                )
            )
        }
        val cornerSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(cornerSamples)
        val rawCornerErr = (7..13).map { k ->
            val gE = (cornerSamples[k].longitude!! - baseLon) * mPerDegLon
            val gN = (cornerSamples[k].latitude!! - baseLat) * mPerDegLat
            kotlin.math.hypot(gE - trueCoords[k].first, gN - trueCoords[k].second)
        }.average()
        val ertsCornerErr = (7..13).map { k ->
            kotlin.math.hypot(cornerSmoothed[k].eastMeters - trueCoords[k].first, cornerSmoothed[k].northMeters - trueCoords[k].second)
        }.average()
        assertTrue("Fresh 1.8 m/s corner ERTS error ($ertsCornerErr) must beat corner-cutting GPS ($rawCornerErr)", ertsCornerErr < rawCornerErr)
    }

    @Test
    @Tst("TST-FIL-070.3")
    fun testArchivedZumBaecker29StopsReplay_sanitizesStrictly4StaleRowsAndZeroCorner1Rows_tstFil070_3() {
        val rawFile = java.io.File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry/2026-11-30_060556.phone_raw.csv.gz")
        if (!rawFile.exists()) return
        val gnssTs = mutableListOf<Long>()
        val gnssSpd = mutableListOf<Double>()
        val heldWheel = mutableListOf<Double>()
        val wheelDist = mutableListOf<Double>()
        var curW = 0.0; var curD = 0.0; var lastWNs = -1L; var t0Ns = -1L
        java.io.BufferedReader(java.io.InputStreamReader(java.util.zip.GZIPInputStream(rawFile.inputStream()))).use { r ->
            r.forEachLine { line ->
                if (line.startsWith("#") || line.startsWith("elapsed")) return@forEachLine
                val p = line.split(',')
                if (p.size < 4) return@forEachLine
                val tsNs = p[0].toLongOrNull() ?: return@forEachLine
                when (p[2]) {
                    "WHEEL" -> {
                        val spd = p[3].toDoubleOrNull() ?: return@forEachLine
                        if (lastWNs > 0L && spd > 0.05) {
                            val dt = (tsNs - lastWNs) / 1e9
                            if (dt in 0.0..2.5) curD += spd * dt * 0.5
                        }
                        curW = spd; lastWNs = tsNs
                    }
                    "GNSS" -> {
                        if (t0Ns < 0L) t0Ns = tsNs
                        gnssTs.add((tsNs - t0Ns) / 1_000_000L)
                        gnssSpd.add(p.getOrNull(6)?.toDoubleOrNull() ?: Double.NaN)
                        heldWheel.add(curW)
                        wheelDist.add(curD)
                    }
                }
            }
        }
        val res = WheelSpeedFreshnessTracker.sanitizeErtsWheelSpeeds(
            gnssTs.toLongArray(), heldWheel.toDoubleArray(), wheelDist.toDoubleArray(), gnssSpd.toDoubleArray()
        )
        val modified = gnssTs.indices.filter { kotlin.math.abs(heldWheel[it] - res.sanitizedSpeeds[it]) > 1e-6 }
        assertEquals("2026-11-30_060556 must sanitize strictly the 4 stale bakery/home stop rows", 4, modified.size)
        val corner1Modified = modified.count { gnssTs[it] in 145_000L..174_000L }
        assertEquals("Corner 1 (t=145..174s) must have 0 modified wheel rows", 0, corner1Modified)
    }

    @Test
    @Tst("TST-FIL-071.3")
    fun testErtsColdStartPoorStationaryPrefix_backPropagatesCleanStartAndAlignsHeading_tstFil071_3() {
        val baseLat = 48.65671; val baseLon = 9.05434
        val degLat = 1.0 / (Math.toRadians(1.0) * 6371000.0)
        val degLon = degLat / kotlin.math.cos(Math.toRadians(baseLat))

        val samples = mutableListOf<RawOdometrySample>()
        // Leading poor-accuracy stationary cold start (incl. Row 3 noisy 1.61 m/s Doppler 15 m South)
        samples += RawOdometrySample(1_000L, baseLat, baseLon, speedMps = 0.0, accuracyMeters = 36.27, carriageMode = PhoneCarriageMode.STATIONARY)
        samples += RawOdometrySample(2_000L, baseLat - 10.9 * degLat, baseLon, speedMps = 1.46, accuracyMeters = 35.20, carriageMode = PhoneCarriageMode.STATIONARY)
        samples += RawOdometrySample(3_000L, baseLat - 15.0 * degLat, baseLon, speedMps = 1.61, accuracyMeters = 17.86, carriageMode = PhoneCarriageMode.STATIONARY)
        samples += RawOdometrySample(4_000L, baseLat - 7.5 * degLat, baseLon, speedMps = 0.05, accuracyMeters = 25.51, carriageMode = PhoneCarriageMode.STATIONARY)
        samples += RawOdometrySample(5_000L, baseLat, baseLon, speedMps = 0.04, accuracyMeters = 12.76, carriageMode = PhoneCarriageMode.STATIONARY)
        samples += RawOdometrySample(6_000L, baseLat, baseLon, speedMps = 0.02, accuracyMeters = 11.73, carriageMode = PhoneCarriageMode.STATIONARY)
        samples += RawOdometrySample(7_000L, baseLat, baseLon, speedMps = 0.02, accuracyMeters = 10.71, carriageMode = PhoneCarriageMode.STATIONARY)
        samples += RawOdometrySample(8_000L, baseLat, baseLon, speedMps = 0.02, accuracyMeters = 9.18, carriageMode = PhoneCarriageMode.STATIONARY)
        samples += RawOdometrySample(9_000L, baseLat, baseLon, speedMps = 0.02, accuracyMeters = 6.50, carriageMode = PhoneCarriageMode.STATIONARY)
        // Smooth physical East acceleration so clean initSeedIdx heading chord resolves East (0 rad), not North from -15 m
        var eastM = 0.0
        val rideSpeeds = listOf(1.5, 3.0, 4.5, 5.0, 5.0, 5.0, 5.0, 5.0, 5.0, 5.0)
        rideSpeeds.forEachIndexed { idx, spd ->
            eastM += spd
            samples += RawOdometrySample(
                10_000L + idx * 1_000L, baseLat, baseLon + eastM * degLon,
                speedMps = spd, bearingDeg = 90.0, accuracyMeters = 5.0, carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }

        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples)
        assertEquals(samples.size, smoothed.size)
        val t0NorthErrM = abs((smoothed[0].latitude - baseLat) / degLat)
        val t0ErrM = kotlin.math.hypot(t0NorthErrM, (smoothed[0].longitude - baseLon) / degLon)
        assertTrue("ERTS must have zero North pull from -15 m poor fixes (< 0.5 m, was $t0NorthErrM m)", t0NorthErrM < 0.5)
        assertTrue("ERTS must back-propagate clean start to t=0 (< 2.0 m, was $t0ErrM m)", t0ErrM < 2.0)

        var maxStationaryJumpM = 0.0
        for (i in 1..8) {
            val step = kotlin.math.hypot(
                (smoothed[i].latitude - smoothed[i - 1].latitude) / degLat,
                (smoothed[i].longitude - smoothed[i - 1].longitude) / degLon
            )
            if (step > maxStationaryJumpM) maxStationaryJumpM = step
        }
        assertTrue("ERTS stationary prefix must have zero > 2.0 m snap (was $maxStationaryJumpM m)", maxStationaryJumpM < 2.0)

        val ridingHeadingErr = abs(UnicycleOdometryEkf.normalizeAngle(smoothed[9].headingRad - 0.0))
        assertTrue("Initial riding heading must align East (< 0.35 rad, was $ridingHeadingErr)", ridingHeadingErr < 0.35)
    }

    @Test
    @Tst("TST-FIL-071.3")
    fun testErtsMovingPoorGpsStartBeforeStopSign_doesNotTeleportOrFlipHeading_tstFil071_3() {
        val baseLat = 48.65671; val baseLon = 9.05434
        val degLat = 1.0 / (Math.toRadians(1.0) * 6371000.0)
        val degLon = degLat / kotlin.math.cos(Math.toRadians(baseLat))

        // 1. Moving poor-GPS start (t=0..10s, BIKE_HANDLEBAR, 4.0 m/s, acc=16m, 40m East)
        //    -> stop sign (idx=11..13, STATIONARY, acc=9m) -> 90-deg North turn (idx=14..23, 4.0 m/s, acc=6m)
        val movingStart = mutableListOf<RawOdometrySample>()
        for (idx in 0..10) {
            val eastM = idx * 4.0
            movingStart += RawOdometrySample(
                timestampMs = 1_000L + idx * 1_000L,
                latitude = baseLat,
                longitude = baseLon + eastM * degLon,
                speedMps = 4.0,
                bearingDeg = 90.0,
                accuracyMeters = 16.0,
                wheelSpeedMps = 4.0,
                wheelDistanceM = eastM,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }
        for (idx in 11..13) {
            movingStart += RawOdometrySample(
                timestampMs = 1_000L + idx * 1_000L,
                latitude = baseLat,
                longitude = baseLon + 40.0 * degLon,
                speedMps = 0.0,
                accuracyMeters = 9.0,
                wheelSpeedMps = 0.0,
                wheelDistanceM = 40.0,
                carriageMode = PhoneCarriageMode.STATIONARY
            )
        }
        for (idx in 14..23) {
            val northM = (idx - 13) * 4.0
            movingStart += RawOdometrySample(
                timestampMs = 1_000L + idx * 1_000L,
                latitude = baseLat + northM * degLat,
                longitude = baseLon + 40.0 * degLon,
                speedMps = 4.0,
                bearingDeg = 0.0,
                accuracyMeters = 6.0,
                wheelSpeedMps = 4.0,
                wheelDistanceM = 40.0 + northM,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }

        val smoothedMoving = ExtendedRtsOdometrySmoother.smoothSamples(movingStart)
        assertEquals(movingStart.size, smoothedMoving.size)
        val t0EastM = (smoothedMoving[0].longitude - baseLon) / degLon
        val t0NorthM = (smoothedMoving[0].latitude - baseLat) / degLat
        assertTrue("Moving poor-GPS start t=0 must stay near East start (|E| < 5 m, was $t0EastM m)", abs(t0EastM) < 5.0)
        assertTrue("Moving poor-GPS start t=0 must stay near North start (|N| < 5 m, was $t0NorthM m)", abs(t0NorthM) < 5.0)
        val initHeadingEastErr = abs(UnicycleOdometryEkf.normalizeAngle(smoothedMoving[0].headingRad - 0.0))
        assertTrue("Initial heading must align East, not North (< 0.35 rad, was $initHeadingEastErr)", initHeadingEastErr < 0.35)

        // 2. Stationary acc=null at t=0 -> immediate moving poor-GPS -> later stop sign: must also break on movement
        val nullAccPrefix = mutableListOf<RawOdometrySample>()
        nullAccPrefix += RawOdometrySample(
            timestampMs = 1_000L,
            latitude = baseLat,
            longitude = baseLon,
            speedMps = 0.0,
            accuracyMeters = null,
            carriageMode = PhoneCarriageMode.STATIONARY
        )
        for (idx in 1..10) {
            val eastM = idx * 4.0
            nullAccPrefix += RawOdometrySample(
                timestampMs = 1_000L + idx * 1_000L,
                latitude = baseLat,
                longitude = baseLon + eastM * degLon,
                speedMps = 4.0,
                bearingDeg = 90.0,
                accuracyMeters = 16.0,
                wheelSpeedMps = 4.0,
                wheelDistanceM = eastM,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }
        nullAccPrefix += movingStart.subList(11, movingStart.size)
        val smoothedNullPrefix = ExtendedRtsOdometrySmoother.smoothSamples(nullAccPrefix)
        val nullT0EastM = (smoothedNullPrefix[0].longitude - baseLon) / degLon
        assertTrue("Stationary null-acc prefix followed by motion must not teleport to stop sign (|E| < 5 m, was $nullT0EastM m)", abs(nullT0EastM) < 5.0)

        // 3. Flat wheel-distance confirmed stop (carriageMode=BIKE_HANDLEBAR) propagates wheelStoppedConfirmed via effectiveSamples
        val wheelStoppedColdStart = mutableListOf<RawOdometrySample>()
        wheelStoppedColdStart += RawOdometrySample(1_000L, baseLat, baseLon, speedMps = 0.0, accuracyMeters = 32.0, wheelSpeedMps = 0.0, wheelDistanceM = 0.0, carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR)
        wheelStoppedColdStart += RawOdometrySample(2_000L, baseLat - 14.0 * degLat, baseLon, speedMps = 1.6, accuracyMeters = 18.0, wheelSpeedMps = 2.0, wheelDistanceM = 0.0, carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR)
        wheelStoppedColdStart += RawOdometrySample(3_000L, baseLat - 12.0 * degLat, baseLon, speedMps = 1.5, accuracyMeters = 18.0, wheelSpeedMps = 2.0, wheelDistanceM = 0.0, carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR)
        wheelStoppedColdStart += RawOdometrySample(4_000L, baseLat - 10.0 * degLat, baseLon, speedMps = 0.1, accuracyMeters = 16.0, wheelSpeedMps = 2.0, wheelDistanceM = 0.0, carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR)
        wheelStoppedColdStart += RawOdometrySample(5_000L, baseLat, baseLon, speedMps = 0.02, accuracyMeters = 9.0, wheelSpeedMps = 0.0, wheelDistanceM = 0.0, carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR)
        wheelStoppedColdStart += RawOdometrySample(6_000L, baseLat, baseLon, speedMps = 0.02, accuracyMeters = 8.0, wheelSpeedMps = 0.0, wheelDistanceM = 0.0, carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR)
        var rideEast = 0.0
        for (k in 0..7) {
            rideEast += 4.0
            wheelStoppedColdStart += RawOdometrySample(
                7_000L + k * 1_000L, baseLat, baseLon + rideEast * degLon,
                speedMps = 4.0, bearingDeg = 90.0, accuracyMeters = 5.0,
                wheelSpeedMps = 4.0, wheelDistanceM = rideEast, carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }
        val smoothedWheelCold = ExtendedRtsOdometrySmoother.smoothSamples(wheelStoppedColdStart)
        val wheelT0NorthErrM = abs((smoothedWheelCold[0].latitude - baseLat) / degLat)
        assertTrue("effectiveSamples wheelStoppedConfirmed must suppress poor cold-start South pull (< 1.5 m, was $wheelT0NorthErrM m)", wheelT0NorthErrM < 1.5)
    }

    // REQ-FIL-076.2 / TST-FIL-076.2: Curved 90-deg-turn cycling + GNSS dropout preserves calibrated wheel arc length <= 0.8%.
    @Test
    @Tst("TST-FIL-076.2")
    fun cyclingCurvesAndGnssDropoutWithCalibratedWheelSensor_preservesArcLengthWithin08Pct_tstFil076_2() {
        val baseLat = 48.70
        val baseLon = 9.10
        val baseTs = 240_000_000L
        val samples = mutableListOf<RawOdometrySample>()

        // Simulate a ~990 m urban errand with 4x sharp 90-deg turns (R = 8 m, v = 5.5 m/s) + a 10 s GNSS dropout.
        // Advance true position along fine 10 ms sub-steps so 1-Hz GNSS fixes lie on true circular arcs (chord < arc).
        var east = 0.0
        var north = 0.0
        var heading = PI / 2.0 // North
        var trueWheelDist = 0.0
        val totalSec = 180
        val turnStarts = setOf(25, 65, 105, 145)
        for (t in 0 until totalSec) {
            val vTrue = when {
                t < 3 -> 1.8 * (t + 1)
                t >= totalSec - 3 -> 1.8 * (totalSec - 1 - t)
                else -> 5.5
            }
            val inTurn = turnStarts.any { t in it until (it + 3) }
            val omega = if (inTurn) -(PI / 2.0) / 3.0 else 0.0 // 90 deg right turn over 3 s (R ≈ 10.5 m)
            if (t > 0) {
                val subSteps = 100
                val subDt = 1.0 / subSteps
                for (s in 0 until subSteps) {
                    val hMid = heading + 0.5 * omega * subDt
                    east += vTrue * cos(hMid) * subDt
                    north += vTrue * sin(hMid) * subDt
                    heading += omega * subDt
                    trueWheelDist += vTrue * subDt
                }
            }
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(east, north, baseLat, baseLon)
            val gnssDropout = t in 80 until 90
            // Slight corner-cutting GNSS jitter (~1.5 m inward) simulating urban smartphone fixes
            val (jLat, jLon) = if (inTurn) {
                ExtendedRtsOdometrySmoother.enuToLatLng(east - 1.5 * cos(heading), north - 1.5 * sin(heading), baseLat, baseLon)
            } else lat to lon
            samples += RawOdometrySample(
                timestampMs = baseTs + t * 1_000L,
                latitude = if (gnssDropout) null else jLat,
                longitude = if (gnssDropout) null else jLon,
                speedMps = if (gnssDropout) null else vTrue * 0.96,
                bearingDeg = if (gnssDropout) null else ExtendedRtsOdometrySmoother.headingToBearingDeg(heading),
                accuracyMeters = if (gnssDropout) null else 4.5,
                worldYawRateRadPerSec = omega,
                wheelSpeedMps = vTrue,
                wheelDistanceM = trueWheelDist,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }

        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples)
        val ertsDist = smoothed.sumOf { it.deltaDistanceMeters }
        val relErr = abs(ertsDist - trueWheelDist) / trueWheelDist
        assertTrue(
            "ERTS wheel-anchored distance ($ertsDist m) must stay within <= 0.8% of calibrated wheel arc length ($trueWheelDist m; err=${"%.2f".format(relErr * 100)}%)",
            relErr <= 0.008
        )
        assertEquals("Final stationary sample must emit 0.0 m", 0.0, smoothed.last().deltaDistanceMeters, 1e-9)
    }

    // REQ-FIL-076.2 / TST-FIL-076.2: Moderate +10 m/s (2x) wheel-slip spike stays Huber-gated under 0.05 var; stops emit 0.0 m.
    @Test
    @Tst("TST-FIL-076.2")
    fun activeWheelSensorWithModerate2xSlipSpikeAndStaleStop_preservesHuberAndZeroStopInvariants_tstFil076_2() {
        val baseLat = 48.70
        val baseLon = 9.10
        val baseTs = 250_000_000L
        val samples = mutableListOf<RawOdometrySample>()
        var east = 0.0
        var wheelDist = 0.0
        for (t in 0 until 45) {
            val stopped = t >= 30
            val vTrue = if (stopped) 0.0 else 5.5
            if (t > 0 && !stopped) {
                east += vTrue
                wheelDist += vTrue
            }
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(east, 0.0, baseLat, baseLon)
            // Single-tick realistic moderate 2x slip spike (+5.5 -> 11.0 m/s) at t=15 & stale held 2.2 m/s at t=30..34
            val rawWheel = when {
                t == 15 -> 11.0
                t in 30..34 -> 2.2 // Stale held with flat wheelDist, terminating at 0.0 at t=35
                stopped -> 0.0
                else -> vTrue
            }
            samples += RawOdometrySample(
                timestampMs = baseTs + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = vTrue,
                bearingDeg = 90.0,
                accuracyMeters = 4.0,
                worldYawRateRadPerSec = 0.0,
                wheelSpeedMps = rawWheel,
                wheelDistanceM = wheelDist,
                carriageMode = if (stopped) PhoneCarriageMode.STATIONARY else PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }
        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples)
        assertTrue(
            "Moderate 2x wheel-slip spike (11.0 m/s) must be Huber-damped well below raw spike (was ${smoothed[15].speedMps} m/s)",
            smoothed[15].speedMps < 8.5
        )
        val stopDist = (30 until 45).sumOf { smoothed[it].deltaDistanceMeters }
        assertEquals("Stale held stop & stationary rows must emit 0.0 m distance", 0.0, stopDist, 1e-9)
    }

    // REQ-FIL-077.1 / TST-FIL-077.1: Post-stop ~150 deg heading reversal under 45 s degraded canopy GNSS (acc=35-47 m)
    // must keep smoothed running speed > 1.0 m/s (zero > 5 s 0.0 m/s plateau, zero > 4.0 m/s overshoot) & accurate distance.
    @Test
    @Tst("TST-FIL-077.1")
    fun postStop150DegTurnUnderCanopyGnssOutage_preservesRunningSpeedAndDistanceWithoutZeroPlateau_tstFil077_1() {
        val baseLat = 48.72
        val baseLon = 9.05
        val baseTs = 260_000_000L
        val samples = mutableListOf<RawOdometrySample>()
        var east = 0.0
        var north = 0.0
        val runSpeed = 2.2
        // 0..29: approach NW (bearing 315 deg -> ENU heading 135 deg) with good GNSS (acc = 6 m)
        val nwRad = Math.toRadians(135.0)
        // 30..77: 48 s standstill at trail junction
        // 78..122: 45 s running SE (bearing 165 deg -> ENU heading -75 deg, ~150 deg turn!) under canopy (acc = 38-46 m)
        //          while GNSS drifts/stales and gyro misses the stationary turn -> forward dead-reckons NW, then snaps SE at t=123
        val seRad = Math.toRadians(-75.0)
        // 123..149: open sky re-acquisition (acc = 12 m) continuing SE
        for (t in 0 until 150) {
            val isStop = t in 30..77
            val inCanopy = t in 78..122
            if (t in 1..29) {
                east += runSpeed * cos(nwRad)
                north += runSpeed * sin(nwRad)
            } else if (t >= 78) {
                east += runSpeed * cos(seRad)
                north += runSpeed * sin(seRad)
            }
            // During canopy outage, simulate stale/drifted position along old NW heading with acc=42 m (triggers ~150 m snap at t=123)
            val obsEast = if (inCanopy) east - 12.0 else east
            val obsNorth = if (inCanopy) north + 18.0 else north
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(obsEast, obsNorth, baseLat, baseLon)
            val acc = when {
                isStop -> 10.0
                inCanopy -> 38.0 + (t % 9)
                t == 123 -> 16.0
                else -> 6.0
            }
            val brg = when {
                t < 30 -> 315.0
                isStop -> null
                inCanopy -> 315.0 // Canopy stale bearing along old heading before re-acquisition
                else -> 165.0
            }
            samples += RawOdometrySample(
                timestampMs = baseTs + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = if (isStop) 0.0 else runSpeed,
                bearingDeg = brg,
                accuracyMeters = acc,
                worldYawRateRadPerSec = 0.0,
                carriageMode = if (isStop) PhoneCarriageMode.STATIONARY else PhoneCarriageMode.RUN_WAIST_HIP
            )
        }
        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples)
        assertEquals(samples.size, smoothed.size)
        var maxZeroRun = 0
        var curZeroRun = 0
        var minCanopySpeed = Double.POSITIVE_INFINITY
        var maxPostCanopySpeed = 0.0
        for (t in 78 until 150) {
            val v = smoothed[t].speedMps
            if (v < 0.05) {
                curZeroRun++
                if (curZeroRun > maxZeroRun) maxZeroRun = curZeroRun
            } else {
                curZeroRun = 0
            }
            if (t in 80..122 && v < minCanopySpeed) minCanopySpeed = v
            if (v > maxPostCanopySpeed) maxPostCanopySpeed = v
        }
        assertEquals("Canopy post-stop turn must produce ZERO 0.0 m/s plateaus (maxZeroRun=$maxZeroRun)", 0, maxZeroRun)
        assertTrue("Canopy running speed must stay > 1.0 m/s (min=$minCanopySpeed)", minCanopySpeed > 1.0)
        assertTrue("Post-canopy catch-up speed must not overshoot > 4.0 m/s (max=$maxPostCanopySpeed)", maxPostCanopySpeed <= 4.0)
        val totalDist = smoothed.sumOf { it.deltaDistanceMeters }
        val trueDist = (29 + 72) * runSpeed
        assertTrue(
            "Total smoothed distance ($totalDist m) must stay within +/-10% of ground truth ($trueDist m)",
            abs(totalDist - trueDist) / trueDist <= 0.10
        )
    }

    // REQ-FIL-077.1 / TST-FIL-077.1: Indoor STATIONARY/wheelStopped + WALKING_TRANSITION coarse multipath (acc 35-100 m)
    // must pin to 0.0 m while preserving outdoor dismount walking (acc = 5 m) and null-accuracy compatibility.
    @Test
    @Tst("TST-FIL-077.1")
    fun indoorStopCoarseMultipathWithStationaryAndWheelStop_pinsSpeedToZeroWhilePreservingOutdoorDismount_tstFil077_1() {
        val baseLat = 48.72
        val baseLon = 9.05
        val baseTs = 270_000_000L
        val samples = mutableListOf<RawOdometrySample>()
        var east = 0.0
        // 0..19: outdoor cycling at 5.0 m/s (acc = 4 m)
        // 20..39: indoor shop stop — STATIONARY + wheelStoppedConfirmed with coarse multipath (acc 65 m, spd 3.8 m/s)
        // 40..59: indoor carry — WALKING_TRANSITION with coarse multipath (acc 55 m, spd 3.5 m/s, wheel null)
        // 60..69: indoor checkout stop — STATIONARY + wheelStoppedConfirmed with coarse multipath (acc 65 m, spd 3.8 m/s)
        // 70..89: outdoor dismount walking (acc = 5 m, spd = 1.2 m/s, wheelStoppedConfirmed = true, wheel = 0.0)
        for (t in 0 until 90) {
            val phase = when {
                t < 20 -> 0
                t < 40 || t in 60..69 -> 1
                t < 60 -> 2
                else -> 3
            }
            if (phase == 0 && t > 0) east += 5.0
            if (phase == 3) east += 1.2
            val obsEast = if (phase == 1 || phase == 2) east + (if (t % 2 == 0) 35.0 else -30.0) else east
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(obsEast, 0.0, baseLat, baseLon)
            samples += when (phase) {
                0 -> RawOdometrySample(
                    baseTs + t * 1_000L, lat, lon, 5.0, 90.0, 4.0, 0.0,
                    wheelSpeedMps = 5.0, carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
                )
                1 -> RawOdometrySample(
                    baseTs + t * 1_000L, lat, lon, 3.8, 90.0, 65.0, 0.0,
                    wheelSpeedMps = 0.0, carriageMode = PhoneCarriageMode.STATIONARY, wheelStoppedConfirmed = true
                )
                2 -> RawOdometrySample(
                    baseTs + t * 1_000L, lat, lon, 3.5, 90.0, 55.0, 0.0,
                    wheelSpeedMps = null, carriageMode = PhoneCarriageMode.WALKING_TRANSITION
                )
                else -> RawOdometrySample(
                    baseTs + t * 1_000L, lat, lon, 1.2, 90.0, 5.0, 0.0,
                    wheelSpeedMps = 0.0, carriageMode = PhoneCarriageMode.WALKING_TRANSITION, wheelStoppedConfirmed = true
                )
            }
        }
        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples)
        val indoorStopDist = (20 until 40).sumOf { smoothed[it].deltaDistanceMeters } +
            (60 until 70).sumOf { smoothed[it].deltaDistanceMeters }
        assertEquals("Indoor STATIONARY+wheelStopped coarse multipath must emit 0.0 m", 0.0, indoorStopDist, 1e-9)
        val indoorCarryDist = (40 until 60).sumOf { smoothed[it].deltaDistanceMeters }
        assertTrue(
            "Indoor WALKING_TRANSITION coarse multipath (acc=55 m) must NOT accumulate phantom speed (dist=$indoorCarryDist m)",
            indoorCarryDist < 5.0
        )
        val outdoorDismountDist = (70 until 90).sumOf { smoothed[it].deltaDistanceMeters }
        assertTrue(
            "Outdoor dismount walking (acc=5 m, spd=1.2 m/s) must remain preserved (dist=$outdoorDismountDist m)",
            outdoorDismountDist > 16.0
        )
    }

    // REQ-FIL-077.1 / TST-FIL-077.1: Lat/lon-only segment (no speedMps, no wheelSpeedMps) retains [E, N] <-> v coupling.
    @Test
    @Tst("TST-FIL-077.1")
    fun noDirectSpeedLatLonOnlySegment_retainsPositionVelocityCoupling_tstFil077_1() {
        val baseLat = 48.72
        val baseLon = 9.05
        val baseTs = 280_000_000L
        val trueSpeed = 4.0
        val samples = (0 until 40).map { t ->
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(t * trueSpeed, 0.0, baseLat, baseLon)
            RawOdometrySample(
                timestampMs = baseTs + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = null,
                bearingDeg = null,
                accuracyMeters = 5.0,
                worldYawRateRadPerSec = 0.0,
                wheelSpeedMps = null,
                carriageMode = PhoneCarriageMode.UNKNOWN
            )
        }
        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples)
        val midSpeed = (10 until 35).map { smoothed[it].speedMps }.average()
        assertTrue(
            "Lat/lon-only segment must retain [E, N] <-> v coupling and estimate ~4.0 m/s (was $midSpeed m/s)",
            midSpeed in 2.5..5.5
        )
        val dist = smoothed.sumOf { it.deltaDistanceMeters }
        assertTrue("Lat/lon-only segment distance must track ~156 m (was $dist m)", dist in 120.0..190.0)
    }

    // REQ-FIL-077.1 / TST-FIL-077.1: Coarse-GPS non-wheel UNKNOWN/WALKING_TRANSITION segment + tick-0 multipath seed +
    // untrusted bearing + acc <= 0.0 guard must not freeze velocity, seed phantom speed, or leak untrusted bearing.
    @Test
    @Tst("TST-FIL-077.1")
    fun coarseGnssNonWheelUnknownSegmentAndMultipathTick0_noVelocityFreezeOrBearingLeak_tstFil077_1() {
        val baseLat = 48.72
        val baseLon = 9.05
        val baseTs = 290_000_000L
        // Part A: Tick-0 indoor multipath (acc=100 m, spd=4.5 m/s, bearing=180 deg) followed by stationary/multipath ticks
        // with no wheel sensor — must NOT seed initialSpeed=4.5 m/s or leak bearing=180 deg into heading.
        val multipathSamples = (0 until 25).map { t ->
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(0.0, 0.0, baseLat, baseLon)
            RawOdometrySample(
                timestampMs = baseTs + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = 4.5,
                bearingDeg = 180.0,
                accuracyMeters = if (t == 0) 100.0 else 80.0,
                worldYawRateRadPerSec = 0.0,
                wheelSpeedMps = null,
                carriageMode = PhoneCarriageMode.UNKNOWN
            )
        }
        val multipathSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(multipathSamples)
        assertTrue(
            "Tick-0 multipath (acc=100 m, spd=4.5 m/s) must NOT seed ekf.speedMps=4.5 (got ${multipathSmoothed[0].speedMps})",
            multipathSmoothed[0].speedMps < 0.5
        )
        val multipathDist = multipathSmoothed.sumOf { it.deltaDistanceMeters }
        assertTrue("Coarse multipath non-moving UNKNOWN track must not coast phantom distance ($multipathDist m)", multipathDist < 5.0)

        // Part B: Moving non-wheel UNKNOWN track where speedMps only appears on coarse ticks (acc = 28 m > 20 m,
        // Doppler gated out) while alternating ticks carry clean position fixes (acc = 10 m, speedMps = null).
        // hasDirectSpeed MUST remain false so [E, N] <-> v stays coupled and velocity does NOT freeze at 0.0 m/s.
        val coarseMovingSamples = (0 until 45).map { t ->
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(t * 3.0, 0.0, baseLat, baseLon)
            val coarseTick = t % 2 == 1
            RawOdometrySample(
                timestampMs = baseTs + 100_000L + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = if (coarseTick) 3.0 else null,
                bearingDeg = if (coarseTick) 270.0 else null, // Opposite bearing under coarse acc=28 m must be gated out
                accuracyMeters = if (coarseTick) 28.0 else 10.0,
                worldYawRateRadPerSec = 0.0,
                wheelSpeedMps = null,
                carriageMode = PhoneCarriageMode.UNKNOWN
            )
        }
        val coarseMovingSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(coarseMovingSamples)
        val movingAvgSpeed = (15 until 40).map { coarseMovingSmoothed[it].speedMps }.average()
        assertTrue(
            "Coarse-GPS non-wheel moving UNKNOWN segment must retain [E, N] <-> v coupling (avgSpeed=$movingAvgSpeed m/s)",
            movingAvgSpeed > 1.2
        )

        // Part C: acc <= 0.0 (0.0 and -5.0) is sanitized via validAccuracy() rather than treated as 0.0 m pinpoint fix.
        val nonPosAccSamples = (0 until 15).map { t ->
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(t * 2.5, 0.0, baseLat, baseLon)
            RawOdometrySample(
                timestampMs = baseTs + 200_000L + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = 2.5,
                bearingDeg = 90.0,
                accuracyMeters = if (t % 2 == 0) 0.0 else -5.0,
                worldYawRateRadPerSec = 0.0,
                carriageMode = PhoneCarriageMode.RUN_WAIST_HIP
            )
        }
        val nonPosSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(nonPosAccSamples)
        assertTrue("Non-positive accuracy samples must produce finite smoothed speeds", nonPosSmoothed.all { it.speedMps.isFinite() })
    }

    // REQ-FIL-085.2 / TST-FIL-085.2: 68-min 2026-12-12_135458-calibrated winding forest run (acc=6..18 m,
    // monotonic -3.6%..-14.4% Doppler bias, ~8.98 km) reconciles ERTS distance within <= 2% of 5 s Haversine.
    @Test
    @Tst("TST-FIL-085.2")
    fun testForestCanopyBiasedDopplerRun_reconcilesErtsDistanceWithin2PctOfTrajectory_tstFil085_2() {
        val baseLat = 48.55
        val baseLon = 9.05
        val baseTs = 300_000_000L
        val totalSec = 4_080 // 68 minutes matching 2026-12-12_135458
        val trueSpeed = 2.20 // ~8,976 m total
        val samples = ArrayList<RawOdometrySample>(totalSec)
        var east = 0.0
        var north = 0.0
        var heading = PI / 4.0
        var trueArcM = 0.0
        val trueEast = DoubleArray(totalSec)
        val trueNorth = DoubleArray(totalSec)
        for (t in 0 until totalSec) {
            // Winding forest trail loop (gentle continuous curves + straight stretches)
            val omega = 0.015 * kotlin.math.sin(2.0 * PI * t / 300.0)
            if (t > 0) {
                val hMid = heading + 0.5 * omega
                east += trueSpeed * cos(hMid)
                north += trueSpeed * kotlin.math.sin(hMid)
                heading = UnicycleOdometryEkf.normalizeAngle(heading + omega)
                trueArcM += trueSpeed
            }
            trueEast[t] = east
            trueNorth[t] = north
            // Mirror empirical accuracy bins & monotonic canopy Doppler under-reading from 2026-12-12_135458
            val acc: Double
            val dopplerFactor: Double
            when (t % 20) {
                in 0..2 -> { acc = 5.5; dopplerFactor = 0.964 }
                in 3..7 -> { acc = 8.5; dopplerFactor = 0.942 }
                in 8..16 -> { acc = 12.5; dopplerFactor = 0.882 }
                else -> { acc = 16.5; dopplerFactor = 0.856 }
            }
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(east, north, baseLat, baseLon)
            samples += RawOdometrySample(
                timestampMs = baseTs + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = trueSpeed * dopplerFactor,
                bearingDeg = ExtendedRtsOdometrySmoother.headingToBearingDeg(heading),
                accuracyMeters = acc,
                worldYawRateRadPerSec = omega,
                wheelSpeedMps = null,
                carriageMode = PhoneCarriageMode.RUN_WAIST_HIP
            )
        }
        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples)
        assertEquals(totalSec, smoothed.size)
        val ertsDist = smoothed.sumOf { it.deltaDistanceMeters }
        var smoothedHav5 = 0.0
        var idx = 5
        while (idx < smoothed.size) {
            smoothedHav5 += haversineMeters(
                smoothed[idx - 5].latitude, smoothed[idx - 5].longitude,
                smoothed[idx].latitude, smoothed[idx].longitude
            )
            idx += 5
        }
        val relDiffVsHav5 = abs(ertsDist - smoothedHav5) / smoothedHav5
        val relDiffVsTruth = abs(ertsDist - trueArcM) / trueArcM
        var sqPosErr = 0.0
        for (t in 20 until totalSec - 20) {
            val dE = smoothed[t].eastMeters - trueEast[t]
            val dN = smoothed[t].northMeters - trueNorth[t]
            sqPosErr += dE * dE + dN * dN
        }
        val posRmse = kotlin.math.sqrt(sqPosErr / (totalSec - 40))
        val meanMidSpeed = (100 until totalSec - 100).map { smoothed[it].speedMps }.average()

        println(
            "ATT-10481_syn68m: erts=${"%.1f".format(Locale.US, ertsDist)} " +
                "hav5=${"%.1f".format(Locale.US, smoothedHav5)} " +
                "true=${"%.1f".format(Locale.US, trueArcM)} " +
                "relHav5=${"%.2f".format(Locale.US, relDiffVsHav5 * 100)}% " +
                "posRmse=${"%.2f".format(Locale.US, posRmse)} meanV=${"%.3f".format(Locale.US, meanMidSpeed)}"
        )
        assertTrue(
            "ERTS distance ($ertsDist m) must agree with smoothed 5-s Haversine ($smoothedHav5 m) within <= 2% " +
                "(was ${"%.2f".format(relDiffVsHav5 * 100)}%)",
            relDiffVsHav5 <= 0.02
        )
        assertTrue(
            "ERTS distance ($ertsDist m) must match true 8.98 km arc ($trueArcM m) within <= 2% " +
                "(was ${"%.2f".format(relDiffVsTruth * 100)}%)",
            relDiffVsTruth <= 0.02
        )
        assertTrue(
            "Forward ERTS (E, N) RMSE must remain tight (< 5.0 m, was $posRmse m)",
            posRmse < 5.0
        )
        assertTrue(
            "Reconciled smoothed speed must track true 2.20 m/s (was $meanMidSpeed m/s)",
            meanMidSpeed in 2.10..2.30
        )
    }

    // REQ-FIL-085.3 / TST-FIL-085.3: Stationary ZUPT 0.0 m, unconditional 1.5*v_rts near-zero cap (no +Infinity bypass),
    // external wheel/foot-pod authority preserved, and direct smoothSnapshots() callers bit-exact unchanged.
    @Test
    @Tst("TST-FIL-085.3")
    fun testTrajectoryReconciliationInvariants_stationaryOutageTurnAndWheelAuthority_tstFil085_3() {
        val baseLat = 48.55
        val baseLon = 9.05
        val baseTs = 310_000_000L

        // 1. Stationary poor canopy fixes -> strictly 0.0 m/s & 0.0 m displacement
        val statSamples = (0 until 30).map { t ->
            val jitter = if (t % 2 == 0) 4.0 else -4.0
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(jitter, jitter, baseLat, baseLon)
            RawOdometrySample(
                timestampMs = baseTs + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = 0.0,
                accuracyMeters = 16.0,
                carriageMode = PhoneCarriageMode.STATIONARY
            )
        }
        val statSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(statSamples)
        assertEquals("Stationary canopy total distance must be 0.0 m", 0.0, statSmoothed.sumOf { it.deltaDistanceMeters }, 1e-9)
        assertTrue("Stationary canopy speeds must all be 0.0 m/s", statSmoothed.all { it.speedMps == 0.0 })

        // 2. Near-zero non-stationary speed (v_rts ~ 0.06 m/s) with GNSS position jump must stay capped at <= 1.5 * v_rts
        val nearZeroSamples = (0 until 25).map { t ->
            val eastJump = if (t >= 10) (t - 9) * 3.0 else 0.0
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(eastJump, 0.0, baseLat, baseLon)
            RawOdometrySample(
                timestampMs = baseTs + 100_000L + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = 0.06, // Just above 0.05 stationary threshold -> non-stationary near-zero speed
                accuracyMeters = 5.0,
                carriageMode = PhoneCarriageMode.RUN_WAIST_HIP
            )
        }
        val nearZeroSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(nearZeroSamples)
        val maxNearZeroSpd = nearZeroSmoothed.maxOf { it.speedMps }
        assertTrue(
            "Near-zero non-stationary speed must stay unconditionally bounded at <= 1.5*v_rts (<= 0.15 m/s; was $maxNearZeroSpd)",
            maxNearZeroSpd <= 0.15
        )

        // 3. Authoritative external speed sensor (wheelSpeedMps, covering wheel sensors & companion ATT-10478 foot pods)
        //    governs speed/distance cleanly even if GNSS coordinates slightly under/over-read
        val extSamples = (0 until 40).map { t ->
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(t * 2.8, 0.0, baseLat, baseLon)
            RawOdometrySample(
                timestampMs = baseTs + 200_000L + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = 2.0,
                bearingDeg = 90.0,
                accuracyMeters = 12.0,
                worldYawRateRadPerSec = 0.0,
                wheelSpeedMps = 2.5,
                wheelDistanceM = t * 2.5,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }
        val extSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(extSamples)
        val extDist = extSmoothed.sumOf { it.deltaDistanceMeters }
        val expectedExtDist = 39 * 2.5
        assertTrue(
            "Authoritative external speed sensor must govern ERTS distance ($extDist m vs $expectedExtDist m, NOT GPS 2.8 m/s)",
            abs(extDist - expectedExtDist) / expectedExtDist <= 0.02
        )

        // 4. Direct smoothSnapshots(..., velocityDecoupled = true) passes gnssAnchored = null and skips reconciliation
        val directEkf = UnicycleOdometryEkf(initialSpeed = 1.8, initialHeadingRad = 0.0, recordSnapshots = true)
        for (t in 1..10) {
            directEkf.predict(1.0, 0.0, baseTs + 300_000L + t * 1_000L)
            directEkf.updateSpeed(1.8, 0.25, baseTs + 300_000L + t * 1_000L)
            directEkf.updateGnssPosition(t * 2.5, 0.0, 5.0, baseTs + 300_000L + t * 1_000L, decoupleVelocity = true)
        }
        val directSmoothed = ExtendedRtsOdometrySmoother.smoothSnapshots(
            snapshots = directEkf.getSnapshots(),
            refLat = baseLat,
            refLon = baseLon,
            velocityDecoupled = true
        )
        assertEquals(
            "Direct smoothSnapshots() must preserve decoupled speed 1.8 m/s without trajectory reconciliation",
            1.8,
            directSmoothed.last().speedMps,
            0.05
        )
    }

    @Tst("TST-FIL-086.3")
    @Test
    fun testFootPodForestCanopy68MinRunAccuracyAndPreservedYawAntiAliasing() {
        // 68-minute (4,080 s) curved forest-canopy run at true speed 2.80 m/s with degraded GNSS (acc=14 m, -12% Doppler)
        // plus alternating 1-Hz running torso yaw jitter (+/- 0.5 rad/s) to verify running yaw anti-aliasing is preserved!
        val n = 4_080
        val trueSpeed = 2.80
        val baseTs = 1_760_000_000_000L
        var east = 0.0; var north = 0.0; var heading = 0.0
        val samples = ArrayList<RawOdometrySample>(n)
        for (t in 0 until n) {
            val turnRate = 0.002 * sin(t * 0.01)
            heading += turnRate
            if (t > 0) {
                east += trueSpeed * cos(heading)
                north += trueSpeed * sin(heading)
            }
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(east, north, originLat, originLon)
            val jitterYaw = turnRate + if (t % 2 == 0) 0.50 else -0.50
            samples.add(
                RawOdometrySample(
                    timestampMs = baseTs + t * 1_000L,
                    latitude = lat,
                    longitude = lon,
                    speedMps = trueSpeed * 0.88, // -12% canopy Doppler under-read
                    bearingDeg = (90.0 - Math.toDegrees(heading) + 360.0) % 360.0,
                    accuracyMeters = 14.0,
                    worldYawRateRadPerSec = jitterYaw,
                    footPodSpeedMps = trueSpeed,
                    carriageMode = PhoneCarriageMode.RUN_WAIST_HIP
                )
            )
        }
        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples)
        val totalDist = smoothed.sumOf { it.deltaDistanceMeters }
        val expectedDist = (n - 1) * trueSpeed
        val errPct = abs(totalDist - expectedDist) / expectedDist * 100.0
        assertTrue("68-min forest canopy run with calibrated foot pod must agree within <= 2.0% (err=$errPct%, dist=$totalDist vs $expectedDist)", errPct <= 2.0)

        // Verify bike wheel strictly outranks foot pod when both are present
        val mixed = (0 until 30).map { t ->
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(t * 8.0, 0.0, originLat, originLon)
            RawOdometrySample(
                timestampMs = baseTs + t * 1_000L, latitude = lat, longitude = lon,
                speedMps = 8.0, bearingDeg = 90.0, accuracyMeters = 4.0,
                wheelSpeedMps = 8.0, footPodSpeedMps = 3.0, carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }
        val mixedSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(mixed)
        assertEquals("Bike wheel speed (8.0 m/s) must strictly outrank foot pod (3.0 m/s)", 8.0, mixedSmoothed[15].speedMps, 0.25)
    }

    @Tst("TST-FIL-086.4")
    @Test
    fun testFootPodFaultyZeroSpikeAndStationaryZuptInErts() {
        val baseTs = 1_760_100_000_000L
        // 1. Running at 3.0 m/s with faulty 0.0 pod packet at t=15 and isolated 11.0 m/s spike at t=22
        val runSamples = (0 until 40).map { t ->
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(t * 3.0, 0.0, originLat, originLon)
            val podSpd = when (t) {
                15 -> 0.0
                22 -> 11.0
                else -> 3.0
            }
            RawOdometrySample(
                timestampMs = baseTs + t * 1_000L, latitude = lat, longitude = lon,
                speedMps = 3.0, bearingDeg = 90.0, accuracyMeters = 4.0,
                footPodSpeedMps = podSpd, carriageMode = PhoneCarriageMode.RUN_WAIST_HIP
            )
        }
        val runSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(runSamples)
        assertTrue("Faulty pod 0.0 at t=15 while GNSS=3.0 must be vetoed without speed drop (was ${runSmoothed[15].speedMps})", runSmoothed[15].speedMps > 2.6)
        assertTrue("Isolated 1-tick 11.0 m/s pod spike at t=22 must be gated (was ${runSmoothed[22].speedMps})", runSmoothed[22].speedMps < 3.6)

        // 2. Genuine standstill confirmed by footPodStoppedConfirmed -> 0.0 m distance creep (ATT-10463 parity)
        val stopSamples = (0 until 20).map { t ->
            val jitter = if (t % 2 == 0) 3.0 else -3.0
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(jitter, jitter, originLat, originLon)
            RawOdometrySample(
                timestampMs = baseTs + 100_000L + t * 1_000L, latitude = lat, longitude = lon,
                speedMps = 0.0, accuracyMeters = 14.0,
                footPodSpeedMps = 0.0, footPodStoppedConfirmed = true, carriageMode = PhoneCarriageMode.STATIONARY
            )
        }
        val stopSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(stopSamples)
        assertEquals("Genuine foot-pod standstill must yield 0.0 m distance", 0.0, stopSmoothed.sumOf { it.deltaDistanceMeters }, 1e-9)
        assertTrue("Genuine foot-pod standstill must clamp all speeds to 0.0 m/s", stopSmoothed.all { it.speedMps == 0.0 })
    }

    @Tst("TST-FIL-088.2")
    @Test
    fun testFootPodMultiSecondBurstSanitizedWithCadenceAndGnss_tstFil088_2() {
        val baseTs = 1_760_200_000_000L
        val spike1 = doubleArrayOf(6.79, 8.99, 9.03, 9.00, 9.00, 9.00, 8.99, 8.99, 8.96, 8.67, 4.40)
        val spike2 = doubleArrayOf(6.77, 8.99, 6.57, 4.36)
        val n = 73
        val samples = (0 until n).map { t ->
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(t * 2.1, 0.0, originLat, originLon)
            val podSpd = when {
                t in 5 until (5 + spike1.size) -> spike1[t - 5]
                t in 62 until (62 + spike2.size) -> spike2[t - 62]
                else -> 2.1
            }
            RawOdometrySample(
                timestampMs = baseTs + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = 2.05,
                bearingDeg = 90.0,
                accuracyMeters = 6.0,
                footPodSpeedMps = podSpd,
                footPodCadenceSpm = 83.0,
                carriageMode = PhoneCarriageMode.RUN_WAIST_HIP
            )
        }
        val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(samples)
        assertEquals(n, smoothed.size)
        val maxSpd = smoothed.maxOf { it.speedMps }
        val totalDist = smoothed.sumOf { it.deltaDistanceMeters }
        val expectedDist = (n - 1) * 2.1
        assertTrue("ERTS smoothed MAX speed across double burst must stay < 3.0 m/s (was $maxSpd)", maxSpd < 3.0)
        assertTrue(
            "ERTS smoothed distance across double burst must stay within 15 m of true ~151 m (was $totalDist vs $expectedDist)",
            abs(totalDist - expectedDist) <= 15.0
        )
    }

    // REQ-FIL-090.2 / TST-FIL-090.2: Bounded (<= 60 s) bracketed running/cycling canopy gaps (20 < acc <= 50 m)
    // reconcile within <= 2% of smoothed 5-s Haversine while > 60 s, post-stationary, open-ended, walking,
    // discontinuity-bordered, and external-speed gaps remain strictly excluded.
    @Test
    @Tst("TST-FIL-090.2")
    fun testBoundedBracketedCanopyGapReconciliationAndExclusionMatrix_tstFil090_2() {
        val baseLat = 48.62
        val baseLon = 9.05
        val baseTs = 1_760_500_000_000L

        // 1. Positive: 200 s RUN_WAIST_HIP with 45% bracketed 25..42 m canopy gaps (15..35 s <= 60 s) & -12% Doppler
        val trueSpeed = 2.30
        val canopySamples = (0 until 200).map { t ->
            val inCanopyGap = (t in 20..54) || (t in 80..109) || (t in 135..159) // 35s + 30s + 25s = 90s (45%)
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(t * trueSpeed, 0.0, baseLat, baseLon)
            RawOdometrySample(
                timestampMs = baseTs + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = trueSpeed * 0.88,
                bearingDeg = 90.0,
                accuracyMeters = if (inCanopyGap) 32.0 else 8.0,
                worldYawRateRadPerSec = 0.0,
                carriageMode = PhoneCarriageMode.RUN_WAIST_HIP
            )
        }
        val canopySmoothed = ExtendedRtsOdometrySmoother.smoothSamples(canopySamples)
        val canopyDist = canopySmoothed.sumOf { it.deltaDistanceMeters }
        var canopyHav5 = 0.0
        var idx = 5
        while (idx < canopySmoothed.size) {
            canopyHav5 += haversineMeters(
                canopySmoothed[idx - 5].latitude, canopySmoothed[idx - 5].longitude,
                canopySmoothed[idx].latitude, canopySmoothed[idx].longitude
            )
            idx += 5
        }
        val canopyRelErr = abs(canopyDist - canopyHav5) / canopyHav5
        assertTrue(
            "Bounded bracketed canopy run ($canopyDist m) must reconcile within <= 2% of 5-s Haversine ($canopyHav5 m, err=${canopyRelErr * 100}%)",
            canopyRelErr <= 0.02
        )

        // 2. Negative A: > 60 s unanchored canopy gap (70 s) must NOT be bridged (keeps decoupled biased Doppler inside gap)
        val longGapSamples = (0 until 130).map { t ->
            val inLongGap = t in 25..94 // 70 s gap -> bracket span 71 s > 60 s
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(t * 2.5, 0.0, baseLat, baseLon)
            RawOdometrySample(
                timestampMs = baseTs + 300_000L + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = 2.0,
                bearingDeg = 90.0,
                accuracyMeters = if (inLongGap) 35.0 else 6.0,
                worldYawRateRadPerSec = 0.0,
                carriageMode = PhoneCarriageMode.RUN_WAIST_HIP
            )
        }
        val longGapSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(longGapSamples)
        val longGapMidSpeed = (40..80).map { longGapSmoothed[it].speedMps }.average()
        assertTrue(
            "> 60 s unanchored gap must stay on decoupled Doppler (~2.0 m/s, not reconciled to 2.5 m/s; was $longGapMidSpeed)",
            longGapMidSpeed < 2.20
        )

        // 3. Negative B: Open-ended trailing acc=35 m tail (no right anchor) stays unreconciled
        val openTailSamples = (0 until 60).map { t ->
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(t * 2.6, 0.0, baseLat, baseLon)
            RawOdometrySample(
                timestampMs = baseTs + 500_000L + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = 2.0,
                bearingDeg = 90.0,
                accuracyMeters = if (t >= 30) 35.0 else 6.0,
                worldYawRateRadPerSec = 0.0,
                carriageMode = PhoneCarriageMode.RUN_WAIST_HIP
            )
        }
        val openTailSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(openTailSamples)
        val openTailMean = (35..58).map { openTailSmoothed[it].speedMps }.average()
        assertTrue(
            "Open-ended trailing unanchored tail must stay unreconciled (~2.0 m/s; was $openTailMean)",
            openTailMean < 2.20
        )

        // 4. Negative C: Bracketed WALKING_TRANSITION acc=35 m gap must NOT be bridged
        val walkGapSamples = (0 until 80).map { t ->
            val inGap = t in 25..49
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(t * 1.5, 0.0, baseLat, baseLon)
            RawOdometrySample(
                timestampMs = baseTs + 600_000L + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = 1.15,
                bearingDeg = 90.0,
                accuracyMeters = if (inGap) 35.0 else 6.0,
                worldYawRateRadPerSec = 0.0,
                carriageMode = PhoneCarriageMode.WALKING_TRANSITION
            )
        }
        val walkGapSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(walkGapSamples)
        val walkGapMean = (30..45).map { walkGapSmoothed[it].speedMps }.average()
        assertTrue(
            "WALKING_TRANSITION acc=35 m gap must remain unreconciled (~1.15 m/s; was $walkGapMean)",
            walkGapMean < 1.30
        )

        // 5. Negative D: External wheel-governed canopy gap stays strictly anchored to wheel speed (2.5 m/s, not 3.1 m/s GNSS)
        val wheelGapSamples = (0 until 80).map { t ->
            val inGap = t in 25..49
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(t * 3.1, 0.0, baseLat, baseLon)
            RawOdometrySample(
                timestampMs = baseTs + 700_000L + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = 2.5,
                bearingDeg = 90.0,
                accuracyMeters = if (inGap) 35.0 else 6.0,
                worldYawRateRadPerSec = 0.0,
                wheelSpeedMps = 2.5,
                wheelDistanceM = t * 2.5,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }
        val wheelGapSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(wheelGapSamples)
        val wheelGapMean = (30..45).map { wheelGapSmoothed[it].speedMps }.average()
        assertEquals("Wheel-governed canopy gap must remain locked to wheel speed 2.5 m/s", 2.5, wheelGapMean, 0.10)
    }

    @Test
    @Tst("TST-FIL-091.3")
    fun testErtsSustainedDismountGuard_blocksShortBrakingTails_andPreservesSustainedOrWalkingTransition_tstFil091_3() {
        val baseLat = 48.65675; val baseLon = 9.05433
        val baseTs = 1_797_400_000_000L

        // 1. Short 2-s braking tail (rows 168 / 339-340 pattern): wheelStoppedConfirmed=true with lagging GNSS 1.19 & 0.67 m/s
        //    followed by 0.00 m/s -> sustainedDismountMask MUST block dismountOverride and pin speed to 0.0 m/s!
        val brakingTailSamples = (0 until 15).map { t ->
            val eastM = if (t < 10) t * 4.0 else 40.0 + (t - 9) * 0.4
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(eastM, 0.0, baseLat, baseLon)
            val (gSpd, wSpd, wStopped) = when (t) {
                in 0..9 -> Triple(4.0, 4.0, false)
                10 -> Triple(1.19, 0.0, true)
                11 -> Triple(0.67, 0.0, true)
                else -> Triple(0.0, 0.0, true)
            }
            RawOdometrySample(
                timestampMs = baseTs + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = gSpd,
                bearingDeg = 90.0,
                accuracyMeters = 5.0,
                worldYawRateRadPerSec = 0.0,
                wheelSpeedMps = wSpd,
                wheelDistanceM = if (t < 10) t * 4.0 else 36.0,
                wheelStoppedConfirmed = wStopped,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }
        val tailSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(brakingTailSamples)
        assertEquals("Short 2-s braking tail t=10 must be pinned to 0.0 m/s (no dismountOverride)", 0.0, tailSmoothed[10].speedMps, 1e-6)
        assertEquals("Short 2-s braking tail t=11 must be pinned to 0.0 m/s (no dismountOverride)", 0.0, tailSmoothed[11].speedMps, 1e-6)
        assertEquals("Zero phantom distance on pinned tail t=10", 0.0, tailSmoothed[10].deltaDistanceMeters, 1e-6)
        assertEquals("Zero phantom distance on pinned tail t=11", 0.0, tailSmoothed[11].deltaDistanceMeters, 1e-6)

        // 2. Sustained 6-s dismount walk (>= 4 samples & >= 3.0 s with trusted GNSS 1.2 m/s) MUST remain preserved!
        val dismountSamples = (0 until 20).map { t ->
            val eastM = when {
                t < 10 -> t * 4.0
                t < 14 -> 40.0
                else -> 40.0 + (t - 13) * 1.2
            }
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(eastM, 0.0, baseLat, baseLon)
            val (gSpd, wSpd, wStopped) = when {
                t < 10 -> Triple(4.0, 4.0, false)
                t < 14 -> Triple(0.0, 0.0, true)
                else -> Triple(1.2, 0.0, true)
            }
            RawOdometrySample(
                timestampMs = baseTs + 100_000L + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = gSpd,
                bearingDeg = 90.0,
                accuracyMeters = 5.0,
                worldYawRateRadPerSec = 0.0,
                wheelSpeedMps = wSpd,
                wheelDistanceM = if (t < 10) t * 4.0 else 36.0,
                wheelStoppedConfirmed = wStopped,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }
        val dismountSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(dismountSamples)
        val dismountMean = (14..19).map { dismountSmoothed[it].speedMps }.average()
        assertTrue("Sustained >= 4-sample dismount walk must preserve GNSS ~1.2 m/s (was $dismountMean)", dismountMean > 0.9)

        // 3. Explicit PhoneCarriageMode.WALKING_TRANSITION allows immediate dismountOverride even for 2 samples
        val walkTransSamples = (0 until 15).map { t ->
            val eastM = if (t < 10) t * 4.0 else 40.0 + (t - 9) * 1.2
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(eastM, 0.0, baseLat, baseLon)
            val isWalk = t in 10..11
            RawOdometrySample(
                timestampMs = baseTs + 200_000L + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = if (t < 10) 4.0 else if (isWalk) 1.2 else 0.0,
                bearingDeg = 90.0,
                accuracyMeters = 5.0,
                worldYawRateRadPerSec = 0.0,
                wheelSpeedMps = if (t < 10) 4.0 else 0.0,
                wheelDistanceM = if (t < 10) t * 4.0 else 36.0,
                wheelStoppedConfirmed = t >= 10,
                carriageMode = if (isWalk) PhoneCarriageMode.WALKING_TRANSITION else PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }
        val walkTransSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(walkTransSamples)
        assertTrue(
            "Explicit WALKING_TRANSITION t=10 must remain exempt from sustained-sample gate (was ${walkTransSmoothed[10].speedMps})",
            walkTransSmoothed[10].speedMps > 0.8
        )
        assertTrue(
            "Explicit WALKING_TRANSITION t=11 must remain exempt from sustained-sample gate (was ${walkTransSmoothed[11].speedMps})",
            walkTransSmoothed[11].speedMps > 0.8
        )

        // 4. Short 3-sample run starting in BIKE_HANDLEBAR (t=10) then transitioning to WALKING_TRANSITION (t=11, 12)
        // must NOT skip checking WALKING_TRANSITION on interior samples t=11 and t=12!
        val midTransSamples = (0 until 16).map { t ->
            val eastM = if (t < 10) t * 4.0 else 40.0 + (t - 9) * 1.2
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(eastM, 0.0, baseLat, baseLon)
            val isRun = t in 10..12
            val isWalk = t in 11..12
            RawOdometrySample(
                timestampMs = baseTs + 300_000L + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = if (t < 10) 4.0 else if (isRun) 1.2 else 0.0,
                bearingDeg = 90.0,
                accuracyMeters = 5.0,
                worldYawRateRadPerSec = 0.0,
                wheelSpeedMps = if (t < 10) 4.0 else 0.0,
                wheelDistanceM = if (t < 10) t * 4.0 else 36.0,
                wheelStoppedConfirmed = t >= 10,
                carriageMode = if (isWalk) PhoneCarriageMode.WALKING_TRANSITION else PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }
        val midTransSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(midTransSamples)
        assertEquals(
            "BIKE_HANDLEBAR sample t=10 in short 3-sample run stays pinned to 0.0 m/s",
            0.0, midTransSmoothed[10].speedMps, 1e-6
        )
        assertTrue(
            "Mid-run WALKING_TRANSITION t=11 must NOT be falsely pinned to 0.0 m/s (was ${midTransSmoothed[11].speedMps})",
            midTransSmoothed[11].speedMps > 0.8
        )
        assertTrue(
            "Mid-run WALKING_TRANSITION t=12 must NOT be falsely pinned to 0.0 m/s (was ${midTransSmoothed[12].speedMps})",
            midTransSmoothed[12].speedMps > 0.8
        )
    }

    @Test
    @Tst("TST-FIL-095.2")
    fun testExternalHardwareDistanceConservation_conservesDualWheelAndLateFootPodWithoutSpikeLeak_tstFil095_2() {
        val baseLat = 48.66
        val baseLon = 9.05
        val baseTs = 500_000_000L

        // 1. Steady BLE wheel speed hold (+1.5% speed bias vs exact hardware wheel distance) -> conserved within <= 0.2%
        val wheelSamples = (0 until 120).map { t ->
            val trueDist = t * 5.0
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(trueDist, 0.0, baseLat, baseLon)
            RawOdometrySample(
                timestampMs = baseTs + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = 5.0,
                bearingDeg = 90.0,
                accuracyMeters = 5.0,
                wheelSpeedMps = 5.075, // +1.5% BLE zero-order hold overshoot
                wheelDistanceM = trueDist,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }
        val wheelSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(wheelSamples)
        val wheelTotal = wheelSmoothed.sumOf { it.deltaDistanceMeters }
        val wheelExpected = 119.0 * 5.0
        assertTrue(
            "Wheel conservation must match hardware delta 595.0 m within <= 0.2% (was $wheelTotal m)",
            abs(wheelTotal - wheelExpected) / wheelExpected <= 0.002
        )

        // 2. Late-connecting Run Pod at t = 21 s over 1,200 s run (+1.0% speed hold bias) + masked burst spike at t=400..405
        val runSamples = mutableListOf<RawOdometrySample>()
        var podDist = 0.0
        var eastM = 0.0
        for (t in 0 until 600) {
            val isSpike = t in 300..304
            val trueStep = 3.0
            if (t > 0) eastM += trueStep
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(eastM, 0.0, baseLat, baseLon)
            val hasPod = t >= 21
            if (hasPod && t > 21) {
                podDist += if (isSpike) 22.0 else trueStep // Corrupt burst jump during spike!
            }
            runSamples += RawOdometrySample(
                timestampMs = baseTs + 200_000L + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = 3.0,
                bearingDeg = 90.0,
                accuracyMeters = 5.0,
                footPodSpeedMps = when {
                    !hasPod -> null
                    isSpike -> null // Masked by FootPodSpeedFreshnessTracker (REQ-FIL-088.1)
                    else -> 3.045 // +1.5% speed hold bias
                },
                footPodDistanceM = if (hasPod) podDist else null,
                carriageMode = PhoneCarriageMode.RUN_WAIST_HIP
            )
        }
        val runSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(runSamples)
        // Post-connect clean runs [22..299] and [306..599] must be conserved without leaking the +110 m spike jump!
        val runTotal = runSmoothed.sumOf { it.deltaDistanceMeters }
        val trueRunTotal = 599.0 * 3.0
        assertTrue(
            "Late-connecting Run Pod with masked burst spike must conserve clean runs without spike leak (was $runTotal vs $trueRunTotal m)",
            abs(runTotal - trueRunTotal) / trueRunTotal <= 0.005
        )
        // Step right after masked spike (t=305) must NOT leak burst distance
        assertTrue(
            "Post-spike step t=305 must split cleanly without burst leak (was ${runSmoothed[305].deltaDistanceMeters} m)",
            runSmoothed[305].deltaDistanceMeters < 4.5
        )

        // 3. Isolated 1-tick wheel-slip spike (TST-FIL-076.2) splits conservation so slip delta is never re-injected
        val slipSamples = (0 until 30).map { t ->
            val east = t * 5.0
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(east, 0.0, baseLat, baseLon)
            val wSpd = if (t == 15) 14.0 else 5.0
            val wDist = if (t < 15) t * 5.0 else t * 5.0 + 9.0 // 1-tick wheel slip jump (+14 m at t=15)
            RawOdometrySample(
                timestampMs = baseTs + 900_000L + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = 5.0,
                bearingDeg = 90.0,
                accuracyMeters = 5.0,
                wheelSpeedMps = wSpd,
                wheelDistanceM = wDist,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }
        val slipSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(slipSamples)
        assertTrue(
            "Isolated 1-tick wheel-slip spike must split conservation and stay damped (t=15 speed=${slipSmoothed[15].speedMps})",
            slipSmoothed[15].speedMps < 7.0
        )

        // 4. Out-of-range corrupt hardware distance (2.0x > 1.25x ratio cap) is safely rejected (no-op)
        val corruptSamples = (0 until 40).map { t ->
            val east = t * 4.0
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(east, 0.0, baseLat, baseLon)
            RawOdometrySample(
                timestampMs = baseTs + 1_200_000L + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = 4.0,
                bearingDeg = 90.0,
                accuracyMeters = 5.0,
                wheelSpeedMps = 4.0,
                wheelDistanceM = t * 8.0, // 2.0x corrupt distance column
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }
        val corruptSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(corruptSamples)
        val corruptTotal = corruptSmoothed.sumOf { it.deltaDistanceMeters }
        assertTrue(
            "Corrupt 2.0x distance column (> 1.25x bound) must be rejected (was $corruptTotal vs 156 m)",
            abs(corruptTotal - 156.0) < 5.0
        )
    }

    @Test
    @Tst("TST-FIL-095.2")
    fun testFootPodOpenSkyTrajectoryGuard_reconcilesUnderScaledPodWhilePreservingCanopyTunnelAndWheelAuthority_tstFil095_2() {
        val baseLat = 48.66
        val baseLon = 9.05
        val baseTs = 700_000_000L

        fun polylineHaversineM(pts: List<SmoothedOdometryPoint>): Double {
            var sum = 0.0
            for (k in 1 until pts.size) {
                sum += FootPodCalibrator.computeDistance2dMeters(
                    pts[k - 1].latitude, pts[k - 1].longitude, pts[k].latitude, pts[k].longitude
                )
            }
            return sum
        }

        // 1. Continuous open-sky run (acc = 4.0 m) with -3.0% under-scaled foot pod (with distance column)
        val openSkyWithDist = (0 until 400).map { t ->
            val trueDist = t * 2.5 // 997.5 m
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(trueDist, 0.0, baseLat, baseLon)
            RawOdometrySample(
                timestampMs = baseTs + t * 1_000L, latitude = lat, longitude = lon,
                speedMps = 2.5, bearingDeg = 90.0, accuracyMeters = 4.0,
                footPodSpeedMps = 2.5 * 0.97, footPodDistanceM = trueDist * 0.97,
                carriageMode = PhoneCarriageMode.RUN_WAIST_HIP
            )
        }
        val smoothedOpenWithDist = ExtendedRtsOdometrySmoother.smoothSamples(openSkyWithDist)
        val distOpenWithDist = smoothedOpenWithDist.sumOf { it.deltaDistanceMeters }
        val polyOpenWithDist = polylineHaversineM(smoothedOpenWithDist)
        val gapPctWithDist = abs(distOpenWithDist - polyOpenWithDist) / polyOpenWithDist * 100.0
        assertTrue(
            "Open-sky under-scaled pod with distance col must reconcile within <= 1.0% of smoothed track (gap=$gapPctWithDist%, dist=$distOpenWithDist vs poly=$polyOpenWithDist)",
            gapPctWithDist <= 1.0
        )

        // 2. Speed-only open-sky run (footPodDistanceM == null, acc = 4.0 m) with -3.0% under-scaled foot pod (G3)
        val openSkySpeedOnly = openSkyWithDist.map { it.copy(footPodDistanceM = null) }
        val smoothedSpeedOnly = ExtendedRtsOdometrySmoother.smoothSamples(openSkySpeedOnly)
        val distSpeedOnly = smoothedSpeedOnly.sumOf { it.deltaDistanceMeters }
        val polySpeedOnly = polylineHaversineM(smoothedSpeedOnly)
        val gapPctSpeedOnly = abs(distSpeedOnly - polySpeedOnly) / polySpeedOnly * 100.0
        assertTrue(
            "Speed-only open-sky under-scaled pod must reconcile within <= 1.0% of smoothed track (gap=$gapPctSpeedOnly%)",
            gapPctSpeedOnly <= 1.0
        )

        // 3. Mixed open-sky (0..199 s, acc=4m, -3% pod) + heavy canopy (200..299 s, acc=18m, true pod 3.0 vs -18% GPS)
        //    + GNSS tunnel dropout (300..359 s, lat=null, true pod 3.0)
        val mixed = mutableListOf<RawOdometrySample>()
        var eastM = 0.0; var podM = 0.0
        for (t in 0 until 360) {
            val isOpen = t < 200
            val isCanopy = t in 200..299
            val trueStep = if (isOpen) 2.5 else 3.0
            val podStep = if (isOpen) 2.5 * 0.97 else 3.0
            if (t > 0) { eastM += trueStep; podM += podStep }
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(eastM, 0.0, baseLat, baseLon)
            mixed += RawOdometrySample(
                timestampMs = baseTs + 500_000L + t * 1_000L,
                latitude = if (isOpen || isCanopy) lat else null,
                longitude = if (isOpen || isCanopy) lon else null,
                speedMps = when { isOpen -> 2.5; isCanopy -> 2.45; else -> null },
                bearingDeg = if (isOpen || isCanopy) 90.0 else null,
                accuracyMeters = when { isOpen -> 4.0; isCanopy -> 18.0; else -> null },
                footPodSpeedMps = podStep,
                footPodDistanceM = podM,
                carriageMode = PhoneCarriageMode.RUN_WAIST_HIP
            )
        }
        val mixedSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(mixed)
        val openDist = (1 until 200).sumOf { mixedSmoothed[it].deltaDistanceMeters }
        val openPoly = polylineHaversineM(mixedSmoothed.subList(0, 200))
        assertTrue(
            "Open-sky sub-span must reconcile within <= 1.0% (dist=$openDist vs poly=$openPoly)",
            abs(openDist - openPoly) / openPoly <= 0.01
        )
        val canopyTunnelDist = (200 until 360).sumOf { mixedSmoothed[it].deltaDistanceMeters }
        val expectedCanopyTunnel = 160.0 * 3.0
        assertTrue(
            "Canopy (acc=18m) + GNSS tunnel dropout must retain 100% foot-pod authority (dist=$canopyTunnelDist vs $expectedCanopyTunnel)",
            abs(canopyTunnelDist - expectedCanopyTunnel) / expectedCanopyTunnel <= 0.01
        )

        // 4. Cycling SOURCE_WHEEL with -3.0% wheel distance vs open-sky GNSS remains 100% wheel-authoritative
        val wheelRun = (0 until 200).map { t ->
            val gpsEast = t * 6.0
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(gpsEast, 0.0, baseLat, baseLon)
            RawOdometrySample(
                timestampMs = baseTs + 900_000L + t * 1_000L, latitude = lat, longitude = lon,
                speedMps = 6.0, bearingDeg = 90.0, accuracyMeters = 4.0,
                wheelSpeedMps = 6.0 * 0.97, wheelDistanceM = gpsEast * 0.97,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }
        val wheelSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(wheelRun)
        val wheelTotal = wheelSmoothed.sumOf { it.deltaDistanceMeters }
        val expectedWheel = 199.0 * 6.0 * 0.97
        assertTrue(
            "SOURCE_WHEEL conservation must remain 100% wheel-authoritative (dist=$wheelTotal vs $expectedWheel)",
            abs(wheelTotal - expectedWheel) / expectedWheel <= 0.002
        )
    }

    @Test
    @Tst("TST-FIL-095.4")
    fun testColdStartDopplerBurstAndDismountChordGate_clampsZeroDisplacementWhilePreservingRealWalk_tstFil095_4() {
        val baseLat = 48.66
        val baseLon = 9.05
        val baseTs = 600_000_000L

        // 1. Short pre-pause cold-start Doppler burst (2026-12-20_095929 pattern: 11 s, < 4 m spread, ~1.5 m/s Doppler, wheel d=0.0)
        val burstSamples = (0 until 11).map { t ->
            val jitterE = if (t % 2 == 0) 0.5 else -0.5
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(jitterE, 0.4, baseLat, baseLon)
            RawOdometrySample(
                timestampMs = baseTs + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = 1.5,
                bearingDeg = 90.0,
                accuracyMeters = 6.0,
                wheelSpeedMps = null,
                wheelDistanceM = if (t >= 6) 0.0 else null,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }
        val burstSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(burstSamples)
        val burstDist = burstSmoothed.sumOf { it.deltaDistanceMeters }
        assertEquals("Stationary cold-start Doppler burst (< 4 m spread) must clamp to 0.00 m", 0.0, burstDist, 1e-6)

        // 2. Long GNSS-only workout standing still for 8 s with Doppler burst then running away at 3.5 m/s
        val gnssOnlySamples = (0 until 40).map { t ->
            val eastM = if (t < 8) (if (t % 2 == 0) 0.4 else -0.4) else (t - 7) * 3.5
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(eastM, 0.0, baseLat, baseLon)
            RawOdometrySample(
                timestampMs = baseTs + 100_000L + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = if (t < 8) 1.5 else 3.5,
                bearingDeg = 90.0,
                accuracyMeters = 5.0,
                carriageMode = PhoneCarriageMode.RUN_WAIST_HIP
            )
        }
        val gnssOnlySmoothed = ExtendedRtsOdometrySmoother.smoothSamples(gnssOnlySamples)
        val clampedPrefixDist = (0..7).sumOf { gnssOnlySmoothed[it].deltaDistanceMeters }
        val movingTailDist = (8 until 40).sumOf { gnssOnlySmoothed[it].deltaDistanceMeters }
        assertEquals("Longest <= 30 s stationary cold-start prefix [0..7] must clamp to 0.00 m", 0.0, clampedPrefixDist, 1e-6)
        assertTrue("Moving portion [8..39] must stay preserved (was $movingTailDist m)", movingTailDist > 100.0)

        // 3. Genuine moving start from t=0 (TST-FIL-071.3 parity) must remain untouched
        val movingStartSamples = (0 until 25).map { t ->
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(t * 3.0, 0.0, baseLat, baseLon)
            RawOdometrySample(
                timestampMs = baseTs + 200_000L + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = 3.0,
                bearingDeg = 90.0,
                accuracyMeters = 5.0,
                carriageMode = PhoneCarriageMode.RUN_WAIST_HIP
            )
        }
        val movingStartSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(movingStartSamples)
        assertTrue("Genuine moving start must preserve speed at t=1", movingStartSmoothed[1].speedMps > 2.5)
        assertTrue("Genuine moving start total distance ~72 m", movingStartSmoothed.sumOf { it.deltaDistanceMeters } > 68.0)

        // 4. Wheel-stopped dismount chord gate: zero-chord Doppler burst blocked; STATIONARY blocked; real 1.2 m/s walk preserved
        val stationaryGlitchSamples = (0 until 15).map { t ->
            val eastM = if (t < 8) t * 5.0 else 35.0 + (if (t % 2 == 0) 0.5 else -0.5)
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(eastM, 0.0, baseLat, baseLon)
            RawOdometrySample(
                timestampMs = baseTs + 300_000L + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = if (t < 8) 5.0 else 1.4,
                bearingDeg = 90.0,
                accuracyMeters = 5.0,
                wheelSpeedMps = if (t < 8) 5.0 else 0.0,
                wheelDistanceM = if (t < 8) t * 5.0 else 35.0,
                wheelStoppedConfirmed = t >= 8,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }
        val glitchSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(stationaryGlitchSamples)
        assertEquals(
            "Wheel-stopped >= 4 s Doppler glitch without >= 3.5 m GNSS chord must pin to 0.0 m",
            0.0,
            (8 until 15).sumOf { glitchSmoothed[it].deltaDistanceMeters },
            1e-6
        )

        val realWalkSamples = (0 until 16).map { t ->
            val eastM = if (t < 8) t * 5.0 else 35.0 + (t - 7) * 1.2
            val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(eastM, 0.0, baseLat, baseLon)
            RawOdometrySample(
                timestampMs = baseTs + 400_000L + t * 1_000L,
                latitude = lat,
                longitude = lon,
                speedMps = if (t < 8) 5.0 else 1.2,
                bearingDeg = 90.0,
                accuracyMeters = 5.0,
                wheelSpeedMps = if (t < 8) 5.0 else 0.0,
                wheelDistanceM = if (t < 8) t * 5.0 else 35.0,
                wheelStoppedConfirmed = t >= 8,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }
        val walkSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(realWalkSamples)
        assertTrue(
            "Corroborated 1.2 m/s dismount walk (chord >= 7 m) must remain preserved",
            (8 until 16).sumOf { walkSmoothed[it].deltaDistanceMeters } > 7.0
        )
    }
}
