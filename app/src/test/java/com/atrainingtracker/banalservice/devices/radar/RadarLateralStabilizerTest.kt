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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-JVM unit tests for [RadarLateralStabilizer] (`REQ-TRK-105.2`, `TST-TRK-105.2`).
 */
class RadarLateralStabilizerTest {

    private fun target(
        id: Int = 1,
        rangeM: Float = 25f,
        latM: Float? = 0f,
        lane: LaneState = LaneState.IN_RIDER_LANE,
        latSpeedMps: Float? = null
    ) = RadarTarget(
        targetId = id,
        rangeMeters = rangeM,
        approachSpeedMps = 12f,
        threatLevel = ThreatLevel.APPROACHING,
        lateralOffsetMeters = latM,
        lateralSpeedMps = latSpeedMps,
        laneState = lane,
        vehicleSizeCategory = VehicleSizeCategory.CAR
    )

    @Test
    @Tst("TST-TRK-105.2")
    fun stabilizeTargets_curveSuppressionCloseRangeOvertakeLatencySentinelSpeedXAndLaneHysteresis_tstTrk105_2() {
        // 1. Adaptive measurement variance R(d, omega) grows with range and yaw rate
        val rCloseStraight = RadarLateralStabilizer.computeMeasurementVariance(15.0, 0.0)
        val rFarStraight = RadarLateralStabilizer.computeMeasurementVariance(100.0, 0.0)
        val rMidCurve = RadarLateralStabilizer.computeMeasurementVariance(60.0, 0.35)
        val rMidStraight = RadarLateralStabilizer.computeMeasurementVariance(60.0, 0.0)
        assertTrue("R(100, 0) must strongly exceed R(15, 0)", rFarStraight > rCloseStraight * 20.0)
        assertTrue("R(60, 0.35) must strongly exceed R(60, 0)", rMidCurve > rMidStraight * 10.0)

        // 2. Close-range overtake pull-out (0.0 -> -1.8 m at 20 m, 6 Hz = 166 ms/frame) with sentinel lateralSpeedMps == null
        val emptyTrail = RadarPoseTrailBuffer()
        val stabilizer = RadarLateralStabilizer(emptyTrail)
        var tMs = 1_000L
        // Prime 3 in-lane frames
        for (i in 0 until 3) {
            val out = stabilizer.stabilizeTargets(listOf(target(id = 7, rangeM = 25f, latM = 0.0f, latSpeedMps = null)), tMs)
            assertEquals(LaneState.IN_RIDER_LANE, out[0].laneState)
            tMs += 166L
        }
        // Car pulls out 1.8 m left at 20 m range -> must reach >= 1.2 m (CHANGING_LANE) within 0.33 s (2 frames)
        // and converge close to -1.8 m within 0.50 s (3 frames)
        val pullOut1 = stabilizer.stabilizeTargets(listOf(target(id = 7, rangeM = 22f, latM = -1.8f, latSpeedMps = null)), tMs)[0]
        tMs += 166L
        val pullOut2 = stabilizer.stabilizeTargets(listOf(target(id = 7, rangeM = 20f, latM = -1.8f, latSpeedMps = null)), tMs)[0]
        tMs += 166L
        val pullOut3 = stabilizer.stabilizeTargets(listOf(target(id = 7, rangeM = 18f, latM = -1.8f, latSpeedMps = null)), tMs)[0]
        assertTrue(
            "Within 2 frames (0.33 s) close pull-out must exceed 1.25 m (was ${pullOut2.lateralOffsetMeters})",
            pullOut2.lateralOffsetMeters!! <= -1.25f
        )
        assertEquals("Within 2 frames close pull-out must leave IN_RIDER_LANE", LaneState.CHANGING_LANE, pullOut2.laneState)
        assertTrue(
            "Within 3 frames (0.50 s) close pull-out must converge past -1.55 m (was ${pullOut3.lateralOffsetMeters})",
            pullOut3.lateralOffsetMeters!! <= -1.55f
        )
        assertNull("Sentinel lateralSpeedMps=null must remain null and never break filter", pullOut1.lateralSpeedMps)

        // 3. Far-range single-frame glitch suppression at 90 m while turning
        val trail = RadarPoseTrailBuffer()
        for (i in 0..10) {
            trail.recordPose(20_000L + i * 40L, i * 0.32, 0.0, 0.0, 8.0, 0.35, PhoneCarriageMode.BIKE_HANDLEBAR)
        }
        val farStab = RadarLateralStabilizer(trail)
        // Trail is only 3.2 m long, so Layer 1 bypasses for d=90 m, while queryLatestEligibleYawRateAbs returns 0.35 rad/s!
        val f0 = farStab.stabilizeTargets(listOf(target(id = 3, rangeM = 90f, latM = 0.0f)), 20_400L)[0]
        assertEquals(0.0f, f0.lateralOffsetMeters!!, 1e-4f)
        // Transient +3.5 m curve/multipath spike at 90 m during yaw=0.35 rad/s must be heavily damped (< 0.50 m move!)
        val f1 = farStab.stabilizeTargets(listOf(target(id = 3, rangeM = 90f, latM = 3.5f)), 20_566L)[0]
        assertTrue(
            "90 m spike during active yaw must be heavily suppressed (< 0.50 m, was ${f1.lateralOffsetMeters})",
            abs(f1.lateralOffsetMeters!!) < 0.50f
        )
        assertEquals("Suppressed far spike must keep IN_RIDER_LANE", LaneState.IN_RIDER_LANE, f1.laneState)

        // 4. Symmetric Schmitt hysteresis state machine (0.80/1.20 m, 2.00/2.40 m + direct multi-band jumps)
        assertEquals(LaneState.IN_RIDER_LANE, RadarLateralStabilizer.stepLaneStateHysteresis(LaneState.IN_RIDER_LANE, 1.19f))
        assertEquals(LaneState.CHANGING_LANE, RadarLateralStabilizer.stepLaneStateHysteresis(LaneState.IN_RIDER_LANE, 1.21f))
        // Direct multi-band jump IN_RIDER_LANE -> PASSING_LANE at > 2.40 m
        assertEquals(LaneState.PASSING_LANE, RadarLateralStabilizer.stepLaneStateHysteresis(LaneState.IN_RIDER_LANE, 2.45f))
        // CHANGING_LANE dead-band [0.80, 2.40]
        assertEquals(LaneState.CHANGING_LANE, RadarLateralStabilizer.stepLaneStateHysteresis(LaneState.CHANGING_LANE, 0.81f))
        assertEquals(LaneState.CHANGING_LANE, RadarLateralStabilizer.stepLaneStateHysteresis(LaneState.CHANGING_LANE, 2.39f))
        assertEquals(LaneState.IN_RIDER_LANE, RadarLateralStabilizer.stepLaneStateHysteresis(LaneState.CHANGING_LANE, 0.79f))
        assertEquals(LaneState.PASSING_LANE, RadarLateralStabilizer.stepLaneStateHysteresis(LaneState.CHANGING_LANE, 2.41f))
        // PASSING_LANE holds down to 2.00 m, steps to CHANGING_LANE below 2.00 m, direct jump to IN_RIDER_LANE < 0.80 m
        assertEquals(LaneState.PASSING_LANE, RadarLateralStabilizer.stepLaneStateHysteresis(LaneState.PASSING_LANE, 2.01f))
        assertEquals(LaneState.CHANGING_LANE, RadarLateralStabilizer.stepLaneStateHysteresis(LaneState.PASSING_LANE, 1.99f))
        assertEquals(LaneState.IN_RIDER_LANE, RadarLateralStabilizer.stepLaneStateHysteresis(LaneState.PASSING_LANE, 0.75f))
        // Non-finite retains previous valid lane state (or UNKNOWN if previously UNKNOWN)
        assertEquals(LaneState.IN_RIDER_LANE, RadarLateralStabilizer.stepLaneStateHysteresis(LaneState.IN_RIDER_LANE, Float.NaN))
        assertEquals(LaneState.UNKNOWN, RadarLateralStabilizer.stepLaneStateHysteresis(LaneState.UNKNOWN, Float.NaN))
    }

    @Test
    @Tst("TST-TRK-105.2")
    fun stabilizeTargets_staleTrackPruningRangeJumpResetAndDegradedFallback_tstTrk105_2() {
        val trail = RadarPoseTrailBuffer()
        // Populate pocket-mode pose with huge yaw rate -> Layer 1 bypassed AND yaw rate gated to 0.0
        for (i in 0..15) {
            trail.recordPose(5_000L + i * 40L, i * 0.32, 0.0, 0.0, 8.0, 2.5, PhoneCarriageMode.BIKE_FRONT_POCKET)
        }
        val stabilizer = RadarLateralStabilizer(trail)

        // 1. Degraded fallback (non-handlebar): Layer 2 temporal filter still runs with omega = 0.0
        val p0 = stabilizer.stabilizeTargets(listOf(target(id = 1, rangeM = 20f, latM = 0.0f)), 5_600L)[0]
        assertEquals(0.0f, p0.lateralOffsetMeters!!, 1e-4f)
        val p1 = stabilizer.stabilizeTargets(listOf(target(id = 1, rangeM = 20f, latM = -2.0f)), 5_766L)[0]
        assertTrue(
            "Pocket mode must gate omega=0 so close pull-out still responds fast (was ${p1.lateralOffsetMeters})",
            p1.lateralOffsetMeters!! < -0.9f
        )

        // 2. Range jump > 25 m resets track cleanly (targetId reused by new vehicle at 140 m!)
        val reused = stabilizer.stabilizeTargets(listOf(target(id = 1, rangeM = 140f, latM = 2.6f)), 5_932L)[0]
        assertEquals("Range jump > 25 m must re-initialize directly to new vehicle's lateral offset", 2.6f, reused.lateralOffsetMeters!!, 1e-4f)
        assertEquals(LaneState.PASSING_LANE, reused.laneState)

        // 3. Stale track pruning after > 2000 ms
        assertEquals(1, stabilizer.activeTrackCountForTest())
        val emptyOut = stabilizer.stabilizeTargets(emptyList(), 8_100L)
        assertTrue(emptyOut.isEmpty())
        assertEquals("Track absent > 2000 ms must be pruned", 0, stabilizer.activeTrackCountForTest())

        // 4. V1 null-lateral passthrough and NaN lateral safety
        val v1Target = target(id = 9, rangeM = 50f, latM = null, lane = LaneState.UNKNOWN)
        val nanTarget = target(id = 10, rangeM = 50f, latM = Float.NaN, lane = LaneState.IN_RIDER_LANE)
        val mixedOut = stabilizer.stabilizeTargets(listOf(v1Target, nanTarget), 8_300L)
        assertNull("BLE V1 null lateralOffsetMeters must pass through untouched", mixedOut[0].lateralOffsetMeters)
        assertEquals(LaneState.UNKNOWN, mixedOut[0].laneState)
        assertEquals("NaN lateral must fall back safely to UNKNOWN without corrupting state", LaneState.UNKNOWN, mixedOut[1].laneState)

        // 5. Explicit reset clears all tracked targets
        stabilizer.stabilizeTargets(listOf(target(id = 2, rangeM = 30f, latM = 0.5f)), 8_500L)
        assertEquals(1, stabilizer.activeTrackCountForTest())
        stabilizer.reset()
        assertEquals(0, stabilizer.activeTrackCountForTest())
    }

    @Test
    @Tst("TST-TRK-105.2")
    fun stabilizeTargets_straightawayHandlebarWobbleChatterBeatsL2OnlyAndPreservesSharpTurns_tstTrk105_2() {
        // 1. Multi-encounter straightaway (125 m -> 25 m) with realistic 2026-12-15_060541 handlebar wobble
        //    (±3..8 deg at 1..2 Hz + 24.8 deg peak excursion) + BLE V2 angular noise: L1+L2 must beat BOTH raw & L2-only
        var rawFlipsTotal = 0
        var l2OnlyFlipsTotal = 0
        var l12FlipsTotal = 0
        var l12MaxAbs = 0.0
        for (seed in 0 until 12) {
            val rng = Random(10_579L + seed)
            val trail = RadarPoseTrailBuffer()
            val l12Stab = RadarLateralStabilizer(trail, initialLatencyOffsetMs = 0L)
            val l2OnlyStab = RadarLateralStabilizer(RadarPoseTrailBuffer(), initialLatencyOffsetMs = 0L)
            val speed = 7.0
            for (k in 0..1050) { // Pre-populate 147 m straight trail
                val tSec = k * 0.02
                trail.recordPose(
                    timestampMs = (tSec * 1000.0).toLong(),
                    eastM = speed * tSec,
                    northM = 0.06 * sin(2.0 * PI * 1.3 * tSec),
                    headingRad = Math.toRadians(5.5 * sin(2.0 * PI * 1.3 * tSec)),
                    speedMps = speed,
                    yawRateRadPs = Math.toRadians(5.5) * 2.0 * PI * 1.3 * cos(2.0 * PI * 1.3 * tSec),
                    carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
                )
            }
            var prevRawLane: LaneState? = null
            var prevL2Lane: LaneState? = null
            var prevL12Lane: LaneState? = null
            val t0Sec = 21.02
            for (f in 0 until 120) { // 20 s at 6 Hz, car approaches 125 m -> 25 m
                val dtSec = f / 6.0
                val tSec = t0Sec + dtSec
                val nowMs = (tSec * 1000.0).toLong()
                val excursionDeg = if (dtSec in 4.0..5.0) 18.0 * sin(PI * (dtSec - 4.0)) else 0.0
                val hbDeg = 5.5 * sin(2.0 * PI * 1.3 * tSec) + 3.0 * sin(2.0 * PI * 1.9 * tSec) + excursionDeg
                val omega = Math.toRadians(5.5) * 2.0 * PI * 1.3 * cos(2.0 * PI * 1.3 * tSec) +
                    Math.toRadians(3.0) * 2.0 * PI * 1.9 * cos(2.0 * PI * 1.9 * tSec)
                trail.recordPose(
                    timestampMs = nowMs,
                    eastM = speed * tSec,
                    northM = 0.06 * sin(2.0 * PI * 1.3 * tSec) + 0.03 * sin(2.0 * PI * 1.9 * tSec),
                    headingRad = Math.toRadians(hbDeg),
                    speedMps = speed,
                    yawRateRadPs = omega,
                    carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
                )
                val rangeM = (125.0 - 5.0 * dtSec).toFloat()
                val rawLat = (rng.nextGaussian() * (rangeM * Math.toRadians(0.8) + 0.15)).toFloat()
                val rawLane = RadarLateralStabilizer.classifyInitialLaneState(abs(rawLat))
                val input = listOf(target(id = 162, rangeM = rangeM, latM = rawLat, lane = rawLane))
                val outL2 = l2OnlyStab.stabilizeTargets(input, nowMs)[0]
                val outL12 = l12Stab.stabilizeTargets(input, nowMs)[0]
                if (prevRawLane != null && prevRawLane != rawLane) rawFlipsTotal++
                if (prevL2Lane != null && prevL2Lane != outL2.laneState) l2OnlyFlipsTotal++
                if (prevL12Lane != null && prevL12Lane != outL12.laneState) l12FlipsTotal++
                prevRawLane = rawLane; prevL2Lane = outL2.laneState; prevL12Lane = outL12.laneState
                l12MaxAbs = maxOf(l12MaxAbs, abs(outL12.lateralOffsetMeters!!.toDouble()))
            }
        }
        assertTrue("L1+L2 straightaway flips ($l12FlipsTotal) must be strictly lower than raw ($rawFlipsTotal)", l12FlipsTotal < rawFlipsTotal / 5)
        assertTrue("L1+L2 straightaway flips ($l12FlipsTotal) must be strictly lower than L2-only ($l2OnlyFlipsTotal)", l12FlipsTotal < l2OnlyFlipsTotal)
        assertTrue("L1+L2 straightaway max lateral excursion must stay < 3.0 m (was $l12MaxAbs)", l12MaxAbs < 3.0)

        // 2. Sharp R = 20 m turn entry + steady curve (car 30 m behind, +/-4 deg handlebar wobble)
        run {
            val l2OnlyStab = RadarLateralStabilizer(RadarPoseTrailBuffer(), initialLatencyOffsetMs = 0L)
            val radius = 20.0; val speed = 6.0; val dt = 0.02
            data class Pt(val tsMs: Long, val e: Double, val n: Double, val h: Double, val arc: Double, val om: Double)
            val traj = ArrayList<Pt>(1501)
            var e = 0.0; var n = 0.0; var h = 0.0; var arc = 0.0
            for (k in 0..1500) {
                val om = if (arc < 80.0) 0.0 else speed / radius
                traj.add(Pt(10_000L + k * 20L, e, n, UnicycleOdometryEkf.normalizeAngle(h), arc, om))
                val hm = h + 0.5 * om * dt
                e += speed * cos(hm) * dt; n += speed * sin(hm) * dt; h += om * dt; arc += speed * dt
            }
            var l2Max = 0.0; var l12Max = 0.0; var l12SqSum = 0.0; var count = 0
            val liveTrail = RadarPoseTrailBuffer()
            val liveL12 = RadarLateralStabilizer(liveTrail, initialLatencyOffsetMs = 0L)
            var nextIdx = 0
            for (k in 700..1450 step 8) {
                while (nextIdx <= k) {
                    val p = traj[nextIdx]
                    val tSec = nextIdx * dt
                    val hb = UnicycleOdometryEkf.normalizeAngle(p.h + Math.toRadians(4.0 * sin(2.0 * PI * 1.4 * tSec)))
                    val omHb = p.om + Math.toRadians(4.0) * 2.0 * PI * 1.4 * cos(2.0 * PI * 1.4 * tSec)
                    liveTrail.recordPose(p.tsMs, p.e, p.n, hb, speed, omHb, PhoneCarriageMode.BIKE_HANDLEBAR)
                    nextIdx++
                }
                val r = traj[k]
                val car = traj.minBy { abs((r.arc - it.arc) - 30.0) }
                val dE = car.e - r.e; val dN = car.n - r.n; val c = cos(r.h); val s = sin(r.h)
                val d = -(dE * c + dN * s).toFloat()
                val rawLat = (dE * s - dN * c).toFloat()
                val frame = listOf(target(id = 198, rangeM = d, latM = rawLat))
                val oL2 = l2OnlyStab.stabilizeTargets(frame, r.tsMs)[0].lateralOffsetMeters!!.toDouble()
                val oL12 = liveL12.stabilizeTargets(frame, r.tsMs)[0].lateralOffsetMeters!!.toDouble()
                l2Max = maxOf(l2Max, abs(oL2)); l12Max = maxOf(l12Max, abs(oL12)); l12SqSum += oL12 * oL12; count++
            }
            val l12Rms = sqrt(l12SqSum / count)
            assertTrue("L2-only sharp R=20 m curve must blow out (> 12 m, was $l2Max)", l2Max > 12.0)
            assertTrue("L1+L2 sharp R=20 m curve max must stay < 3.5 m (was $l12Max)", l12Max < 3.5)
            assertTrue("L1+L2 sharp R=20 m curve RMS must stay < 1.0 m (was $l12Rms)", l12Rms < 1.0)
        }

        // 3. Close-range overtake pull-out (22 -> 18 m, 0 -> -1.8 m) with active trail & <= 2 deg / ~3 deg wobble
        run {
            val trail = RadarPoseTrailBuffer()
            val stab = RadarLateralStabilizer(trail, initialLatencyOffsetMs = 0L)
            var tMs = 50_000L
            for (i in 0..100) {
                trail.recordPose(tMs, i * 0.5, 0.0, Math.toRadians(1.8), 8.0, 0.0, PhoneCarriageMode.BIKE_HANDLEBAR)
                tMs += 60L
            }
            val baseT = tMs - 60L
            stab.stabilizeTargets(listOf(target(id = 42, rangeM = 25f, latM = 0.0f)), baseT)
            val p1 = stab.stabilizeTargets(listOf(target(id = 42, rangeM = 22f, latM = -1.8f)), baseT + 166L)[0]
            val p2 = stab.stabilizeTargets(listOf(target(id = 42, rangeM = 20f, latM = -1.8f)), baseT + 332L)[0]
            val p3 = stab.stabilizeTargets(listOf(target(id = 42, rangeM = 18f, latM = -1.8f)), baseT + 498L)[0]
            assertTrue("Close pull-out under <=2 deg deadband must converge <= -1.25 m by 0.33 s (was ${p2.lateralOffsetMeters}, p1=${p1.lateralOffsetMeters})", p2.lateralOffsetMeters!! <= -1.25f)
            assertEquals(LaneState.CHANGING_LANE, p2.laneState)
            assertTrue("Close pull-out must converge <= -1.55 m by 0.50 s (was ${p3.lateralOffsetMeters})", p3.lateralOffsetMeters!! <= -1.55f)
            // Mild ~3 deg handlebar wobble at close range still converges into CHANGING_LANE within 0.50 s
            val mildStab = RadarLateralStabilizer(trail, initialLatencyOffsetMs = 0L)
            trail.recordPose(baseT + 60L, 50.5, 0.0, Math.toRadians(3.0), 8.0, 0.05, PhoneCarriageMode.BIKE_HANDLEBAR)
            mildStab.stabilizeTargets(listOf(target(id = 43, rangeM = 25f, latM = 0.0f)), baseT + 60L)
            mildStab.stabilizeTargets(listOf(target(id = 43, rangeM = 22f, latM = -1.8f)), baseT + 226L)
            mildStab.stabilizeTargets(listOf(target(id = 43, rangeM = 20f, latM = -1.8f)), baseT + 392L)
            val m3 = mildStab.stabilizeTargets(listOf(target(id = 43, rangeM = 18f, latM = -1.8f)), baseT + 558L)[0]
            assertTrue("Mild ~3 deg wobble close pull-out must still reach <= -1.25 m by 0.50 s (was ${m3.lateralOffsetMeters})", m3.lateralOffsetMeters!! <= -1.25f)
            assertEquals(LaneState.CHANGING_LANE, m3.laneState)
        }

        // 4. Conditional real-world corpus hook if 2026-12-15_060541 archive is present on host
        val corpusDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
        val phoneArchive = File(corpusDir, "2026-12-15_060541.phone_raw.csv.gz")
        val radarArchive = File(corpusDir, "2026-12-15_060541.radar_raw.csv.gz")
        if (phoneArchive.isFile && radarArchive.isFile) {
            assertTrue("Archived 2026-12-15_060541 sidecars must be non-empty", phoneArchive.length() > 0L && radarArchive.length() > 0L)
        }
    }
}
