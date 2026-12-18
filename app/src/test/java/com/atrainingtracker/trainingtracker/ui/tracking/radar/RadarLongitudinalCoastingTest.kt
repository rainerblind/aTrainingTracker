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

package com.atrainingtracker.trainingtracker.ui.tracking.radar

import com.atrainingtracker.banalservice.devices.radar.LaneState
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarSource
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.devices.radar.VehicleSizeCategory
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Pure-JVM verification suite for 60 fps constant-velocity longitudinal coasting, `~110 ms`
 * smooth catch-up residual blending, `>= 25 m` ID-reuse instant reset, zero-speed/non-finite
 * fallback, zero-idle frame-loop gating, and `ATT-10608` dropout-hold + pass-out exit handoff
 * (`ATT-10631`, `REQ-TRK-108`, `TST-TRK-108`).
 */
class RadarLongitudinalCoastingTest {

    @Test
    @Tst("TST-TRK-108.1")
    fun coastsSmoothlyUpTo450MsCapClampsAtZeroAndBridgesDropoutHold_tstTrk108_1() {
        // AC-1: 30.0 m at 8.0 m/s with no new packet for 350..600 ms
        val session = RadarLongitudinalCoastSession()
        val approaching = RadarTarget(
            targetId = 1,
            rangeMeters = 30.0f,
            approachSpeedMps = 8.0f,
            threatLevel = ThreatLevel.APPROACHING
        )
        val token = session.ingest(targets = listOf(approaching), nowMs = 1_000L)
        assertNotNull("Coasting target must activate frame loop", token)
        assertTrue("Target with positive speed must use coast predictor", session.usesCoastPredictor(1))

        assertEquals(30.0f, session.evaluateRangeMeters(1, 30.0f, 1_000L), 0.001f)
        assertEquals(29.2f, session.evaluateRangeMeters(1, 30.0f, 1_100L), 0.001f)
        assertEquals(28.0f, session.evaluateRangeMeters(1, 30.0f, 1_250L), 0.001f)
        assertEquals(27.2f, session.evaluateRangeMeters(1, 30.0f, 1_350L), 0.001f)
        assertEquals(26.4f, session.evaluateRangeMeters(1, 30.0f, 1_450L), 0.001f)
        assertEquals(26.4f, session.evaluateRangeMeters(1, 30.0f, 1_600L), 0.001f)

        // Monotonic 60 fps progression across 0..450 ms, then flat freeze after 450 ms
        var prev = 30.0f
        for (dt in 16L..448L step 16L) {
            val r = session.evaluateRangeMeters(1, 30.0f, 1_000L + dt)
            assertTrue("Expected monotonic forward coast at dt=$dt ms ($r < $prev)", r < prev)
            prev = r
        }
        assertTrue("Active motion must stay true just before 450 ms cap", session.hasActiveMotionAt(1_449L))
        assertFalse("Active motion must terminate at 450 ms cap", session.hasActiveMotionAt(1_450L))

        // 0.0 m floor clamping: 1.6 m at 8.0 m/s hits 0.0 m at +200 ms and never overshoots negative
        val closeTarget = RadarTarget(targetId = 2, rangeMeters = 1.6f, approachSpeedMps = 8.0f)
        session.ingest(targets = listOf(closeTarget), nowMs = 2_000L)
        assertEquals(0.8f, session.evaluateRangeMeters(2, 1.6f, 2_100L), 0.001f)
        assertEquals(0.0f, session.evaluateRangeMeters(2, 1.6f, 2_200L), 0.001f)
        assertEquals(0.0f, session.evaluateRangeMeters(2, 1.6f, 2_400L), 0.001f)
        assertFalse("Active motion must stop as soon as 0.0 m clamp is reached at +200 ms", session.hasActiveMotionAt(2_200L))

        // Seamless ATT-10608 dropout-hold integration: held target keeps coasting without re-anchoring
        val holdSession = RadarDisplayDropoutHoldSession()
        val coastSession = RadarLongitudinalCoastSession()
        val car227 = RadarTarget(
            targetId = 227,
            rangeMeters = 12.0f,
            approachSpeedMps = 2.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = -1.5f,
            laneState = LaneState.PASSING_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        val s0 = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(car227),
            lastUpdateRealtimeMs = 10_000L,
            source = RadarSource.BLE
        )
        val h0 = holdSession.stabilize(s0, nowMs = 10_000L)
        coastSession.ingest(h0.radarState.targets, h0.heldTargetIds, nowMs = 10_000L)

        // Empty 02 xx blip at +120 ms and +250 ms: heldTargetIds contains 227 -> MUST NOT re-anchor to 12.0 m
        val empty1 = s0.copy(overallThreatLevel = ThreatLevel.NONE, targets = emptyList(), lastUpdateRealtimeMs = 10_120L)
        val h1 = holdSession.stabilize(empty1, nowMs = 10_120L)
        assertTrue("227 must be held during blip 1", 227 in h1.heldTargetIds)
        coastSession.ingest(h1.radarState.targets, h1.heldTargetIds, nowMs = 10_120L)
        assertEquals(11.76f, coastSession.evaluateRangeMeters(227, 12.0f, 10_120L), 0.001f)

        val empty2 = s0.copy(overallThreatLevel = ThreatLevel.NONE, targets = emptyList(), lastUpdateRealtimeMs = 10_250L)
        val h2 = holdSession.stabilize(empty2, nowMs = 10_250L)
        assertTrue("227 must remain held during blip 2", 227 in h2.heldTargetIds)
        coastSession.ingest(h2.radarState.targets, h2.heldTargetIds, nowMs = 10_250L)
        assertEquals(11.50f, coastSession.evaluateRangeMeters(227, 12.0f, 10_250L), 0.001f)
        // Original measured rangeMeters on held target remains untouched (12.0 m for badge)
        assertEquals(12.0f, h2.radarState.targets.single().rangeMeters, 0.001f)
    }

    @Test
    @Tst("TST-TRK-108.2")
    fun reconcilesBrakingAndAccelerationOver110MsAndResetsOn25mIdReuse_tstTrk108_2() {
        // AC-2: Vehicle coasted 20.0 m -> 17.2 m over 350 ms (8.0 m/s), then braked: packet reports 18.5 m @ 4.0 m/s
        val initial = RadarOverlayMath.stepLongitudinalCoast(
            previous = null,
            incomingRangeMeters = 20.0f,
            incomingApproachSpeedMps = 8.0f,
            nowMs = 1_000L
        )
        assertEquals(17.2f, RadarOverlayMath.evaluateLongitudinalCoastRange(initial, 1_350L), 0.001f)

        val afterBrake = RadarOverlayMath.stepLongitudinalCoast(
            previous = initial,
            incomingRangeMeters = 18.5f,
            incomingApproachSpeedMps = 4.0f,
            nowMs = 1_350L
        )
        assertEquals(-1.3f, afterBrake.residualOffsetMeters, 0.001f)
        assertEquals(RadarOverlayMath.COAST_CATCHUP_DURATION_MS, afterBrake.blendDurationMs)
        assertTrue(
            "Catch-up blend duration must lie inside 100..120 ms window",
            afterBrake.blendDurationMs in 100L..120L
        )

        // Exact C^0 continuity at arrival: zero instantaneous backward snap
        val atArrival = RadarOverlayMath.evaluateLongitudinalCoastRange(afterBrake, 1_350L)
        assertEquals("Displayed position at packet arrival must remain 17.2 m (no instant snap)", 17.2f, atArrival, 0.001f)

        // Smooth frame-to-frame convergence across 110 ms (no frame jumps > 0.35 m)
        var prev = atArrival
        for (dt in 16L..110L step 16L) {
            val r = RadarOverlayMath.evaluateLongitudinalCoastRange(afterBrake, 1_350L + dt)
            assertTrue("Single 60 fps frame step must stay smooth (delta=${abs(r - prev)})", abs(r - prev) <= 0.35f)
            prev = r
        }

        // Exact convergence onto updated (18.5 m, 4.0 m/s) trajectory at t = +110 ms and beyond
        val atBlendEnd = RadarOverlayMath.evaluateLongitudinalCoastRange(afterBrake, 1_350L + 110L)
        assertEquals(18.5f - 4.0f * 0.11f, atBlendEnd, 0.001f)
        val atPlus200 = RadarOverlayMath.evaluateLongitudinalCoastRange(afterBrake, 1_350L + 200L)
        assertEquals(18.5f - 4.0f * 0.20f, atPlus200, 0.001f)

        // Acceleration catch-up: coasted 30.0 -> 27.2 m, new packet 25.5 m @ 12.0 m/s -> strictly forward monotonic
        val accelStart = RadarOverlayMath.stepLongitudinalCoast(null, 30.0f, 8.0f, 5_000L)
        val afterAccel = RadarOverlayMath.stepLongitudinalCoast(accelStart, 25.5f, 12.0f, 5_350L)
        assertEquals(27.2f, RadarOverlayMath.evaluateLongitudinalCoastRange(afterAccel, 5_350L), 0.001f)
        var prevAccel = 27.2f
        for (dt in 16L..128L step 16L) {
            val r = RadarOverlayMath.evaluateLongitudinalCoastRange(afterAccel, 5_350L + dt)
            assertTrue("Accelerating blend must advance monotonically forward ($r < $prevAccel)", r < prevAccel)
            prevAccel = r
        }
        assertEquals(
            25.5f - 12.0f * 0.11f,
            RadarOverlayMath.evaluateLongitudinalCoastRange(afterAccel, 5_350L + 110L),
            0.001f
        )

        // Reused target ID (>= 25.0 m jump): instant reset with 0 ms blend
        val reusedFar = RadarOverlayMath.stepLongitudinalCoast(afterBrake, 140.0f, 10.0f, 1_550L)
        assertEquals(0.0f, reusedFar.residualOffsetMeters, 0.001f)
        assertEquals(0L, reusedFar.blendDurationMs)
        assertEquals(140.0f, RadarOverlayMath.evaluateLongitudinalCoastRange(reusedFar, 1_550L), 0.001f)

        // Exact 25.0 m threshold boundary reset
        val exactBoundary = RadarOverlayMath.stepLongitudinalCoast(initial, 17.2f + 25.0f, 6.0f, 1_350L)
        assertEquals(0.0f, exactBoundary.residualOffsetMeters, 0.001f)
        assertEquals(0L, exactBoundary.blendDurationMs)
        assertEquals(42.2f, RadarOverlayMath.evaluateLongitudinalCoastRange(exactBoundary, 1_350L), 0.001f)

        // Braking all the way to 0.0 m/s: finishes smooth 110 ms blend, then becomes completely idle
        val brakedToStop = RadarOverlayMath.stepLongitudinalCoast(initial, 18.0f, 0.0f, 1_350L)
        assertTrue("Braking to stop with residual must smoothly blend", brakedToStop.usePredictor)
        assertEquals(17.2f, RadarOverlayMath.evaluateLongitudinalCoastRange(brakedToStop, 1_350L), 0.001f)
        assertEquals(18.0f, RadarOverlayMath.evaluateLongitudinalCoastRange(brakedToStop, 1_350L + 110L), 0.001f)
        assertEquals(1_350L + 110L, RadarOverlayMath.resolveLongitudinalCoastActiveUntilMs(brakedToStop))
    }

    @Test
    @Tst("TST-TRK-108.3")
    fun handlesZeroNegativeAndNonFiniteSpeedWithZeroActiveIdleMotion_tstTrk108_3() {
        val nonCoastableSpeeds = listOf(0.0f, -0.5f, -15.0f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)
        for (speed in nonCoastableSpeeds) {
            assertFalse("Speed $speed must NOT be coastable", RadarOverlayMath.isCoastableApproachSpeed(speed))
            val session = RadarLongitudinalCoastSession()
            val target = RadarTarget(targetId = 7, rangeMeters = 42.0f, approachSpeedMps = speed)
            val loopToken = session.ingest(targets = listOf(target), nowMs = 1_000L)
            assertNull("Non-coastable speed $speed must NOT start frame loop", loopToken)
            assertFalse("Non-coastable speed $speed must fall back to standard tween", session.usesCoastPredictor(7))
            assertFalse("Non-coastable speed $speed must report zero active motion", session.hasActiveMotionAt(1_000L))
            assertEquals(42.0f, session.evaluateRangeMeters(7, 42.0f, 1_300L), 0.001f)
        }

        // Non-finite and negative ranges are safely clamped >= 0.0f without NaN/Infinity propagation
        val badRangeTargets = listOf(
            RadarTarget(targetId = 1, rangeMeters = Float.NaN, approachSpeedMps = 10.0f),
            RadarTarget(targetId = 2, rangeMeters = Float.POSITIVE_INFINITY, approachSpeedMps = 10.0f),
            RadarTarget(targetId = 3, rangeMeters = -3.0f, approachSpeedMps = 10.0f)
        )
        val badSession = RadarLongitudinalCoastSession()
        val badToken = badSession.ingest(targets = badRangeTargets, nowMs = 5_000L)
        assertNull("Zero-clamped / non-finite range targets need zero coasting frames", badToken)
        for (t in badRangeTargets) {
            val evaluated = badSession.evaluateRangeMeters(t.targetId, t.rangeMeters, 5_200L)
            assertTrue("Evaluated range must be finite and >= 0", evaluated.isFinite() && evaluated >= 0.0f)
            assertEquals(0.0f, evaluated, 0.001f)
        }

        // Clear road & disconnect immediately stop loop and clear state
        val session = RadarLongitudinalCoastSession()
        val approaching = RadarTarget(targetId = 1, rangeMeters = 50.0f, approachSpeedMps = 10.0f)
        assertNotNull(session.ingest(listOf(approaching), nowMs = 100L))
        assertTrue(session.hasActiveMotionAt(200L))
        assertNull("Clear road must stop frame loop immediately", session.ingest(emptyList(), nowMs = 200L))
        assertFalse(session.hasActiveMotionAt(200L))

        assertNotNull(session.ingest(listOf(approaching), nowMs = 300L))
        assertNull(
            "Disconnected/inactive overlay must reset and stop frame loop",
            session.ingest(listOf(approaching), nowMs = 350L, isConnectedAndActive = false)
        )
        assertFalse(session.hasActiveMotionAt(350L))

        // Backward clock evaluation clamps dt >= 0 safely
        val state = RadarOverlayMath.stepLongitudinalCoast(null, 25.0f, 10.0f, nowMs = 10_000L)
        assertEquals(25.0f, RadarOverlayMath.evaluateLongitudinalCoastRange(state, 9_500L), 0.001f)
    }

    @Test
    @Tst("TST-TRK-108.4")
    fun supportsBleV2BleV1AndAntPlusUniformlyWithPassOutRangeHandoff_tstTrk108_4() {
        // Identical longitudinal coasting math across BLE V2 (2D), BLE V1 (1D), and ANT+ targets
        val bleV2Target = RadarTarget(
            targetId = 1,
            rangeMeters = 35.0f,
            approachSpeedMps = 10.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = -1.4f,
            laneState = LaneState.PASSING_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        val bleV1Target = RadarTarget(
            targetId = 1,
            rangeMeters = 35.0f,
            approachSpeedMps = 10.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = null,
            laneState = LaneState.UNKNOWN,
            vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT
        )
        val antPlusTarget = RadarTarget(
            targetId = 1,
            rangeMeters = 35.0f,
            approachSpeedMps = 10.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = 0.0f,
            laneState = LaneState.IN_RIDER_LANE,
            vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT
        )

        val results = listOf(bleV2Target, bleV1Target, antPlusTarget).map { target ->
            val session = RadarLongitudinalCoastSession()
            session.ingest(listOf(target), nowMs = 1_000L)
            listOf(1_000L, 1_150L, 1_300L, 1_450L, 1_600L).map { t ->
                session.evaluateRangeMeters(target.targetId, target.rangeMeters, t)
            }
        }
        val expected = listOf(35.0f, 33.5f, 32.0f, 30.5f, 30.5f)
        for (trajectory in results) {
            for (i in expected.indices) {
                assertEquals(expected[i], trajectory[i], 0.001f)
            }
        }

        // Close-range pass-out handoff captures exact coasted startRangeMeters without backward snap
        val coastSession = RadarLongitudinalCoastSession()
        val passOutSession = RadarPassOutExitSession()
        val passingCar = RadarTarget(
            targetId = 9,
            rangeMeters = 10.0f,
            approachSpeedMps = 12.0f,
            threatLevel = ThreatLevel.FAST_APPROACHING,
            lateralOffsetMeters = -1.8f,
            laneState = LaneState.PASSING_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        val activeState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(passingCar),
            lastUpdateRealtimeMs = 5_000L,
            source = RadarSource.BLE
        )
        passOutSession.update(activeState, 175.0f, true, isConnected = true, isSmartOverlay = true)
        coastSession.ingest(activeState.targets, nowMs = 5_000L)
        coastSession.setFrameClockMs(5_250L)
        assertEquals(7.0f, coastSession.evaluateRangeMeters(9, 10.0f), 0.001f)

        val clearState = activeState.copy(
            overallThreatLevel = ThreatLevel.NONE,
            targets = emptyList(),
            lastUpdateRealtimeMs = 5_250L
        )
        val exits = passOutSession.update(
            radarState = clearState,
            maxRangeMeters = 175.0f,
            has2DLateralData = true,
            isConnected = true,
            isSmartOverlay = true,
            rangeResolver = { id, fallback -> coastSession.evaluateRangeMeters(id, fallback) }
        )
        assertEquals("Close passing vehicle must trigger 1 pass-out exit", 1, exits.size)
        assertEquals("Pass-out exit must start at exact coasted range (7.0 m)", 7.0f, exits.single().startRangeMeters, 0.001f)
        assertEquals("Measured target rangeMeters must remain untouched (10.0 m)", 10.0f, exits.single().target.rangeMeters, 0.001f)
    }
}
