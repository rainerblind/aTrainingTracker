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
import com.atrainingtracker.trainingtracker.ui.tracking.radar.RadarOverlayMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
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
        // Car pulls out 1.8 m left at close range (22 -> 12 m) -> slew-bounded smooth convergence
        // into CHANGING_LANE within <= 0.85 s (5 frames) and <= -1.50 m within <= 1.00 s (6 frames) (ATT-10715)
        var lastPullOut = target(id = 7, rangeM = 22f, latM = 0.0f)
        for (k in 1..6) {
            val r = (24f - k * 2f).coerceAtLeast(10f)
            lastPullOut = stabilizer.stabilizeTargets(listOf(target(id = 7, rangeM = r, latM = -1.8f, latSpeedMps = null)), tMs)[0]
            if (k == 5) {
                assertTrue(
                    "Within 5 frames (0.83 s) close pull-out must exceed 1.20 m (was ${lastPullOut.lateralOffsetMeters})",
                    lastPullOut.lateralOffsetMeters!! <= -1.20f
                )
                assertEquals("Within 0.83 s close pull-out must leave IN_RIDER_LANE", LaneState.CHANGING_LANE, lastPullOut.laneState)
            }
            tMs += 166L
        }
        assertTrue(
            "Within 6 frames (1.00 s) close pull-out must converge past -1.45 m (was ${lastPullOut.lateralOffsetMeters})",
            lastPullOut.lateralOffsetMeters!! <= -1.45f
        )
        assertNull("Sentinel lateralSpeedMps=null must remain null and never break filter", lastPullOut.lateralSpeedMps)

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
        //    (responds at full close-range slew vs heavy yaw-inflated suppression when omega = 2.5 rad/s)
        val p0 = stabilizer.stabilizeTargets(listOf(target(id = 1, rangeM = 20f, latM = 0.0f)), 5_600L)[0]
        assertEquals(0.0f, p0.lateralOffsetMeters!!, 1e-4f)
        val p1 = stabilizer.stabilizeTargets(listOf(target(id = 1, rangeM = 20f, latM = -2.0f)), 5_766L)[0]
        assertTrue(
            "Pocket mode must gate omega=0 so close pull-out advances at full close-range slew (was ${p1.lateralOffsetMeters})",
            p1.lateralOffsetMeters!! <= -0.25f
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
        var l2StepSqSum = 0.0
        var l12StepSqSum = 0.0
        var l2PeakStep = 0.0
        var l12PeakStep = 0.0
        var settledCount = 0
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
            var prevL2Lat: Double? = null
            var prevL12Lat: Double? = null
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
                val l2v = outL2.lateralOffsetMeters!!.toDouble()
                val l12v = outL12.lateralOffsetMeters!!.toDouble()
                l12MaxAbs = maxOf(l12MaxAbs, abs(l12v))
                if (f >= 20 && prevL2Lat != null && prevL12Lat != null) {
                    val dL2 = abs(l2v - prevL2Lat)
                    val dL12 = abs(l12v - prevL12Lat)
                    l2StepSqSum += dL2 * dL2
                    l12StepSqSum += dL12 * dL12
                    l2PeakStep = maxOf(l2PeakStep, dL2)
                    l12PeakStep = maxOf(l12PeakStep, dL12)
                    settledCount++
                }
                prevL2Lat = l2v
                prevL12Lat = l12v
            }
        }
        val l2JitterRms = sqrt(l2StepSqSum / settledCount)
        val l12JitterRms = sqrt(l12StepSqSum / settledCount)
        assertTrue("L1+L2 straightaway flips ($l12FlipsTotal) must be strictly lower than raw ($rawFlipsTotal)", l12FlipsTotal < rawFlipsTotal / 5)
        assertTrue("L1+L2 straightaway flips ($l12FlipsTotal) must be <= L2-only ($l2OnlyFlipsTotal) at Frame-0 floor", l12FlipsTotal <= l2OnlyFlipsTotal)
        assertTrue("L1+L2 post-settling frame-to-frame lateral jitter RMS ($l12JitterRms) must beat L2-only ($l2JitterRms)", l12JitterRms < l2JitterRms)
        assertTrue("L1+L2 post-settling peak step ($l12PeakStep) must stay slew-bounded <= L2-only ($l2PeakStep)", l12PeakStep <= l2PeakStep + 1e-4 && l12PeakStep <= 0.25)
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

        // 3. Close-range overtake pull-out (22 -> 12 m, 0 -> -1.8 m) with active trail & <= 2 deg / ~3 deg wobble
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
            var pOut = target(id = 42, rangeM = 22f, latM = 0.0f)
            for (k in 1..6) {
                pOut = stab.stabilizeTargets(
                    listOf(target(id = 42, rangeM = (24f - k * 2f).coerceAtLeast(10f), latM = -1.8f)),
                    baseT + k * 166L
                )[0]
            }
            assertTrue("Close pull-out under <=2 deg deadband must converge <= -1.40 m by 1.00 s (was ${pOut.lateralOffsetMeters})", pOut.lateralOffsetMeters!! <= -1.40f)
            assertEquals(LaneState.CHANGING_LANE, pOut.laneState)
            // Mild ~3 deg handlebar wobble at close range still converges into CHANGING_LANE within 1.00 s
            val mildStab = RadarLateralStabilizer(trail, initialLatencyOffsetMs = 0L)
            trail.recordPose(baseT + 60L, 50.5, 0.0, Math.toRadians(3.0), 8.0, 0.05, PhoneCarriageMode.BIKE_HANDLEBAR)
            mildStab.stabilizeTargets(listOf(target(id = 43, rangeM = 25f, latM = 0.0f)), baseT + 60L)
            var mOut = target(id = 43, rangeM = 22f, latM = 0.0f)
            for (k in 1..6) {
                mOut = mildStab.stabilizeTargets(
                    listOf(target(id = 43, rangeM = (24f - k * 2f).coerceAtLeast(10f), latM = -1.8f)),
                    baseT + 60L + k * 166L
                )[0]
            }
            assertTrue("Mild ~3 deg wobble close pull-out must still reach <= -1.25 m by 1.00 s (was ${mOut.lateralOffsetMeters})", mOut.lateralOffsetMeters!! <= -1.25f)
            assertEquals(LaneState.CHANGING_LANE, mOut.laneState)
        }

        // 4. Conditional real-world corpus hook if 2026-12-15_060541 archive is present on host
        val corpusDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
        val phoneArchive = File(corpusDir, "2026-12-15_060541.phone_raw.csv.gz")
        val radarArchive = File(corpusDir, "2026-12-15_060541.radar_raw.csv.gz")
        if (phoneArchive.isFile && radarArchive.isFile) {
            assertTrue("Archived 2026-12-15_060541 sidecars must be non-empty", phoneArchive.length() > 0L && radarArchive.length() > 0L)
        }
    }

    @Test
    @Tst("TST-TRK-105.2")
    fun stabilizeTargets_realRide20261218SwayDampingSlewCapAndCloseRangePullOut_tstTrk105_2() {
        // 1. Range-adaptive slew-rate ceiling contract (2.0 m/s <= 15 m -> 0.70 m/s >= 40 m, NaN -> 0.70 m/s)
        assertEquals(2.0, RadarLateralStabilizer.computeMaxLateralSlewMps(5.0), 1e-6)
        assertEquals(2.0, RadarLateralStabilizer.computeMaxLateralSlewMps(15.0), 1e-6)
        assertEquals(1.35, RadarLateralStabilizer.computeMaxLateralSlewMps(27.5), 1e-6)
        assertEquals(0.70, RadarLateralStabilizer.computeMaxLateralSlewMps(40.0), 1e-6)
        assertEquals(0.70, RadarLateralStabilizer.computeMaxLateralSlewMps(120.0), 1e-6)
        assertEquals(0.70, RadarLateralStabilizer.computeMaxLateralSlewMps(Double.NaN), 1e-6)

        // 2. Authentic 2026-12-18_060947 RearVue 820 replay (tid=158, 160, 165, 203, 19)
        data class RawSample(val tMs: Long, val rangeM: Float, val latM: Float)
        val tracks = LinkedHashMap<Int, MutableList<RawSample>>()
        val stream = javaClass.getResourceAsStream("/fixtures/att10715_2026_12_18_radar_tracks.csv")
        assertNotNull("Authentic 2026-12-18 fixture must exist in test resources", stream)
        BufferedReader(InputStreamReader(stream!!)).use { reader ->
            reader.readLine() // header
            reader.lineSequence().filter { it.isNotBlank() }.forEach { line ->
                val cols = line.split(',')
                tracks.getOrPut(cols[0].toInt()) { ArrayList() }
                    .add(RawSample(cols[1].toLong(), cols[2].toFloat(), cols[3].toFloat()))
            }
        }
        assertEquals(setOf(158, 160, 165, 203, 19), tracks.keys)

        data class TrackMetrics(val travelDp: Double, val reversals: Int, val farMaxPctPerSec: Double, val endLatM: Float)
        fun computeMetrics(samples: List<RawSample>, fracs: List<Float>, endLatM: Float): TrackMetrics {
            var travelDp = 0.0
            var farMaxPct = 0.0
            var reversals = 0
            var dir = 0
            var extreme = fracs[0]
            for (i in 1 until samples.size) {
                val dtSec = (samples[i].tMs - samples[i - 1].tMs) / 1000.0
                val df = (fracs[i] - fracs[i - 1]).toDouble()
                travelDp += abs(df) * 412.0
                if (dtSec >= 0.02 && samples[i].rangeM >= 40f && samples[i - 1].rangeM >= 40f) {
                    farMaxPct = maxOf(farMaxPct, abs(df) / dtSec * 100.0)
                }
                val cur = fracs[i]
                when (dir) {
                    0 -> if (cur - extreme >= 0.08f) { dir = 1; extreme = cur } else if (extreme - cur >= 0.08f) { dir = -1; extreme = cur }
                    1 -> if (cur > extreme) extreme = cur else if (extreme - cur >= 0.08f) { reversals++; dir = -1; extreme = cur }
                    else -> if (cur < extreme) extreme = cur else if (cur - extreme >= 0.08f) { reversals++; dir = 1; extreme = cur }
                }
            }
            return TrackMetrics(travelDp, reversals, farMaxPct, endLatM)
        }

        // Legacy ATT-10548 baseline (Q=1.8, sig0=0.25, sigTheta=0.022, uncapped slew, 1:1 gain) vs live ATT-10715 pipeline
        fun evalLegacy(samples: List<RawSample>): TrackMetrics {
            var x = samples[0].latM.toDouble()
            var p = minOf(0.25 * 0.25 + (samples[0].rangeM.coerceAtLeast(0f) * 0.022).let { it * it }, 4.0)
            var lastT = samples[0].tMs
            var lastR = samples[0].rangeM
            val fracs = ArrayList<Float>(samples.size)
            for (i in samples.indices) {
                val s = samples[i]
                val rVar = 0.25 * 0.25 + (s.rangeM.coerceAtLeast(0f) * 0.022).let { it * it }
                if (i > 0) {
                    if (abs(s.rangeM - lastR) > 25f || s.tMs - lastT > 2_000L) {
                        x = s.latM.toDouble(); p = minOf(rVar, 4.0)
                    } else {
                        val dt = ((s.tMs - lastT) / 1000.0).coerceIn(0.02, 1.0)
                        val pPred = p + 1.8 * dt
                        val k = pPred / (pPred + rVar)
                        x += k * (s.latM - x)
                        p = (1.0 - k) * pPred
                    }
                    lastT = s.tMs; lastR = s.rangeM
                }
                fracs.add((0.70f + (x.toFloat() / 3.0f) * 0.40f).coerceIn(0.15f, 0.85f))
            }
            return computeMetrics(samples, fracs, x.toFloat())
        }

        fun evalLive(tid: Int, samples: List<RawSample>): TrackMetrics {
            val stabilizer = RadarLateralStabilizer(RadarPoseTrailBuffer())
            val fracs = ArrayList<Float>(samples.size)
            var lastLat = 0f
            for (s in samples) {
                val out = stabilizer.stabilizeTargets(listOf(target(id = tid, rangeM = s.rangeM, latM = s.latM)), s.tMs)[0]
                lastLat = out.lateralOffsetMeters!!
                fracs.add(RadarOverlayMath.calculateFullScreenHorizontalFraction(out))
            }
            return computeMetrics(samples, fracs, lastLat)
        }

        for (tid in listOf(160, 165, 19)) {
            val samples = tracks[tid]!!
            val base = evalLegacy(samples)
            val live = evalLive(tid, samples)
            assertTrue("tid=$tid far-range max speed must stay <= 15 %W/s (was ${live.farMaxPctPerSec})", live.farMaxPctPerSec <= 15.0)
            assertTrue("tid=$tid lateral travel must drop >= 50% (base=${base.travelDp}, live=${live.travelDp})", live.travelDp <= base.travelDp * 0.50)
            assertTrue("tid=$tid reversals must drop strongly (base=${base.reversals}, live=${live.reversals})", live.reversals <= base.reversals / 2)
        }
        val m203Base = evalLegacy(tracks[203]!!)
        val m203Live = evalLive(203, tracks[203]!!)
        assertTrue("tid=203 far-range max speed must stay <= 15 %W/s (was ${m203Live.farMaxPctPerSec})", m203Live.farMaxPctPerSec <= 15.0)
        assertTrue("tid=203 reversals must drop strongly (base=${m203Base.reversals}, live=${m203Live.reversals})", m203Live.reversals < m203Base.reversals)
        val m158Live = evalLive(158, tracks[158]!!)
        assertTrue("tid=158 must preserve passing lane side at close pass (was ${m158Live.endLatM})", m158Live.endLatM <= -2.5f)

        // 3. Criterion 3: Smooth close-range overtake pull-out (<= 15 m, 0.0 -> -2.5 m over 1.5 s & 2.0 s)
        for (rampSec in listOf(1.5, 2.0)) {
            val stabilizer = RadarLateralStabilizer(RadarPoseTrailBuffer())
            var tMs = 10_000L
            for (k in 0 until 5) {
                stabilizer.stabilizeTargets(listOf(target(id = 99, rangeM = 15f, latM = 0.0f, latSpeedMps = null)), tMs)
                tMs += 166L
            }
            val tStart = tMs - 166L
            var at1500ms: RadarTarget? = null
            for (k in 1..12) {
                val elapsedSec = k * 0.166
                val rawLat = (-2.5 * (elapsedSec / rampSec).coerceIn(0.0, 1.0)).toFloat()
                val rangeM = (15.0 - 5.5 * elapsedSec).coerceAtLeast(4.0).toFloat()
                val out = stabilizer.stabilizeTargets(listOf(target(id = 99, rangeM = rangeM, latM = rawLat, latSpeedMps = null)), tStart + (elapsedSec * 1000.0).toLong())[0]
                if (k == 9) at1500ms = out // t = 1.494 s <= 1.5 s
            }
            assertNotNull(at1500ms)
            assertTrue(
                "Smooth $rampSec s close pull-out must shift past -1.45 m by 1.5 s (was ${at1500ms!!.lateralOffsetMeters})",
                at1500ms.lateralOffsetMeters!! <= -1.45f
            )
            assertTrue(
                "Smooth $rampSec s close pull-out must leave IN_RIDER_LANE within 1.5 s (was ${at1500ms.laneState})",
                at1500ms.laneState != LaneState.IN_RIDER_LANE
            )
            assertTrue(
                "Overlay horizontal fraction at 1.5 s must visibly shift leftward from rider lane 0.70 (was ${RadarOverlayMath.calculateFullScreenHorizontalFraction(at1500ms)})",
                RadarOverlayMath.calculateFullScreenHorizontalFraction(at1500ms) <= 0.52f
            )
        }
    }

    @Test
    @Tst("TST-TRK-105.2")
    fun stabilizeTargets_sharpTurn20261217PreservesTrueDistanceUnpinsOffAxisAndKeepsOvertakes_tstTrk105_2() {
        // 1. Pure helper contract for computeTrueDisplayRange
        assertEquals(0.3f, RadarLateralStabilizer.computeTrueDisplayRange(0.3f, 3.6f), 1e-4f)
        assertEquals(-0.5f, RadarLateralStabilizer.computeTrueDisplayRange(-0.5f, 3.7f), 1e-4f)
        assertEquals(-0.5f, RadarLateralStabilizer.computeTrueDisplayRange(-0.5f, 3.7f, roadArcDistanceMeters = 12.0f), 1e-4f)
        assertEquals(-2.6f, RadarLateralStabilizer.computeTrueDisplayRange(-2.6f, 0.0f), 1e-4f)
        assertEquals(25.0f, RadarLateralStabilizer.computeTrueDisplayRange(0.0f, 25.0f), 1e-3f)
        assertEquals(25.0f, RadarLateralStabilizer.computeTrueDisplayRange(0.0f, 25.0f, roadArcDistanceMeters = 32.0f), 1e-3f)
        assertEquals(25.0032f, RadarLateralStabilizer.computeTrueDisplayRange(-0.4f, 25.0f), 1e-3f)
        assertEquals(8.5094f, RadarLateralStabilizer.computeTrueDisplayRange(-0.4f, -8.5f), 1e-3f)
        assertEquals(27.817f, RadarLateralStabilizer.computeTrueDisplayRange(4.8f, 27.4f), 0.05f)
        assertEquals(44.748f, RadarLateralStabilizer.computeTrueDisplayRange(10.9f, 43.4f), 0.05f)
        assertEquals(32.0f, RadarLateralStabilizer.computeTrueDisplayRange(4.8f, 27.4f, roadArcDistanceMeters = 32.0f, isDivergingTurnExit = false), 0.05f)
        assertEquals(27.817f, RadarLateralStabilizer.computeTrueDisplayRange(4.8f, 27.4f, roadArcDistanceMeters = 32.0f, isDivergingTurnExit = true), 0.05f)

        // 2. Load authentic 2026-12-17_060455 RearVue 820 tracks (tid=167, 209, 169, 62, 85, 109)
        data class TurnSample(val tMs: Long, val rangeM: Float, val latM: Float, val speedMps: Float, val threat: ThreatLevel)
        val tracks = LinkedHashMap<Int, MutableList<TurnSample>>()
        val stream = javaClass.getResourceAsStream("/fixtures/att10652_2026_12_17_radar_turns.csv")
        assertNotNull("Authentic 2026-12-17 fixture must exist in test resources", stream)
        BufferedReader(InputStreamReader(stream!!)).use { reader ->
            reader.readLine()
            reader.lineSequence().filter { it.isNotBlank() }.forEach { line ->
                val c = line.split(',')
                tracks.getOrPut(c[0].toInt()) { ArrayList() }.add(
                    TurnSample(c[1].toLong(), c[2].toFloat(), c[3].toFloat(), c[4].toFloat(), ThreatLevel.valueOf(c[5]))
                )
            }
        }
        assertEquals(setOf(167, 209, 169, 62, 85, 109), tracks.keys)

        // Helper: build realistic 90-degree right turn pose trail synchronized to a turn window
        fun buildRightTurnTrail(startMs: Long, turnStartMs: Long, endMs: Long, yawRateRadPs: Double): RadarPoseTrailBuffer {
            val trail = RadarPoseTrailBuffer()
            val speed = 6.0
            val dtMs = 40L
            val dtSec = dtMs / 1000.0
            var e = 0.0; var n = 0.0; var h = -PI / 2.0
            // Pre-populate 100 m straight pre-turn trail ending at startMs
            var t = startMs - 16_000L
            while (t <= endMs) {
                val omega = if (t >= turnStartMs) yawRateRadPs else 0.0
                trail.recordPose(t, e, n, UnicycleOdometryEkf.normalizeAngle(h), speed, omega, PhoneCarriageMode.BIKE_HANDLEBAR)
                val hm = h + 0.5 * omega * dtSec
                e += speed * cos(hm) * dtSec
                n += speed * sin(hm) * dtSec
                h += omega * dtSec
                t += dtMs
            }
            return trail
        }

        // 3. Replay tid=167 (t=545.6..548.8 s, raw rng 30.6 -> 4.8 m, lat 0 -> +27.4 m) BOTH radar-only and with 90-deg turn trail
        val s167 = tracks[167]!!
        for (withTrail in listOf(false, true)) {
            val trail = if (withTrail) buildRightTurnTrail(s167.first().tMs, 545_600L, s167.last().tMs, -0.42) else RadarPoseTrailBuffer()
            val stab = RadarLateralStabilizer(trail, initialLatencyOffsetMs = 0L)
            val turnWindowOutputs = ArrayList<RadarTarget>()
            for (s in s167) {
                val out = stab.stabilizeTargets(
                    listOf(
                        RadarTarget(
                            targetId = 167,
                            rangeMeters = s.rangeM,
                            approachSpeedMps = s.speedMps,
                            threatLevel = s.threat,
                            lateralOffsetMeters = s.latM,
                            laneState = LaneState.IN_RIDER_LANE,
                            vehicleSizeCategory = VehicleSizeCategory.CAR
                        )
                    ),
                    s.tMs
                )[0]
                if (s.tMs >= 545_600L) turnWindowOutputs.add(out)
            }
            val minDispRange = turnWindowOutputs.minOf { it.rangeMeters }
            val finalTarget = turnWindowOutputs.last()
            assertTrue("tid=167 (trail=$withTrail) must preserve >= 24.5 m separation (min was $minDispRange)", minDispRange >= 24.5f)
            assertTrue("tid=167 (trail=$withTrail) final range must stay in 25..36 m (was ${finalTarget.rangeMeters})", finalTarget.rangeMeters in 25.0f..36.0f)
            assertTrue("tid=167 (trail=$withTrail) must release center-lane pinning toward right exit (> +2.8 m, was ${finalTarget.lateralOffsetMeters})", finalTarget.lateralOffsetMeters!! > 2.8f)
            assertEquals("tid=167 (trail=$withTrail) non-closing tail approachSpeedMps must clamp to 0 m/s", 0.0f, finalTarget.approachSpeedMps, 0.2f)
            assertTrue("tid=167 (trail=$withTrail) must NOT trigger top PASS_OUT_TOP exit", !RadarOverlayMath.shouldTriggerPassOutExit(finalTarget, isSharpRiderTurn = withTrail))
        }

        // 4. Replay tid=209 (t=149.5..152.2 s, raw rng 50.8 -> 10.9 m, lat +4.2 -> +43.4 m) BOTH radar-only and with right-turn trail
        val s209 = tracks[209]!!
        for (withTrail in listOf(false, true)) {
            val trail = if (withTrail) buildRightTurnTrail(s209.first().tMs, 149_500L, s209.last().tMs, -0.35) else RadarPoseTrailBuffer()
            val stab = RadarLateralStabilizer(trail, initialLatencyOffsetMs = 0L)
            val turnWindowOutputs = ArrayList<RadarTarget>()
            for (s in s209) {
                val out = stab.stabilizeTargets(
                    listOf(
                        RadarTarget(
                            targetId = 209,
                            rangeMeters = s.rangeM,
                            approachSpeedMps = s.speedMps,
                            threatLevel = s.threat,
                            lateralOffsetMeters = s.latM,
                            laneState = LaneState.PASSING_LANE,
                            vehicleSizeCategory = VehicleSizeCategory.CAR
                        )
                    ),
                    s.tMs
                )[0]
                if (s.tMs >= 149_500L) turnWindowOutputs.add(out)
            }
            val minDispRange = turnWindowOutputs.minOf { it.rangeMeters }
            val finalTarget = turnWindowOutputs.last()
            assertTrue("tid=209 (trail=$withTrail) must preserve >= 41.0 m separation (min was $minDispRange)", minDispRange >= 41.0f)
            assertTrue("tid=209 (trail=$withTrail) final range must stay in 43..56 m (was ${finalTarget.rangeMeters})", finalTarget.rangeMeters in 43.0f..56.0f)
            assertEquals("tid=209 (trail=$withTrail) non-closing tail approachSpeedMps must clamp to 0 m/s", 0.0f, finalTarget.approachSpeedMps, 0.2f)
            if (withTrail) {
                assertTrue("tid=209 (trail=true) must unpin toward right exit (> +2.8 m, was ${finalTarget.lateralOffsetMeters})", finalTarget.lateralOffsetMeters!! > 2.8f)
            }
            assertTrue("tid=209 (trail=$withTrail) must NOT trigger top PASS_OUT_TOP exit", !RadarOverlayMath.shouldTriggerPassOutExit(finalTarget, isSharpRiderTurn = withTrail))
        }

        // 5. Authentic straight-road overtakes tid=169 & tid=62 continue tracking smoothly to 0 m and trigger PASS_OUT_TOP
        run {
            val stab169 = RadarLateralStabilizer(RadarPoseTrailBuffer())
            var lastActive169: RadarTarget? = null
            var minRange169 = Float.MAX_VALUE
            for (s in tracks[169]!!) {
                val out = stab169.stabilizeTargets(
                    listOf(RadarTarget(169, s.rangeM, s.speedMps, s.threat, s.latM, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR)),
                    s.tMs
                )[0]
                minRange169 = minOf(minRange169, out.rangeMeters)
                if (s.threat != ThreatLevel.NONE) lastActive169 = out
            }
            assertTrue("tid=169 must track cleanly to <= 0.0 m (min was $minRange169)", minRange169 <= 0.0f)
            assertNotNull(lastActive169)
            assertTrue("tid=169 final active frame (${lastActive169!!.rangeMeters} m, lat=${lastActive169.lateralOffsetMeters}) must trigger PASS_OUT_TOP", RadarOverlayMath.shouldTriggerPassOutExit(lastActive169))

            val stab62 = RadarLateralStabilizer(RadarPoseTrailBuffer())
            var lastActive62: RadarTarget? = null
            for (s in tracks[62]!!) {
                val out = stab62.stabilizeTargets(
                    listOf(RadarTarget(62, s.rangeM, s.speedMps, s.threat, s.latM, laneState = LaneState.IN_RIDER_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR)),
                    s.tMs
                )[0]
                if (s.threat != ThreatLevel.NONE) lastActive62 = out
            }
            assertNotNull(lastActive62)
            assertTrue("tid=62 fast overtake must close to <= 2.0 m (was ${lastActive62!!.rangeMeters})", lastActive62.rangeMeters <= 2.0f)
            assertTrue("tid=62 fast overtake must trigger PASS_OUT_TOP", RadarOverlayMath.shouldTriggerPassOutExit(lastActive62))
        }

        // 6. Close off-axis side-exits tid=85 & tid=109 preserve Euclidean distance and NEVER trigger PASS_OUT_TOP
        for ((tid, expectedMinRange) in listOf(85 to 6.8f, 109 to 7.5f)) {
            val stab = RadarLateralStabilizer(RadarPoseTrailBuffer())
            var finalOut: RadarTarget? = null
            for (s in tracks[tid]!!) {
                finalOut = stab.stabilizeTargets(
                    listOf(RadarTarget(tid, s.rangeM, s.speedMps, s.threat, s.latM, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR)),
                    s.tMs
                )[0]
            }
            assertNotNull(finalOut)
            assertTrue("tid=$tid final Euclidean range must stay >= $expectedMinRange m (was ${finalOut!!.rangeMeters})", finalOut.rangeMeters >= expectedMinRange)
            assertTrue("tid=$tid wide off-axis departure must NOT trigger PASS_OUT_TOP", !RadarOverlayMath.shouldTriggerPassOutExit(finalOut))
        }

        // 7. Signed rawRangeMeters <= 0f on >= 90-deg sharp turn at wide |rawLat| = 25 m preserves >= 25 m & 0 m/s closing speed,
        //    while passing-corridor negative tails (-0.5 m, +3.7 m) and (-2.6 m, 0.0 m) remain untouched.
        run {
            val turnStab = RadarLateralStabilizer(RadarPoseTrailBuffer())
            turnStab.stabilizeTargets(listOf(RadarTarget(301, 2.0f, 10.0f, ThreatLevel.APPROACHING, 25.0f, laneState = LaneState.PASSING_LANE)), 10_000L)
            val atZero = turnStab.stabilizeTargets(
                listOf(RadarTarget(301, 0.0f, 10.0f, ThreatLevel.APPROACHING, 25.2f, laneState = LaneState.PASSING_LANE)),
                10_160L
            )[0]
            val atNeg = turnStab.stabilizeTargets(
                listOf(RadarTarget(301, -0.4f, 10.0f, ThreatLevel.APPROACHING, 25.4f, laneState = LaneState.PASSING_LANE)),
                10_320L
            )[0]
            assertTrue("Wide off-axis rawRange=0.0f must preserve >= 25.0 m (was ${atZero.rangeMeters})", atZero.rangeMeters >= 25.0f)
            assertEquals("Wide off-axis rawRange=0.0f must clamp non-closing speed to 0 m/s", 0.0f, atZero.approachSpeedMps, 1e-4f)
            assertTrue("Wide off-axis rawRange=0.0f must NOT trigger PASS_OUT_TOP", !RadarOverlayMath.shouldTriggerPassOutExit(atZero))
            assertTrue("Wide off-axis rawRange=-0.4f must preserve >= 25.0 m (was ${atNeg.rangeMeters})", atNeg.rangeMeters >= 25.0f)
            assertEquals("Wide off-axis rawRange=-0.4f must clamp non-closing speed to 0 m/s", 0.0f, atNeg.approachSpeedMps, 1e-4f)
            assertTrue("Wide off-axis rawRange=-0.4f must NOT trigger PASS_OUT_TOP", !RadarOverlayMath.shouldTriggerPassOutExit(atNeg))

            val passStab = RadarLateralStabilizer(RadarPoseTrailBuffer())
            val tail1 = passStab.stabilizeTargets(listOf(RadarTarget(302, -0.5f, 4.0f, ThreatLevel.APPROACHING, 3.7f)), 20_000L)[0]
            val tail2 = passStab.stabilizeTargets(listOf(RadarTarget(303, -2.6f, 4.0f, ThreatLevel.APPROACHING, 0.0f)), 20_160L)[0]
            assertEquals(-0.5f, tail1.rangeMeters, 1e-4f)
            assertEquals(-2.6f, tail2.rangeMeters, 1e-4f)
        }
    }
}
