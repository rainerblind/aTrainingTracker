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

package com.atrainingtracker.banalservice.devices.radar

import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.odometry.UnicycleOdometryEkf
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-JVM mathematical and edge-case tests for [RadarPoseTrailBuffer] (`REQ-TRK-105.1`, `TST-TRK-105.1`).
 */
class RadarPoseTrailBufferTest {

    private data class SimPose(
        val tsMs: Long,
        val eastM: Double,
        val northM: Double,
        val headingRad: Double,
        val speedMps: Double,
        val yawRateRadPs: Double,
        val arcLengthM: Double
    )

    /** Computes synthetic radar-body `(rangeMeters, lateralOffsetMeters)` of a world target `(tE, tN)` from `riderPose`. */
    private fun worldToRadarBody(riderPose: SimPose, targetE: Double, targetN: Double): Pair<Float, Float> {
        val dE = targetE - riderPose.eastM
        val dN = targetN - riderPose.northM
        val cosH = cos(riderPose.headingRad)
        val sinH = sin(riderPose.headingRad)
        // Forward unit vector = (cosH, sinH), Right unit vector = (sinH, -cosH)
        // Target behind rider has range = -(dE*cosH + dN*sinH) > 0, lateral = dE*sinH - dN*cosH
        val range = -(dE * cosH + dN * sinH)
        val lateral = dE * sinH - dN * cosH
        return Pair(range.toFloat(), lateral.toFloat())
    }

    /** Generates a constant-radius circular arc trajectory (`radius > 0` curves left / CCW). */
    private fun generateCircleArc(
        radiusM: Double,
        speedMps: Double,
        totalDistanceM: Double,
        dtMs: Long = 20L,
        startTsMs: Long = 10_000L,
        initialHeadingRad: Double = 0.0
    ): List<SimPose> {
        val omega = speedMps / radiusM
        val steps = (totalDistanceM / (speedMps * (dtMs / 1000.0))).toInt()
        val result = ArrayList<SimPose>(steps + 1)
        var east = 0.0
        var north = 0.0
        var heading = initialHeadingRad
        var arc = 0.0
        val dtSec = dtMs / 1000.0
        for (i in 0..steps) {
            val ts = startTsMs + i * dtMs
            result.add(SimPose(ts, east, north, UnicycleOdometryEkf.normalizeAngle(heading), speedMps, omega, arc))
            val stepM = speedMps * dtSec
            val midH = heading + 0.5 * omega * dtSec
            east += stepM * cos(midH)
            north += stepM * sin(midH)
            heading += omega * dtSec
            arc += stepM
        }
        return result
    }

    @Test
    @Tst("TST-TRK-105.1")
    fun projectTargetToRoadFrame_gentleCurveSBendWeaveLatencyTauAndHairpinWindow_tstTrk105_1() {
        // 1. Gentle R=40 m and R=50 m curves with car following directly on rider's lane at 20..80 m
        for (radius in listOf(40.0, 50.0)) {
            val buffer = RadarPoseTrailBuffer()
            val poses = generateCircleArc(radiusM = radius, speedMps = 8.0, totalDistanceM = 160.0)
            for (p in poses) {
                buffer.recordPose(p.tsMs, p.eastM, p.northM, p.headingRad, p.speedMps, p.yawRateRadPs, PhoneCarriageMode.BIKE_HANDLEBAR)
            }
            val riderNow = poses.last()
            for (arcBehind in listOf(20.0, 40.0, 60.0)) {
                val carPose = poses.minBy { abs((riderNow.arcLengthM - it.arcLengthM) - arcBehind) }
                val (rawRange, rawLat) = worldToRadarBody(riderNow, carPose.eastM, carPose.northM)
                assertTrue("Raw chord offset at R=$radius, d=$arcBehind must be large (was $rawLat)", abs(rawLat) > 3.5f)
                val projected = buffer.projectTargetToRoadFrame(rawRange, rawLat, riderNow.tsMs, latencyOffsetMs = 0L)
                assertNotNull("Curve projection at R=$radius, d=$arcBehind must succeed", projected)
                assertTrue(
                    "Projected lateral error at R=$radius, d=$arcBehind must stay < 0.30 m (was ${projected!!.roadLateralMeters})",
                    abs(projected.roadLateralMeters) < 0.30f
                )
            }
            // Car overtaking 2.0 m to the left of the road centerline at 40 m behind
            val carPassingBase = poses.minBy { abs((riderNow.arcLengthM - it.arcLengthM) - 40.0) }
            val leftOffsetE = carPassingBase.eastM - 2.0 * sin(carPassingBase.headingRad)
            val leftOffsetN = carPassingBase.northM + 2.0 * cos(carPassingBase.headingRad)
            val (rawPassRange, rawPassLat) = worldToRadarBody(riderNow, leftOffsetE, leftOffsetN)
            val projectedPass = buffer.projectTargetToRoadFrame(rawPassRange, rawPassLat, riderNow.tsMs, latencyOffsetMs = 0L)
            assertNotNull(projectedPass)
            assertEquals(-2.0f, projectedPass!!.roadLateralMeters, 0.30f)
        }

        // 2. S-bend (left turn then right turn) with trailing car on centerline
        run {
            val buffer = RadarPoseTrailBuffer()
            val speed = 8.0
            val dtMs = 20L
            val dtSec = dtMs / 1000.0
            val poses = ArrayList<SimPose>()
            var east = 0.0
            var north = 0.0
            var heading = 0.0
            var arc = 0.0
            for (i in 0..1000) { // 160 m total
                val ts = 20_000L + i * dtMs
                val omega = if (arc < 80.0) speed / 45.0 else -speed / 45.0
                poses.add(SimPose(ts, east, north, UnicycleOdometryEkf.normalizeAngle(heading), speed, omega, arc))
                buffer.recordPose(ts, east, north, heading, speed, omega, PhoneCarriageMode.BIKE_HANDLEBAR)
                val midH = heading + 0.5 * omega * dtSec
                east += speed * dtSec * cos(midH)
                north += speed * dtSec * sin(midH)
                heading += omega * dtSec
                arc += speed * dtSec
            }
            val riderNow = poses.last()
            val carPose = poses.minBy { abs((riderNow.arcLengthM - it.arcLengthM) - 55.0) }
            val (rawRange, rawLat) = worldToRadarBody(riderNow, carPose.eastM, carPose.northM)
            val projected = buffer.projectTargetToRoadFrame(rawRange, rawLat, riderNow.tsMs, latencyOffsetMs = 0L)
            assertNotNull(projected)
            assertTrue("S-bend projection must stay < 0.30 m (was ${projected!!.roadLateralMeters})", abs(projected.roadLateralMeters) < 0.30f)
        }

        // 3. Physical 4.5-degree curved bike weave at 60 m behind (~4.1 m raw sweep -> < 0.30 m projected)
        run {
            val buffer = RadarPoseTrailBuffer(); val speed = 8.0; val dtMs = 20L; val dtSec = 0.02
            var ts = 30_000L; var east = 0.0; var north = 0.0; var heading = 0.0; var arc = 0.0
            val poses = ArrayList<SimPose>(564)
            // 74 m straight followed by a smooth 16 m curve turning the rear frame to +4.5 degrees
            val turnOmega = (Math.toRadians(4.5) / 16.0) * speed
            for (i in 0..563) {
                val omega = if (arc < 74.0) 0.0 else turnOmega
                poses.add(SimPose(ts, east, north, UnicycleOdometryEkf.normalizeAngle(heading), speed, omega, arc))
                buffer.recordPose(ts, east, north, heading, speed, omega, PhoneCarriageMode.BIKE_HANDLEBAR)
                val midH = heading + 0.5 * omega * dtSec
                east += speed * dtSec * cos(midH); north += speed * dtSec * sin(midH)
                heading += omega * dtSec; arc += speed * dtSec; ts += dtMs
            }
            val riderPose = poses.last()
            val carPose = poses.minBy { abs((riderPose.arcLengthM - it.arcLengthM) - 60.0) }
            val (rawRange, rawLat) = worldToRadarBody(riderPose, carPose.eastM, carPose.northM)
            assertTrue("Physical 4.5-deg frame weave at 60 m must induce > 3.5 m raw sweep (was $rawLat)", abs(rawLat) > 3.5f)
            val projected = buffer.projectTargetToRoadFrame(rawRange, rawLat, riderPose.tsMs, latencyOffsetMs = 0L)
            assertNotNull(projected)
            assertTrue("Physical weave road lateral must stay < 0.30 m (was ${projected!!.roadLateralMeters})", abs(projected.roadLateralMeters) < 0.30f)
        }

        // 4. Latency tau (0..500 ms) interpolation across ±pi heading wrap-around
        run {
            val buffer = RadarPoseTrailBuffer()
            // Curve crossing ±pi heading boundary (initial heading near +pi - 0.15 rad, turning CCW across pi -> -pi)
            val poses = generateCircleArc(
                radiusM = 30.0,
                speedMps = 8.0,
                totalDistanceM = 120.0,
                dtMs = 40L,
                startTsMs = 40_000L,
                initialHeadingRad = PI - 0.8
            )
            for (p in poses) {
                buffer.recordPose(p.tsMs, p.eastM, p.northM, p.headingRad, p.speedMps, p.yawRateRadPs, PhoneCarriageMode.BIKE_HANDLEBAR)
            }
            val nowPose = poses.last()
            val tauMs = 200L
            val delayedPose = poses.minBy { abs(it.tsMs - (nowPose.tsMs - tauMs)) }
            val carPose = poses.minBy { abs((delayedPose.arcLengthM - it.arcLengthM) - 40.0) }
            // Radar measured at t_now - tau (using delayedPose), arrives at nowPose.tsMs
            val (rawRange, rawLat) = worldToRadarBody(delayedPose, carPose.eastM, carPose.northM)
            val withTau = buffer.projectTargetToRoadFrame(rawRange, rawLat, nowPose.tsMs, latencyOffsetMs = tauMs)
            val withoutTau = buffer.projectTargetToRoadFrame(rawRange, rawLat, nowPose.tsMs, latencyOffsetMs = 0L)
            assertNotNull(withTau)
            assertNotNull(withoutTau)
            assertTrue(
                "tau=200ms compensation across ±pi wrap must stay < 0.30 m (was ${withTau!!.roadLateralMeters})",
                abs(withTau.roadLateralMeters) < 0.30f
            )
            assertTrue(
                "tau compensation must significantly reduce residual error vs tau=0 (${abs(withTau.roadLateralMeters)} vs ${abs(withoutTau!!.roadLateralMeters)})",
                abs(withTau.roadLateralMeters) < abs(withoutTau.roadLateralMeters) * 0.35f
            )
        }

        // 5. Tight 180-degree hairpin (R=10 m): bounded arc-length window must NOT snap to opposite hairpin branch
        run {
            val buffer = RadarPoseTrailBuffer()
            val speed = 6.0
            val dtMs = 20L
            val dtSec = dtMs / 1000.0
            val poses = ArrayList<SimPose>()
            var east = 0.0
            var north = 0.0
            var heading = 0.0
            var arc = 0.0
            var ts = 50_000L
            fun advance(omega: Double, distM: Double) {
                val n = (distM / (speed * dtSec)).toInt()
                for (i in 0 until n) {
                    poses.add(SimPose(ts, east, north, UnicycleOdometryEkf.normalizeAngle(heading), speed, omega, arc))
                    buffer.recordPose(ts, east, north, heading, speed, omega, PhoneCarriageMode.BIKE_HANDLEBAR)
                    val midH = heading + 0.5 * omega * dtSec
                    east += speed * dtSec * cos(midH)
                    north += speed * dtSec * sin(midH)
                    heading += omega * dtSec
                    arc += speed * dtSec
                    ts += dtMs
                }
            }
            // Inbound straight 70 m east, 180-deg left hairpin (R=10 m, arc=pi*10=31.4 m), outbound straight 60 m west
            advance(0.0, 70.0)
            advance(speed / 10.0, PI * 10.0)
            advance(0.0, 60.0)

            val riderNow = poses.last()
            // Car is 15 m behind rider on the outbound leg (with 2.0 m left offset), while inbound leg runs parallel 20 m south
            val carBase = poses.minBy { abs((riderNow.arcLengthM - it.arcLengthM) - 15.0) }
            // Rider is heading west (heading = pi), so left = south (negative North)
            val carE = carBase.eastM
            val carN = carBase.northM - 2.0
            val (rawRange, rawLat) = worldToRadarBody(riderNow, carE, carN)
            val projected = buffer.projectTargetToRoadFrame(rawRange, rawLat, riderNow.tsMs, latencyOffsetMs = 0L)
            assertNotNull("Hairpin bounded projection must succeed", projected)
            assertEquals("Hairpin car must project onto outbound leg (-2.0 m), not opposite inbound leg", -2.0f, projected!!.roadLateralMeters, 0.30f)
        }
    }

    @Test
    @Tst("TST-TRK-105.1")
    fun projectTargetToRoadFrame_gracefulBypassLowSpeedPocketStaleShortTrailResetAndNaN_tstTrk105_1() {
        val buffer = RadarPoseTrailBuffer()
        val speed = 8.0
        var ts = 10_000L
        var east = 0.0

        // Build 60 m straight trail with interleaved 50 Hz gyro (20 ms) and 1 Hz GNSS lagged by 250 ms
        for (i in 0..375) {
            buffer.recordPose(ts, east, 0.0, 0.0, speed, 0.05, PhoneCarriageMode.BIKE_HANDLEBAR)
            // Interleaved 1-Hz GNSS arrival lagged 250 ms behind latest 50-Hz gyro pose (<= 2_000 ms skew)
            if (i > 20 && i % 50 == 0) {
                buffer.recordPose(ts - 250L, east - 2.0, 0.0, 0.0, speed, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)
            }
            east += speed * 0.02
            ts += 20L
        }
        val latestTs = ts - 20L
        val crumbsBeforeSkew = buffer.breadcrumbCountForTest()
        assertTrue("Interleaved 150-400 ms lagged 1 Hz GNSS must NOT wipe trail", crumbsBeforeSkew >= 25)
        assertNotNull(
            "Projection must succeed cleanly after interleaved multi-stream skew",
            buffer.projectTargetToRoadFrame(30f, -1.5f, latestTs, latencyOffsetMs = 150L)
        )

        // Short trail (< target range) -> safe null bypass
        assertNull("Target beyond trail length must return null", buffer.projectTargetToRoadFrame(120f, 0f, latestTs))

        // Stale pose (> 1.5 s) -> safe null bypass & yaw query returns 0.0
        assertNull("Stale pose > 1500 ms must bypass", buffer.projectTargetToRoadFrame(30f, 0f, latestTs + 1_600L))
        assertEquals(0.0, buffer.queryLatestEligibleYawRateAbs(latestTs + 1_600L), 1e-9)

        // NaN / Inf / non-positive range -> safe null bypass, zero crash
        assertNull(buffer.projectTargetToRoadFrame(Float.NaN, 0f, latestTs))
        assertNull(buffer.projectTargetToRoadFrame(30f, Float.NaN, latestTs))
        assertNull(buffer.projectTargetToRoadFrame(Float.POSITIVE_INFINITY, 0f, latestTs))
        assertNull(buffer.projectTargetToRoadFrame(0f, 0f, latestTs))
        assertNull(buffer.projectTargetToRoadFrame(-5f, 0f, latestTs))
        buffer.recordPose(latestTs + 20L, Double.NaN, 0.0, 0.0, speed, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)
        assertNotNull("NaN recordPose must be rejected without corrupting buffer", buffer.projectTargetToRoadFrame(30f, 0f, latestTs))

        // Genuine clock rewind (> 2_000 ms) -> auto-clear
        buffer.recordPose(latestTs - 2_500L, east, 0.0, 0.0, speed, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)
        assertEquals("Clock rewind > 2000 ms must auto-clear trail", 1, buffer.breadcrumbCountForTest())

        // Rebuild trail then test non-handlebar carriage modes (POCKET, HANDHELD, STATIONARY, UNKNOWN)
        for (mode in listOf(
            PhoneCarriageMode.BIKE_FRONT_POCKET,
            PhoneCarriageMode.BIKE_JERSEY_BACK,
            PhoneCarriageMode.RUN_HANDHELD,
            PhoneCarriageMode.STATIONARY,
            PhoneCarriageMode.UNKNOWN
        )) {
            buffer.clear()
            var t2 = 50_000L
            var e2 = 0.0
            for (i in 0..200) {
                buffer.recordPose(t2, e2, 0.0, 0.0, 8.0, 0.2, mode)
                e2 += 0.32
                t2 += 40L
            }
            assertNull("Carriage mode $mode must bypass Layer 1", buffer.projectTargetToRoadFrame(25f, 0f, t2 - 40L))
            assertEquals("Carriage mode $mode must gate yaw rate to 0.0", 0.0, buffer.queryLatestEligibleYawRateAbs(t2 - 40L), 1e-9)
        }

        // Low speed (< 1.5 m/s) -> safe bypass
        buffer.clear()
        var t3 = 80_000L
        var e3 = 0.0
        for (i in 0..200) {
            buffer.recordPose(t3, e3, 0.0, 0.0, 1.0, 0.3, PhoneCarriageMode.BIKE_HANDLEBAR)
            e3 += 0.04
            t3 += 40L
        }
        assertNull("Speed < 1.5 m/s must bypass Layer 1", buffer.projectTargetToRoadFrame(5f, 0f, t3 - 40L))
        assertEquals(0.0, buffer.queryLatestEligibleYawRateAbs(t3 - 40L), 1e-9)

        // > 5_000 ms gap and > 50 m ENU jump auto-clear
        buffer.clear()
        for (i in 0..50) {
            buffer.recordPose(100_000L + i * 200L, i * 2.0, 0.0, 0.0, 10.0, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)
        }
        assertTrue(buffer.breadcrumbCountForTest() >= 40)
        buffer.recordPose(100_000L + 50 * 200L + 6_000L, 102.0, 0.0, 0.0, 10.0, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)
        assertEquals("Gap > 5000 ms must auto-clear trail", 1, buffer.breadcrumbCountForTest())

        for (i in 1..30) {
            buffer.recordPose(116_000L + i * 200L, 102.0 + i * 2.0, 0.0, 0.0, 10.0, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)
        }
        assertTrue(buffer.breadcrumbCountForTest() >= 25)
        buffer.recordPose(116_000L + 31 * 200L, 250.0, 0.0, 0.0, 10.0, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)
        assertEquals("Position jump > 50 m must auto-clear trail", 1, buffer.breadcrumbCountForTest())

        // Explicit clear()
        buffer.clear()
        assertEquals(0, buffer.breadcrumbCountForTest())
        assertEquals(0, buffer.recentPoseCountForTest())
        assertEquals(0.0, buffer.totalArcLengthForTest(), 1e-9)
    }

    @Test
    @Tst("TST-TRK-105.1")
    fun projectTargetToRoadFrame_curveBoundaryOvershootPastTrailEnds_returnsNullInsteadOfPhantomLateral_tstTrk105_1() {
        // 1. Curve chord < arc length (start-of-trail overshoot):
        //    Rider traverses a 90-deg left arc of radius R = 30 m (arc = 47.12 m, chord = 42.43 m).
        //    A following car is 8 m BEFORE the trail's earliest point along the initial eastbound tangent
        //    at (-8, 0). Its Euclidean distance from rider (30, 30) is hypot(38, 30) = 48.41 m, or place
        //    it 5 m before start at (-5, 0) -> dEuclid = hypot(35, 30) = 46.10 m < arcLength 47.12 m!
        //    hasEnoughTrail passes, yet the car overshoots past the oldest evaluated segment start by 5 m.
        val buffer = RadarPoseTrailBuffer()
        val radius = 30.0
        val speed = 10.0
        val omega = speed / radius
        val totalArc = (PI / 2.0) * radius // 47.12 m
        val dt = 0.02
        val steps = (totalArc / (speed * dt)).toInt()
        var ts = 200_000L
        lateinit var riderNow: SimPose
        for (i in 0..steps) {
            val theta = (i * dt) * omega
            val e = radius * sin(theta)
            val n = radius * (1.0 - cos(theta))
            val heading = theta
            buffer.recordPose(ts, e, n, heading, speed, omega, PhoneCarriageMode.BIKE_HANDLEBAR)
            riderNow = SimPose(ts, e, n, heading, speed, omega, i * dt * speed)
            ts += 20L
        }
        val (startRawRange, startRawLat) = worldToRadarBody(riderNow, targetE = -5.0, targetN = 0.0)
        assertTrue("Chord distance must be < total arc so hasEnoughTrail passes", hypot(startRawRange.toDouble(), startRawLat.toDouble()) < riderNow.arcLengthM)
        assertNull(
            "Target overshooting > 0.5 m past oldest evaluated segment start must return null, not phantom lateral",
            buffer.projectTargetToRoadFrame(startRawRange, startRawLat, riderNow.tsMs, latencyOffsetMs = 0L)
        )

        // 2. Overshoot past newest evaluated segment end (ahead of sMax on straight/curved trail):
        //    Rider rides 120 m east; target at d = 35 m behind rider (E = 85 m), lateral = 55 m ->
        //    dEuclid = 65.19 m, sTarget = 54.81 m, wFwd = 13.04 m -> sMax = 67.85 m, so target at E = 85 m
        //    overshoots newest evaluated segment end (~68 m) by ~17 m (> 0.5 m) and must return null.
        buffer.clear()
        var t2 = 300_000L
        for (i in 0..600) {
            buffer.recordPose(t2, i * 0.2, 0.0, 0.0, 10.0, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)
            t2 += 20L
        }
        assertNull(
            "Target overshooting > 0.5 m past newest evaluated segment end must return null",
            buffer.projectTargetToRoadFrame(35f, 55f, t2 - 20L, latencyOffsetMs = 0L)
        )

        // 3. Interior polyline vertex (s = 0/1 at an interior corner) must STILL project cleanly (C^0 preserved):
        buffer.clear()
        var t3 = 400_000L
        val cornerPoses = mutableListOf<SimPose>()
        // 50 m east, then 50 m north (90-deg corner at (50, 0))
        for (i in 0..250) {
            val e = i * 0.2
            buffer.recordPose(t3, e, 0.0, 0.0, 10.0, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)
            cornerPoses.add(SimPose(t3, e, 0.0, 0.0, 10.0, 0.0, e))
            t3 += 20L
        }
        for (i in 1..250) {
            val n = i * 0.2
            buffer.recordPose(t3, 50.0, n, PI / 2.0, 10.0, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)
            cornerPoses.add(SimPose(t3, 50.0, n, PI / 2.0, 10.0, 0.0, 50.0 + n))
            t3 += 20L
        }
        val cornerRider = cornerPoses.last()
        // Target 1.0 m outside the 90-deg interior corner at (51.0, -1.0) -> closest point is interior vertex (50, 0)
        val (cornerRange, cornerLat) = worldToRadarBody(cornerRider, targetE = 51.0, targetN = -1.0)
        val cornerProj = buffer.projectTargetToRoadFrame(cornerRange, cornerLat, cornerRider.tsMs, latencyOffsetMs = 0L)
        assertNotNull("Interior vertex outside corner must preserve C^0 projection (not falsely rejected)", cornerProj)
        assertEquals(sqrt(2.0).toFloat(), cornerProj!!.roadLateralMeters, 0.25f)
    }

    @Test
    @Tst("TST-TRK-105.1")
    fun projectTargetToRoadFrame_rearFrameTrailTangentRejectsHandlebarWobbleAndPreservesSharpCurves_tstTrk105_1() {
        // 1. G2 zero-safe sign preservation in computeEffectiveYawRate() + minmod unit checks
        val wobble8DegRad = Math.toRadians(8.0)
        val peakZeroOmega = RadarPoseTrailBuffer.computeEffectiveYawRate(0.0, wobble8DegRad, 0.0)
        assertTrue("Peak wobble (poseYaw=0, steer=8 deg) must produce > 0.20 rad/s (was $peakZeroOmega)", peakZeroOmega > 0.20)
        val negYaw = RadarPoseTrailBuffer.computeEffectiveYawRate(-0.10, wobble8DegRad, 0.0)
        assertTrue("Negative poseYaw must preserve negative sign (was $negYaw)", negYaw < -0.20)
        assertEquals("Steer <= 2.0 deg deadband must add 0.0 yaw penalty", 0.0, RadarPoseTrailBuffer.computeEffectiveYawRate(0.0, Math.toRadians(1.9), 0.0), 1e-9)
        assertEquals("Non-finite input must yield 0.0", 0.0, RadarPoseTrailBuffer.computeEffectiveYawRate(Double.NaN, 0.0, 0.0), 1e-9)
        assertEquals(0.0, RadarPoseTrailBuffer.minmod(0.2, -0.1), 1e-9)
        assertEquals(0.1, RadarPoseTrailBuffer.minmod(0.2, 0.1), 1e-9)
        assertEquals(-0.1, RadarPoseTrailBuffer.minmod(-0.2, -0.1), 1e-9)

        // 2. Straightaway handlebar balance wobble (±3..8 deg 1..2 Hz + 24.8 deg peak) at r = 80..125 m
        run {
            val buffer = RadarPoseTrailBuffer()
            val speed = 7.0
            var ts = 10_000L
            for (k in 0..1000) { // 140 m straight with tiny +/-0.05 m EKF ripple and continuous handlebar wobble
                val tSec = k * 0.02
                val e = speed * tSec
                val n = 0.05 * sin(2.0 * PI * 1.5 * tSec)
                val hb = Math.toRadians(6.0 * sin(2.0 * PI * 1.5 * tSec))
                val om = Math.toRadians(6.0) * 2.0 * PI * 1.5 * cos(2.0 * PI * 1.5 * tSec)
                buffer.recordPose(ts, e, n, hb, speed, om, PhoneCarriageMode.BIKE_HANDLEBAR)
                ts += 20L
            }
            // Peak 24.8 deg handlebar excursion with zero instantaneous gyro rate (peak of swing)
            val ePeak = speed * 1001 * 0.02
            buffer.recordPose(ts, ePeak, 0.0, Math.toRadians(24.8), speed, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)
            val proj100 = buffer.projectTargetToRoadFrame(100f, 0f, ts, latencyOffsetMs = 0L)
            assertNotNull("Straightaway 100 m wobble projection must succeed", proj100)
            assertTrue("24.8 deg handlebar spike at 100 m must stay < 0.80 m (was ${proj100!!.roadLateralMeters})", abs(proj100.roadLateralMeters) < 0.80f)
            assertTrue("Peak wobble (poseYaw=0) must expose elevated effective yaw > 0.60 rad/s (was ${proj100.yawRateRadPs})", abs(proj100.yawRateRadPs) > 0.60)
            // Pure dead-straight trail + 24.8 deg spike -> near 0.0 m
            buffer.clear()
            var tPure = 20_000L
            for (i in 0..80) {
                buffer.recordPose(tPure, i * 2.0, 0.0, if (i == 80) Math.toRadians(24.8) else 0.0, 8.0, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)
                tPure += 250L
            }
            val pureProj = buffer.projectTargetToRoadFrame(125f, 0f, tPure - 250L, latencyOffsetMs = 0L)
            assertNotNull(pureProj)
            assertTrue("Pure straight trail + 24.8 deg handlebar spike at 125 m must project < 0.05 m (was ${pureProj!!.roadLateralMeters})", abs(pureProj.roadLateralMeters) < 0.05f)
        }

        // 3. Sharp R = 20 m & R = 30 m constant curves + R = 20 m curve entry/exit + ring wrap (> 160 crumbs) across ±pi
        for (radius in listOf(20.0, 30.0)) {
            val buffer = RadarPoseTrailBuffer()
            val poses = generateCircleArc(radiusM = radius, speedMps = 6.0, totalDistanceM = 360.0, initialHeadingRad = PI - 1.0)
            for (p in poses) {
                buffer.recordPose(p.tsMs, p.eastM, p.northM, p.headingRad, p.speedMps, p.yawRateRadPs, PhoneCarriageMode.BIKE_HANDLEBAR)
            }
            assertEquals("360 m arc must wrap 160-slot breadcrumb ring", RadarPoseTrailBuffer.BREADCRUMB_CAPACITY, buffer.breadcrumbCountForTest())
            val now = poses.last()
            val car = poses.minBy { abs((now.arcLengthM - it.arcLengthM) - 30.0) }
            val (rawR, rawL) = worldToRadarBody(now, car.eastM, car.northM)
            val proj = buffer.projectTargetToRoadFrame(rawR, rawL, now.tsMs, latencyOffsetMs = 0L)
            assertNotNull("Wrapped R=$radius curve projection must succeed", proj)
            assertTrue("Wrapped R=$radius curve must stay < 0.30 m (was ${proj!!.roadLateralMeters})", abs(proj.roadLateralMeters) < 0.30f)
        }
        // R = 20 m curve exit back to straight -> converges cleanly (< 0.30 m)
        run {
            val buffer = RadarPoseTrailBuffer()
            val speed = 6.0; val dt = 0.02; var e = 0.0; var n = 0.0; var h = 0.0; var arc = 0.0; var ts = 45_000L
            val exitPoses = ArrayList<SimPose>(751)
            for (k in 0..750) { // 40 m R=20 m left curve, then 50 m straight
                val om = if (arc < 40.0) speed / 20.0 else 0.0
                exitPoses.add(SimPose(ts, e, n, UnicycleOdometryEkf.normalizeAngle(h), speed, om, arc))
                buffer.recordPose(ts, e, n, h, speed, om, PhoneCarriageMode.BIKE_HANDLEBAR)
                val hm = h + 0.5 * om * dt
                e += speed * cos(hm) * dt; n += speed * sin(hm) * dt; h += om * dt; arc += speed * dt; ts += 20L
            }
            val now = exitPoses.last(); val car = exitPoses.minBy { abs((now.arcLengthM - it.arcLengthM) - 35.0) }
            val (rR, rL) = worldToRadarBody(now, car.eastM, car.northM)
            val exitProj = buffer.projectTargetToRoadFrame(rR, rL, now.tsMs, latencyOffsetMs = 0L)
            assertNotNull(exitProj)
            assertTrue("R=20 m curve exit must stay < 0.30 m (was ${exitProj!!.roadLateralMeters})", abs(exitProj.roadLateralMeters) < 0.30f)
        }

        // 4. G3 strict tau-tip polyline isolation: post-tau abrupt turn MUST NOT contaminate tau-delayed projection
        run {
            val buffer = RadarPoseTrailBuffer()
            var ts = 50_000L; var e = 0.0; var n = 0.0
            for (i in 0..400) { // 64 m straight East at 8 m/s
                buffer.recordPose(ts, e, n, 0.0, 8.0, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)
                e += 0.16; ts += 20L
            }
            val preTurnTs = ts - 20L
            // Abrupt 45 deg left turn over the final 300 ms (post-tau!)
            val turnRad = Math.toRadians(45.0)
            for (i in 1..15) {
                e += 0.16 * cos(turnRad); n += 0.16 * sin(turnRad)
                buffer.recordPose(ts, e, n, turnRad, 8.0, 2.5, PhoneCarriageMode.BIKE_HANDLEBAR)
                ts += 20L
            }
            val nowTs = ts - 20L
            val projTau = buffer.projectTargetToRoadFrame(40f, 0f, nowTs, latencyOffsetMs = nowTs - preTurnTs)
            assertNotNull("tau-tip projection before abrupt post-tau turn must succeed", projTau)
            assertTrue("tau-tip isolation must reject post-tau turn contamination (< 0.25 m, was ${projTau!!.roadLateralMeters})", abs(projTau.roadLateralMeters) < 0.25f)
        }

        // 5. G1 short-trail tiers (< 2 m, 2..8 m, 8..16 m) & degenerate-loop fallback (never Tier 2 -> Tier 3)
        run {
            val buffer = RadarPoseTrailBuffer()
            // Bootstrap (< 2 m span): uses pose.headingRad cleanly
            val bootBuf = RadarPoseTrailBuffer()
            bootBuf.recordPose(65_000L, 0.0, 0.0, 0.0, 8.0, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)
            bootBuf.recordPose(65_180L, 1.44, 0.0, 0.0, 8.0, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)
            val bootProj = bootBuf.projectTargetToRoadFrame(1.0f, 0f, 65_180L, latencyOffsetMs = 0L)
            assertNotNull("Bootstrap (< 2 m span) must project via pose.headingRad", bootProj)
            assertTrue("Bootstrap projection must stay < 0.10 m (was ${bootProj!!.roadLateralMeters})", abs(bootProj.roadLateralMeters) < 0.10f)

            // Tier 3 (2..8 m span): 6 m straight trail with +10 deg handlebar wobble -> chord rejects wobble!
            for (i in 0..15) {
                buffer.recordPose(70_000L + i * 50L, i * 0.4, 0.0, Math.toRadians(10.0), 8.0, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)
            }
            val tier3Proj = buffer.projectTargetToRoadFrame(4f, 0f, 70_750L, latencyOffsetMs = 0L)
            assertNotNull(tier3Proj)
            assertTrue("Tier 3 (6 m span) single chord must reject +10 deg handlebar wobble (< 0.10 m, was ${tier3Proj!!.roadLateralMeters})", abs(tier3Proj.roadLateralMeters) < 0.10f)

            // Tier 2 (8..16 m span): 12 m R=30 m curve -> 2-chord osculating stays < 0.30 m
            buffer.clear()
            val medPoses = generateCircleArc(radiusM = 30.0, speedMps = 6.0, totalDistanceM = 12.0, startTsMs = 80_000L)
            for (p in medPoses) buffer.recordPose(p.tsMs, p.eastM, p.northM, p.headingRad, p.speedMps, p.yawRateRadPs, PhoneCarriageMode.BIKE_HANDLEBAR)
            val mNow = medPoses.last()
            val mCar = medPoses.minBy { abs((mNow.arcLengthM - it.arcLengthM) - 8.0) }
            val (mR, mL) = worldToRadarBody(mNow, mCar.eastM, mCar.northM)
            val tier2Proj = buffer.projectTargetToRoadFrame(mR, mL, mNow.tsMs, latencyOffsetMs = 0L)
            assertNotNull(tier2Proj)
            assertTrue("Tier 2 (12 m span) R=30 m curve must stay < 0.30 m (was ${tier2Proj!!.roadLateralMeters})", abs(tier2Proj.roadLateralMeters) < 0.30f)

            // G1 Degenerate > 90-deg reversal in last 4 m (span >= 16 m): must fall back to pose.headingRad (NOT Tier 3!)
            buffer.clear()
            var tDeg = 90_000L
            for (i in 0..20) { // 40 m East (heading = 0)
                buffer.recordPose(tDeg, i * 2.0, 0.0, 0.0, 8.0, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)
                tDeg += 250L
            }
            // Instant 180-deg reversal back West for 4 m (|dpsiShort| = pi > pi/2!), pose heading = PI (West)
            buffer.recordPose(tDeg, 38.0, 0.0, PI, 8.0, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)
            buffer.recordPose(tDeg + 250L, 36.0, 0.0, PI, 8.0, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)
            // With fallback to pose.headingRad=PI, target behind rider (d=4 m, x=0) projects to E = 36 - 4*(-1) = 40 m -> on trail (0 m)
            val degProj = buffer.projectTargetToRoadFrame(4f, 0f, tDeg + 250L, latencyOffsetMs = 0L)
            assertNotNull("Degenerate >90 deg Tier-2 failure must safely fall back to pose.headingRad", degProj)
            assertTrue("Degenerate reversal fallback must stay finite and on-trail (< 0.25 m, was ${degProj!!.roadLateralMeters})", abs(degProj.roadLateralMeters) < 0.25f)
        }
    }

    @Test
    @Tst("TST-CON-030.4")
    fun testQueryRecentTurnSnapshot_detectsSharpTurnAndRoundaboutWhileCancelingHandlebarWobble() {
        // 1. 90-deg turn over 2.0 s in pocket carriage mode -> carriage-agnostic detection
        val turnBuf = RadarPoseTrailBuffer()
        val omega = (PI / 2.0) / 2.0 // ~0.785 rad/s
        for (i in 0..40) {
            val t = 1_000L + i * 50L
            val h = omega * (i * 0.05)
            turnBuf.recordPose(t, i * 0.3, i * 0.1, h, 5.0, omega, PhoneCarriageMode.BIKE_JERSEY_BACK)
        }
        val turnSnap = turnBuf.queryRecentTurnSnapshot(3_000L)
        assertEquals(PI / 2.0, turnSnap.absHeadingDeltaRad, 0.05)
        assertEquals(omega, turnSnap.absSustainedYawRateRadPs, 0.05)

        // 2. Straight road with +-8 deg 1-Hz handlebar steering wobble -> cancels over 2.0 s window
        val wobbleBuf = RadarPoseTrailBuffer()
        val ampRad = Math.toRadians(8.0)
        for (i in 0..40) {
            val t = 10_000L + i * 50L
            val sec = i * 0.05
            val h = ampRad * kotlin.math.sin(2.0 * PI * sec)
            val yaw = ampRad * 2.0 * PI * kotlin.math.cos(2.0 * PI * sec)
            wobbleBuf.recordPose(t, sec * 8.0, 0.0, h, 8.0, yaw, PhoneCarriageMode.BIKE_HANDLEBAR)
        }
        val wobbleSnap = wobbleBuf.queryRecentTurnSnapshot(12_000L)
        assertTrue("Handlebar wobble net heading delta must stay < 10 deg (was ${Math.toDegrees(wobbleSnap.absHeadingDeltaRad)})", wobbleSnap.absHeadingDeltaRad < Math.toRadians(10.0))
        assertTrue("Handlebar wobble mean signed yaw rate must cancel < 0.10 rad/s (was ${wobbleSnap.absSustainedYawRateRadPs})", wobbleSnap.absSustainedYawRateRadPs < 0.10)

        // 3. Stale (> 1.5 s) or slow (< 1.5 m/s) pose degrades cleanly to zero snapshot
        val staleSnap = turnBuf.queryRecentTurnSnapshot(5_000L)
        assertEquals(0.0, staleSnap.absHeadingDeltaRad, 1e-6)
        assertEquals(0.0, staleSnap.absSustainedYawRateRadPs, 1e-6)

        val slowBuf = RadarPoseTrailBuffer()
        slowBuf.recordPose(1_000L, 0.0, 0.0, 0.0, 0.8, 0.6, PhoneCarriageMode.BIKE_HANDLEBAR)
        slowBuf.recordPose(2_000L, 0.5, 0.5, 0.6, 0.8, 0.6, PhoneCarriageMode.BIKE_HANDLEBAR)
        assertEquals(0.0, slowBuf.queryRecentTurnSnapshot(2_000L).absHeadingDeltaRad, 1e-6)
    }

    @Test
    @Tst("TST-TRK-105.1")
    fun projectTargetToRoadFrame_postTurnPerpendicularStreetGuardRejectsCrossTrackSpikes_tstTrk105_1() {
        // Cyclist rides 100 m East, makes a 90-deg left turn (R = 8 m) onto a Northbound street,
        // and continues 6..50 m North. Cars driving straight behind on the NEW Northbound street
        // at 40..85 m (rawLat in [-2.5, +2.5] m) must NEVER snap (+10..+19 m) onto the perpendicular
        // Eastbound pre-turn trail; cars already on the new street (15..25 m behind) still project cleanly.
        for (postTurnMeters in listOf(6, 12, 20, 30, 50)) {
            val buffer = RadarPoseTrailBuffer()
            val speed = 8.0
            val dtMs = 40L
            val dtSec = dtMs / 1000.0
            var ts = 10_000L
            var e = 0.0
            var n = 0.0
            var h = 0.0
            fun drive(omega: Double, distM: Double) {
                val steps = (distM / (speed * dtSec)).toInt().coerceAtLeast(1)
                for (i in 0 until steps) {
                    buffer.recordPose(ts, e, n, UnicycleOdometryEkf.normalizeAngle(h), speed, omega, PhoneCarriageMode.BIKE_HANDLEBAR)
                    val hm = h + 0.5 * omega * dtSec
                    e += speed * cos(hm) * dtSec
                    n += speed * sin(hm) * dtSec
                    h += omega * dtSec
                    ts += dtMs
                }
            }
            drive(0.0, 100.0)
            drive(speed / 8.0, (PI / 2.0) * 8.0)
            drive(0.0, postTurnMeters.toDouble())
            buffer.recordPose(ts, e, n, PI / 2.0, speed, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)

            // Cars 40..85 m behind on the new street: if projected at all, must never spike > 5.0 m from rawLat
            for (d in listOf(40f, 44f, 55f, 70f, 85f)) {
                for (rawLat in listOf(-2.5f, 0.0f, 2.5f)) {
                    val proj = buffer.projectTargetToRoadFrame(d, rawLat, ts, latencyOffsetMs = 0L)
                    if (proj != null) {
                        assertTrue(
                            "Post-turn ($postTurnMeters m) car at d=$d m, rawLat=$rawLat m must not spike > 10 m (got ${proj.roadLateralMeters})",
                            abs(proj.roadLateralMeters) <= 5.0f && abs(proj.roadLateralMeters - rawLat) <= 3.0f
                        )
                    }
                }
            }

            // Car already on the new street behind the cyclist projects cleanly with < 0.25 m error
            if (postTurnMeters >= 30) {
                val onNewStreet = buffer.projectTargetToRoadFrame(20f, -1.8f, ts, latencyOffsetMs = 0L)
                assertNotNull("Car already on post-turn straight leg must project cleanly", onNewStreet)
                assertEquals(-1.8f, onNewStreet!!.roadLateralMeters, 0.25f)
            }
        }
    }

    @Test
    @Tst("TST-TRK-105.1")
    fun projectTargetToRoadFrame_sharpTurnRoadArcDistancePreservesTrueSeparationAndStraightOvertakes_tstTrk105_1() {
        // 1. Sharp 90-degree right turn (South -> West, R=8 m): car remains ~27 m back on pre-turn street
        //    while rider is 5 m past the corner -> raw body range collapses to ~4.8 m, rawLat ~ +27.4 m,
        //    but roadArcDistanceMeters preserves true ~32-40 m road separation.
        run {
            val buffer = RadarPoseTrailBuffer()
            val speed = 6.0
            val dtMs = 40L
            val dtSec = dtMs / 1000.0
            var ts = 20_000L
            var e = 0.0
            var n = 0.0
            var h = -PI / 2.0 // Southbound (ENU: -N)
            var arc = 0.0
            val poses = ArrayList<SimPose>()
            fun drive(omega: Double, distM: Double) {
                val steps = (distM / (speed * dtSec)).toInt().coerceAtLeast(1)
                for (i in 0 until steps) {
                    poses.add(SimPose(ts, e, n, UnicycleOdometryEkf.normalizeAngle(h), speed, omega, arc))
                    buffer.recordPose(ts, e, n, UnicycleOdometryEkf.normalizeAngle(h), speed, omega, PhoneCarriageMode.BIKE_HANDLEBAR)
                    val hm = h + 0.5 * omega * dtSec
                    e += speed * cos(hm) * dtSec
                    n += speed * sin(hm) * dtSec
                    h += omega * dtSec
                    arc += speed * dtSec
                    ts += dtMs
                }
            }
            drive(0.0, 90.0)
            drive(-speed / 8.0, (PI / 2.0) * 8.0) // 90 deg right turn (CW = negative yaw in ENU)
            drive(0.0, 5.0)
            val rider = poses.last()
            val car = poses.minBy { abs((rider.arcLengthM - it.arcLengthM) - 38.0) }
            val (rawR, rawL) = worldToRadarBody(rider, car.eastM, car.northM)
            assertTrue("Sharp 90-deg turn must collapse raw body range (< 15 m, was $rawR)", rawR < 15.0f)
            assertTrue("Sharp 90-deg turn must swing raw lateral > +20 m (was $rawL)", rawL > 20.0f)
            val proj = buffer.projectTargetToRoadFrame(rawR, rawL, rider.tsMs, latencyOffsetMs = 0L)
            assertNotNull("Pre-turn car projection must succeed", proj)
            assertEquals("roadArcDistanceMeters must preserve true ~38 m road separation", 38.0f, proj!!.roadArcDistanceMeters, 1.5f)
        }

        // 2. R = 30 m curve: car 30 m arc behind -> roadArcDistanceMeters matches true 30 m arc
        run {
            val buffer = RadarPoseTrailBuffer()
            val poses = generateCircleArc(radiusM = 30.0, speedMps = 7.0, totalDistanceM = 120.0, startTsMs = 60_000L)
            for (p in poses) {
                buffer.recordPose(p.tsMs, p.eastM, p.northM, p.headingRad, p.speedMps, p.yawRateRadPs, PhoneCarriageMode.BIKE_HANDLEBAR)
            }
            val rider = poses.last()
            val car = poses.minBy { abs((rider.arcLengthM - it.arcLengthM) - 30.0) }
            val (rawR, rawL) = worldToRadarBody(rider, car.eastM, car.northM)
            val proj = buffer.projectTargetToRoadFrame(rawR, rawL, rider.tsMs, latencyOffsetMs = 0L)
            assertNotNull(proj)
            assertEquals("Curve roadArcDistanceMeters must match 30 m arc", 30.0f, proj!!.roadArcDistanceMeters, 0.75f)
        }

        // 3. Straight-road passing-lane overtake (tid=169 geometry: rng=0.3 m, lat=+3.6 m) -> roadArcDistanceMeters == 0.3 m!
        run {
            val buffer = RadarPoseTrailBuffer()
            var ts = 90_000L
            for (i in 0..100) {
                buffer.recordPose(ts, i * 1.0, 0.0, 0.0, 8.0, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)
                ts += 125L
            }
            val proj = buffer.projectTargetToRoadFrame(0.3f, 3.6f, ts - 125L, latencyOffsetMs = 0L)
            assertNotNull("Straight-road close passing-lane target must project cleanly", proj)
            assertEquals("Straight-road passing-lane roadArcDistanceMeters must track to 0.3 m", 0.3f, proj!!.roadArcDistanceMeters, 0.1f)
            assertEquals("Straight-road passing-lane roadLateralMeters must stay +3.6 m", 3.6f, proj.roadLateralMeters, 0.1f)
        }
    }
}
