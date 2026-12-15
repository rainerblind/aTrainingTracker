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
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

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
}
