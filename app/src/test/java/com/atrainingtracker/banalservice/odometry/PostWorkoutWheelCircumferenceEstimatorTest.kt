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
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Random
import java.util.zip.GZIPInputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure-JVM unit and authentic Pixel 10 GNSS-only ERTS replay verification for
 * [PostWorkoutWheelCircumferenceEstimator] (`REQ-SEN-049.1`, `TST-SEN-049.1`, `ATT-10762`).
 */
class PostWorkoutWheelCircumferenceEstimatorTest {

    private companion object {
        const val START_LAT = 48.65675
        const val START_LON = 9.05433
        const val METERS_PER_DEG_LAT = 111_132.0
        const val BASE_TS_MS = 1_766_000_000_000L
        const val TRUE_CIRC_M = 2.136
    }

    private fun metersToLatLon(eastM: Double, northM: Double): Pair<Double, Double> {
        val lat = START_LAT + northM / METERS_PER_DEG_LAT
        val lon = START_LON + eastM / (METERS_PER_DEG_LAT * cos(Math.toRadians(START_LAT)))
        return lat to lon
    }

    private fun buildStraightRawSamples(
        durationSec: Int,
        speedMps: Double,
        trueCircM: Double,
        nominalCircM: Double,
        gnssAccM: Double = 5.0,
        bleBurstEverySec: Int = 0,
        bleStallSec: Int = 0,
        pauseAtSec: Int = -1,
        wheelResetAtSec: Int = -1,
        circumferenceAtSec: (Int) -> Double = { trueCircM }
    ): Pair<List<RawOdometrySample>, List<Double?>> {
        val rawSamples = mutableListOf<RawOdometrySample>()
        val wheelDistances = mutableListOf<Double?>()
        val rng = Random(42L)
        var eastM = 0.0
        var northM = 0.0
        var trueRevs = 0.0
        var lastPublishedWheelDist = 0.0
        var tsMs = BASE_TS_MS

        for (s in 0 until durationSec) {
            val isPause = pauseAtSec in 1 until durationSec && s == pauseAtSec
            if (isPause) tsMs += 20_000L else if (s > 0) tsMs += 1_000L
            if (s > 0 && !isPause) {
                eastM += speedMps
                trueRevs += speedMps / circumferenceAtSec(s)
            }
            if (wheelResetAtSec > 0 && s == wheelResetAtSec) {
                trueRevs = 0.0
                lastPublishedWheelDist = 0.0
            }
            val inStall = bleBurstEverySec > 0 && bleStallSec > 0 &&
                s > 2 && (s % bleBurstEverySec) in 1..bleStallSec
            if (!inStall) {
                lastPublishedWheelDist = trueRevs * nominalCircM
            }
            val noiseE = rng.nextGaussian() * (gnssAccM * 0.25)
            val noiseN = rng.nextGaussian() * (gnssAccM * 0.25)
            val (lat, lon) = metersToLatLon(eastM + noiseE, northM + noiseN)
            rawSamples.add(
                RawOdometrySample(
                    timestampMs = tsMs,
                    latitude = lat,
                    longitude = lon,
                    speedMps = speedMps,
                    bearingDeg = 90.0,
                    accuracyMeters = gnssAccM,
                    worldYawRateRadPerSec = 0.0,
                    wheelSpeedMps = null, // GNSS-only pass (REQ-SEN-049.1)
                    isPauseGap = isPause,
                    wheelStoppedConfirmed = false
                )
            )
            wheelDistances.add(lastPublishedWheelDist)
        }
        return rawSamples to wheelDistances
    }

    private fun runEstimatorOnSmoothed(
        rawSamples: List<RawOdometrySample>,
        smoothed: List<SmoothedOdometryPoint>,
        wheelDistances: List<Double?>,
        nominalCircM: Double,
        rawGnssOverride: ((Int, RawOdometrySample) -> Boolean)? = null
    ): PostWorkoutWheelCircumferenceEstimator.CalibrationResult {
        val samples = List(rawSamples.size) { i ->
            val raw = rawSamples[i]
            val odom = smoothed[i]
            PostWorkoutWheelCircumferenceEstimator.Sample(
                timestampMs = odom.timestampMs,
                smoothedLat = odom.latitude,
                smoothedLon = odom.longitude,
                smoothedAltitudeM = null,
                smoothedBearingDeg = odom.bearingDeg,
                rawAccuracyM = raw.accuracyMeters,
                hasValidRawGnssFix = rawGnssOverride?.invoke(i, raw)
                    ?: ExtendedRtsOdometrySmoother.hasValidGnssFix(raw.latitude, raw.longitude),
                isPauseBoundary = raw.isPauseGap,
                cumulativeWheelDistanceM = wheelDistances[i]
            )
        }
        return PostWorkoutWheelCircumferenceEstimator.estimate(samples, nominalCircM)
    }

    @Test
    @Tst("TST-SEN-049.1")
    fun testGnssOnlyErtsCalibration_convergesWithin0_5PctWithBiasedNominalCalFactorAndBleBursts_tstSen049_1() {
        for (biasFactor in listOf(0.92, 1.08)) {
            val nominalCirc = TRUE_CIRC_M * biasFactor
            val (rawSamples, wheelDistances) = buildStraightRawSamples(
                durationSec = 320,
                speedMps = 6.5,
                trueCircM = TRUE_CIRC_M,
                nominalCircM = nominalCirc,
                gnssAccM = 6.0,
                bleBurstEverySec = 15,
                bleStallSec = 3, // 3-second CYCPLUS BLE stalls followed by ~19.5 m catch-up bursts
                pauseAtSec = 140,
                wheelResetAtSec = 230
            )
            val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(rawSamples)
            assertEquals(rawSamples.size, smoothed.size)

            val result = runEstimatorOnSmoothed(rawSamples, smoothed, wheelDistances, nominalCirc)
            assertTrue("Expected convergence for bias=$biasFactor, got $result", result.isConverged)
            assertTrue("Expected baseline eligibility for bias=$biasFactor, got $result", result.isBaselineEligible)
            assertNotNull(result.circumferenceMeters)
            val relErr = abs(result.circumferenceMeters!! - TRUE_CIRC_M) / TRUE_CIRC_M
            assertTrue(
                "GNSS-only ERTS must recover true circumference within <= 0.5% under ±8% nominal error " +
                    "(bias=$biasFactor, est=${result.circumferenceMeters}, relErr=${relErr * 100}%)",
                relErr <= 0.005
            )
        }
    }

    @Test
    @Tst("TST-SEN-049.1")
    fun testShortOutdoorReplay_att10630AndModeled20261219RideConvergeAccurately_tstSen049_1() {
        // 1. Authentic committed Pixel 10 dual-wheel fixture: att10630_2026-12-16_060629_compact.csv.gz (~1.9 km)
        val stream = javaClass.classLoader!!.getResourceAsStream("fixtures/att10630_2026-12-16_060629_compact.csv.gz")
        assertNotNull("Committed Pixel 10 fixture att10630 must exist", stream)

        val rawSamples = mutableListOf<RawOdometrySample>()
        val frontDist = mutableListOf<Double?>()
        val rearDist = mutableListOf<Double?>()
        var prevTt = -1L

        BufferedReader(InputStreamReader(GZIPInputStream(stream!!))).use { reader ->
            val header = reader.readLine().split(",")
            val idx = header.withIndex().associate { it.value to it.index }
            var line = reader.readLine()
            while (line != null) {
                val cols = line.split(",")
                val tt = cols[idx["tt"]!!].toLong()
                val lat = cols[idx["lat"]!!].toDoubleOrNull()
                val lon = cols[idx["lon"]!!].toDoubleOrNull()
                val acc = cols[idx["acc"]!!].toDoubleOrNull()
                val gspd = cols[idx["gspd"]!!].toDoubleOrNull()
                val gbrg = cols[idx["gbrg"]!!].toDoubleOrNull()
                val isPause = prevTt >= 0L && (tt - prevTt) > 5L
                prevTt = tt
                rawSamples.add(
                    RawOdometrySample(
                        timestampMs = BASE_TS_MS + tt * 1_000L,
                        latitude = lat,
                        longitude = lon,
                        speedMps = gspd,
                        bearingDeg = gbrg,
                        accuracyMeters = acc,
                        worldYawRateRadPerSec = null,
                        wheelSpeedMps = null, // GNSS-only ERTS pass
                        isPauseGap = isPause,
                        wheelStoppedConfirmed = false
                    )
                )
                frontDist.add(cols[idx["wfdist"]!!].toDoubleOrNull())
                rearDist.add(cols[idx["wrdist"]!!].toDoubleOrNull())
                line = reader.readLine()
            }
        }

        val smoothedAtt10630 = ExtendedRtsOdometrySmoother.smoothSamples(rawSamples)
        assertEquals(rawSamples.size, smoothedAtt10630.size)

        val frontRes = runEstimatorOnSmoothed(rawSamples, smoothedAtt10630, frontDist, TRUE_CIRC_M)
        val rearRes = runEstimatorOnSmoothed(rawSamples, smoothedAtt10630, rearDist, TRUE_CIRC_M)
        // Compute authentic GNSS-only ERTS riding ground truth across the 3 riding legs (excluding start/stop jitter)
        var rideErtsM = 0.0; var rideFrontWheelM = 0.0; var rideRearWheelM = 0.0
        for ((a, b) in listOf(20 to 165, 179 to 215, 228 to 330)) {
            for (i in a until b) {
                if (rawSamples[i].isPauseGap) continue
                rideErtsM += com.atrainingtracker.trainingtracker.routes.GeoUtils.haversineDistanceMeters(
                    smoothedAtt10630[i - 1].latitude, smoothedAtt10630[i - 1].longitude,
                    smoothedAtt10630[i].latitude, smoothedAtt10630[i].longitude
                )
                rideFrontWheelM += frontDist[i]!! - frontDist[i - 1]!!
                rideRearWheelM += rearDist[i]!! - rearDist[i - 1]!!
            }
        }
        val expectedFrontTruthM = (rideErtsM / rideFrontWheelM) * TRUE_CIRC_M
        val expectedRearTruthM = (rideErtsM / rideRearWheelM) * TRUE_CIRC_M
        assertTrue("att10630 FRONT must converge via GNSS-only ERTS: $frontRes", frontRes.isConverged)
        assertTrue("att10630 REAR must converge via GNSS-only ERTS: $rearRes", rearRes.isConverged)
        val frontEst = requireNotNull(frontRes.circumferenceMeters)
        val rearEst = requireNotNull(rearRes.circumferenceMeters)
        val frontErr = abs(frontEst - expectedFrontTruthM) / expectedFrontTruthM
        val rearErr = abs(rearEst - expectedRearTruthM) / expectedRearTruthM
        val interWheelDiff = abs(frontEst - rearEst) / expectedFrontTruthM
        assertTrue("att10630 FRONT error must be <= 1.0% vs ERTS truth (got ${frontErr * 100}%: $frontRes)", frontErr <= 0.010)
        assertTrue("att10630 REAR error must be <= 1.0% vs ERTS truth (got ${rearErr * 100}%: $rearRes)", rearErr <= 0.010)
        assertTrue("att10630 FRONT & REAR must agree within <= 0.5% (got ${interWheelDiff * 100}%)", interWheelDiff <= 0.005)
        // Tight baseline gate correctly protects write-once baseline when 1.5 km urban relHalfWidth > 0.60%
        assertFalse("att10630 FRONT relHalfWidth > 0.60% must not prematurely lock write-once baseline", frontRes.isBaselineEligible)
        assertFalse("att10630 REAR relHalfWidth > 0.60% must not prematurely lock write-once baseline", rearRes.isBaselineEligible)

        // 2. Deterministic 2026-12-19_085437-modeled ~2.0 km handlebar town ride (L-shaped corners, stops, BLE bursts)
        val modeledRaw = mutableListOf<RawOdometrySample>()
        val modeledFront = mutableListOf<Double?>()
        val modeledRear = mutableListOf<Double?>()
        val rng = Random(20261219L)
        var east = 0.0; var north = 0.0; var headingRad = 0.0
        var fRevs = 0.0; var rRevs = 0.0
        var pubF = 0.0; var pubR = 0.0
        val trueRearCirc = 2.132
        for (t in 0 until 360) {
            val isStop = t in 110..124 || t in 240..252
            val isTurn = t in 95..100 || t in 215..220
            val speed = when {
                isStop -> 0.0
                isTurn -> 4.2
                else -> 6.2
            }
            if (isTurn) headingRad += Math.toRadians(15.0) // 90 deg turn over 6 s
            val ds = speed
            east += ds * sin(headingRad)
            north += ds * cos(headingRad)
            fRevs += ds / TRUE_CIRC_M
            rRevs += ds / trueRearCirc
            if ((t % 12) !in 1..3) { // CYCPLUS 3-second stall/bursts
                pubF = fRevs * TRUE_CIRC_M
                pubR = rRevs * TRUE_CIRC_M
            }
            val (lat, lon) = metersToLatLon(east + rng.nextGaussian() * 1.2, north + rng.nextGaussian() * 1.2)
            val brgDeg = (Math.toDegrees(headingRad) % 360.0 + 360.0) % 360.0
            modeledRaw.add(
                RawOdometrySample(
                    timestampMs = BASE_TS_MS + t * 1_000L,
                    latitude = lat,
                    longitude = lon,
                    speedMps = speed,
                    bearingDeg = brgDeg,
                    accuracyMeters = 6.1,
                    worldYawRateRadPerSec = (if (isTurn) -Math.toRadians(15.0) else 0.0) +
                        if (t % 2 == 0) 0.12 else -0.12, // ±6.9 deg/s handlebar weave (ignored by estimator!)
                    wheelSpeedMps = null,
                    isPauseGap = false,
                    wheelStoppedConfirmed = false
                )
            )
            modeledFront.add(pubF)
            modeledRear.add(pubR)
        }
        val modeledSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(modeledRaw)
        val mFront = runEstimatorOnSmoothed(modeledRaw, modeledSmoothed, modeledFront, TRUE_CIRC_M)
        val mRear = runEstimatorOnSmoothed(modeledRaw, modeledSmoothed, modeledRear, TRUE_CIRC_M)
        assertTrue("Modeled 2026-12-19 FRONT must converge & qualify for baseline: $mFront", mFront.isBaselineEligible)
        assertTrue("Modeled 2026-12-19 REAR must converge & qualify for baseline: $mRear", mRear.isBaselineEligible)
        assertTrue(abs(mFront.circumferenceMeters!! - TRUE_CIRC_M) / TRUE_CIRC_M <= 0.005)
        assertTrue(abs(mRear.circumferenceMeters!! - trueRearCirc) / trueRearCirc <= 0.005)
    }

    @Test
    @Tst("TST-SEN-049.1")
    fun testRejectionAndStationarityGuards_rejectsMidRideDeflationTunnelsShortMultipathAndTurns_tstSen049_1() {
        // 1. Mid-ride slow punctures (-1.5% and -2.0% linear deflation) MUST be rejected by stationarity guard
        for (dropRatio in listOf(0.015, 0.020)) {
            val (raw, wDist) = buildStraightRawSamples(
                durationSec = 260,
                speedMps = 6.5,
                trueCircM = TRUE_CIRC_M,
                nominalCircM = TRUE_CIRC_M,
                gnssAccM = 4.0,
                circumferenceAtSec = { s -> TRUE_CIRC_M * (1.0 - dropRatio * (s / 259.0)) }
            )
            val smoothed = ExtendedRtsOdometrySmoother.smoothSamples(raw)
            val res = runEstimatorOnSmoothed(raw, smoothed, wDist, TRUE_CIRC_M)
            assertFalse("Mid-ride slow puncture (-${dropRatio * 100}%) must NOT converge: $res", res.isConverged)
            assertFalse("Mid-ride slow puncture must NEVER be baseline-eligible: $res", res.isBaselineEligible)
            assertEquals("non_stationary_drift", res.rejectionReason)
        }

        // 2. ATT Fused GPS tunnel (hasValidRawGnssFix == false) MUST be rejected even when smoothed pose is populated
        val (tunnelRaw, tunnelWheel) = buildStraightRawSamples(260, 6.5, TRUE_CIRC_M, TRUE_CIRC_M)
        val tunnelSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(tunnelRaw)
        val tunnelRes = runEstimatorOnSmoothed(
            tunnelRaw, tunnelSmoothed, tunnelWheel, TRUE_CIRC_M,
            rawGnssOverride = { _, _ -> false }
        )
        assertFalse("Tunnel-only samples without authentic raw GNSS fix must not converge", tunnelRes.isConverged)
        assertEquals(0, tunnelRes.blockCount)

        // 3. Ultra-short ride (< 600 m qualified) rejected
        val (shortRaw, shortWheel) = buildStraightRawSamples(70, 6.0, TRUE_CIRC_M, TRUE_CIRC_M)
        val shortSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(shortRaw)
        val shortRes = runEstimatorOnSmoothed(shortRaw, shortSmoothed, shortWheel, TRUE_CIRC_M)
        assertFalse("Short < 600 m ride must be rejected: $shortRes", shortRes.isConverged)
        assertNull(shortRes.circumferenceMeters)

        // 4. Severe multipath oscillation (±4% alternating blocks -> high scatter > 2.5%) rejected
        val (multiRaw, multiWheel) = buildStraightRawSamples(
            durationSec = 260,
            speedMps = 6.5,
            trueCircM = TRUE_CIRC_M,
            nominalCircM = TRUE_CIRC_M,
            gnssAccM = 4.0,
            circumferenceAtSec = { s -> if ((s / 40) % 2 == 0) TRUE_CIRC_M * 1.04 else TRUE_CIRC_M * 0.96 }
        )
        val multiSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(multiRaw)
        val multiRes = runEstimatorOnSmoothed(multiRaw, multiSmoothed, multiWheel, TRUE_CIRC_M)
        assertFalse("Severe ±4% multipath must be rejected: $multiRes", multiRes.isConverged)

        // 5. Sharp continuous circle turns (> 12 deg/s) and low-speed (< 3.0 m/s) rejected
        val turnSamples = List(200) { i ->
            val (lat, lon) = metersToLatLon(i * 6.0, 0.0)
            PostWorkoutWheelCircumferenceEstimator.Sample(
                timestampMs = BASE_TS_MS + i * 1_000L,
                smoothedLat = lat,
                smoothedLon = lon,
                smoothedAltitudeM = null,
                smoothedBearingDeg = (i * 18.0) % 360.0, // 18 deg/s > 12 deg/s
                rawAccuracyM = 4.0,
                hasValidRawGnssFix = true,
                isPauseBoundary = false,
                cumulativeWheelDistanceM = i * 6.0
            )
        }
        assertFalse(PostWorkoutWheelCircumferenceEstimator.estimate(turnSamples, TRUE_CIRC_M).isConverged)

        // 6. Tight baseline eligibility gate: 3-block (~750 m) clean ride converges for history, NOT baseline (< 4 blocks / < 1,000 m)
        val (threeBlkRaw, threeBlkWheel) = buildStraightRawSamples(135, 6.0, TRUE_CIRC_M, TRUE_CIRC_M, gnssAccM = 3.5)
        val threeBlkSmoothed = ExtendedRtsOdometrySmoother.smoothSamples(threeBlkRaw)
        val threeBlkRes = runEstimatorOnSmoothed(threeBlkRaw, threeBlkSmoothed, threeBlkWheel, TRUE_CIRC_M)
        assertTrue("3-block ~780 m ride should persist history: $threeBlkRes", threeBlkRes.isConverged)
        assertFalse("3-block < 1,000 m ride must NOT qualify for write-once baseline: $threeBlkRes", threeBlkRes.isBaselineEligible)
    }
}
