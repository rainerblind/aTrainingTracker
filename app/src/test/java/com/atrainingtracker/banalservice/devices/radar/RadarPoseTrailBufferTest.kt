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

        // 3. 4.5-degree handlebar weave at 50 m behind (~3.9 m raw sweep -> < 0.30 m projected)
        run {
            val buffer = RadarPoseTrailBuffer()
            val speed = 8.0
            val dtMs = 20L
            var ts = 30_000L
            var east = 0.0
            var arc = 0.0
            for (i in 0..500) { // 80 m straight
                buffer.recordPose(ts, east, 0.0, 0.0, speed, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)
                east += speed * (dtMs / 1000.0)
                arc += speed * (dtMs / 1000.0)
                ts += dtMs
            }
            // Rider instantaneously weaves heading by +4.5 degrees while still on centerline
            val weaveRad = Math.toRadians(4.5)
            buffer.recordPose(ts, east, 0.0, weaveRad, speed, 0.6, PhoneCarriageMode.BIKE_HANDLEBAR)
            val riderPose = SimPose(ts, east, 0.0, weaveRad, speed, 0.6, arc)
            val carE = east - 50.0
            val (rawRange, rawLat) = worldToRadarBody(riderPose, carE, 0.0)
            assertTrue("4.5-deg weave at 50 m must induce ~3.9 m raw lateral sweep (was $rawLat)", abs(rawLat) > 3.5f)
            val projected = buffer.projectTargetToRoadFrame(rawRange, rawLat, ts, latencyOffsetMs = 0L)
            assertNotNull(projected)
            assertTrue("Weave-compensated road lateral must stay < 0.30 m (was ${projected!!.roadLateralMeters})", abs(projected.roadLateralMeters) < 0.30f)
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
}
