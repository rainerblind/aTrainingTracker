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

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit test suite verifying 1,000 ms rolling window latching, Rule 1.8 constructor parity,
 * dropout-tolerant & turn-guarded passing hysteresis, spike-resistant speed confirmation,
 * and bounded lateral passing clearance in [RadarWindowAggregator] (`TST-CON-028.3`, `TST-CON-030.4`).
 */
class RadarWindowAggregatorTest {

    private var simTimeMs = 1_000L
    private var simTurn = RiderTurnSnapshot()
    private lateinit var aggregator: RadarWindowAggregator

    @Before
    fun setUp() {
        simTimeMs = 1_000L
        simTurn = RiderTurnSnapshot()
        aggregator = RadarWindowAggregator(clock = { simTimeMs }, turnStateProvider = { simTurn })
    }

    @Test
    fun testRule18ConstructorStateSeedingParity() {
        assertFalse(aggregator.hasReceivedData)
        assertEquals(0, aggregator.getVehicleCount())

        val snapshot = aggregator.sampleAndResetWindow()
        assertEquals(0, snapshot.threatCount)
        assertNull(snapshot.closestDistanceMeters)
        assertEquals(0.0, snapshot.approachSpeedMps, 0.001)
        assertEquals(0, snapshot.vehicleCount)

        aggregator.onTargetsUpdated(listOf(RadarTarget(1, 30f, 6f, ThreatLevel.APPROACHING)))
        assertTrue(aggregator.hasReceivedData)

        aggregator.resetSession()
        assertFalse(aggregator.hasReceivedData)
        assertEquals(0, aggregator.getVehicleCount())
    }

    @Test
    fun testWindowAggregator_latchesConfirmedPeakSpeedAndMinDistanceOverWindow() {
        aggregator.onTargetsUpdated(listOf(RadarTarget(1, 70f, 5f, ThreatLevel.APPROACHING)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(
            listOf(
                RadarTarget(1, 45f, 9f, ThreatLevel.APPROACHING),
                RadarTarget(2, 85f, 4f, ThreatLevel.APPROACHING)
            )
        )
        simTimeMs += 125L
        aggregator.onTargetsUpdated(
            listOf(
                RadarTarget(1, 30f, 9f, ThreatLevel.APPROACHING),
                RadarTarget(2, 60f, 5f, ThreatLevel.APPROACHING)
            )
        )

        val tick1 = aggregator.sampleAndResetWindow()
        assertEquals(2, tick1.threatCount)
        assertEquals(30.0, tick1.closestDistanceMeters!!, 0.001)
        assertEquals(9.0, tick1.approachSpeedMps, 0.001)

        simTimeMs += 1_001L
        val tick2 = aggregator.sampleAndResetWindow()
        assertEquals(0, tick2.threatCount)
        assertNull(tick2.closestDistanceMeters)
        assertEquals(0.0, tick2.approachSpeedMps, 0.001)
    }

    @Test
    fun testRollingWindow_retainsBurstsAcrossSubSecondPacketsUntilOneSecondDecay() {
        aggregator.onTargetsUpdated(listOf(RadarTarget(1, 10.0f, 14.5f, ThreatLevel.APPROACHING)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(listOf(RadarTarget(1, 4.2f, 14.5f, ThreatLevel.APPROACHING)))
        val burstTs = simTimeMs

        // Intermediate clear packet 125 ms later
        simTimeMs = burstTs + 125L
        aggregator.onTargetsUpdated(emptyList())
        val snap125 = aggregator.sampleAndResetWindow()
        assertEquals(1, snap125.threatCount)
        assertEquals(4.2, snap125.closestDistanceMeters!!, 0.001)
        assertEquals(14.5, snap125.approachSpeedMps, 0.001)

        // 500 ms after burst
        simTimeMs = burstTs + 500L
        aggregator.onTargetsUpdated(emptyList())
        val snap500 = aggregator.sampleAndResetWindow()
        assertEquals(1, snap500.threatCount)
        assertEquals(4.2, snap500.closestDistanceMeters!!, 0.001)
        assertEquals(14.5, snap500.approachSpeedMps, 0.001)

        // Road clear expires after full 1,000 ms window (before 1,200 ms grace expiry)
        simTimeMs = burstTs + 1_001L
        aggregator.onTargetsUpdated(emptyList())
        val snap1001 = aggregator.sampleAndResetWindow()
        assertEquals(0, snap1001.threatCount)
        assertNull(snap1001.closestDistanceMeters)
        assertEquals(0.0, snap1001.approachSpeedMps, 0.001)
    }

    @Test
    fun testResetSession_clearsBufferedFramesImmediately() {
        aggregator.onTargetsUpdated(listOf(RadarTarget(1, 20f, 10f, ThreatLevel.APPROACHING)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(listOf(RadarTarget(1, 15f, 10f, ThreatLevel.APPROACHING)))
        assertEquals(1, aggregator.sampleAndResetWindow().threatCount)

        aggregator.resetSession()
        val postReset = aggregator.sampleAndResetWindow()
        assertEquals(0, postReset.threatCount)
        assertNull(postReset.closestDistanceMeters)
        assertEquals(0.0, postReset.approachSpeedMps, 0.001)
        assertEquals(0, aggregator.getVehicleCount())
    }

    @Test
    @Tst("TST-CON-030.4")
    fun testVehicleCounter_dropoutGraceWindowAndLastSeenPassQualification() {
        // Vehicle 1 approaches from 80 m -> 5 m with 2-frame (250 ms) dropout mid-approach
        aggregator.onTargetsUpdated(listOf(RadarTarget(1, 80f, 10f, ThreatLevel.APPROACHING)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(listOf(RadarTarget(1, 40f, 10f, ThreatLevel.APPROACHING)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(listOf(RadarTarget(1, 12f, 10f, ThreatLevel.APPROACHING)))
        // 2-frame dropout (250 ms < 1,200 ms grace window)
        simTimeMs += 125L
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 125L
        aggregator.onTargetsUpdated(emptyList())
        assertEquals("Dropout within grace window must not count prematurely", 0, aggregator.getVehicleCount())

        // Vehicle 1 reappears at 5 m and then exits cleanly
        simTimeMs += 125L
        aggregator.onTargetsUpdated(listOf(RadarTarget(1, 5f, 10f, ThreatLevel.APPROACHING)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(emptyList())
        assertEquals("Vehicle has not yet exceeded grace window", 0, aggregator.getVehicleCount())

        // Advance past 1,200 ms disappearance grace window -> counted strictly ONCE
        simTimeMs += 1_250L
        val postPass = aggregator.sampleAndResetWindow()
        assertEquals(1, aggregator.getVehicleCount())
        assertEquals("Confirmed pass speed must be latched for 1,000 ms", 10.0, postPass.approachSpeedMps, 0.01)

        // Vehicle 2 approaches to 14 m (> 10 m final-range ceiling) and turns off -> NOT counted
        simTimeMs += 2_000L
        for (r in floatArrayOf(60f, 35f, 14f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(2, r, 6f, ThreatLevel.APPROACHING)))
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_300L
        aggregator.sampleAndResetWindow()
        assertEquals("Vehicle disappearing at 14 m (> 10 m) must not count", 1, aggregator.getVehicleCount())

        // Vehicle 3 approaches closely (8 m -> 6 m -> 4 m, net 4 m < 6 m) -> NOT counted
        for (r in floatArrayOf(8f, 6f, 4f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(3, r, 4f, ThreatLevel.APPROACHING)))
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_300L
        aggregator.sampleAndResetWindow()
        assertEquals("Track with < 6 m net range closure must not count", 1, aggregator.getVehicleCount())
    }

    @Test
    @Tst("TST-CON-030.4")
    fun testTurnOffRoundaboutSlowFollowerAndTrackedNoneTransition_rejectedWhileCloseAndStraightPassCounted() {
        // (a) Car following 14 m -> 7.5 m while rider turns 90 deg -> suppressed by turn guard
        simTurn = RiderTurnSnapshot(absHeadingDeltaRad = Math.toRadians(35.0), absSustainedYawRateRadPs = 0.45)
        for (r in floatArrayOf(20f, 14f, 10f, 7.5f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(10, r, 5f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.5f)))
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList())
        // Rider straightens out during grace window, but turn snapshot captured at exit must still suppress!
        simTurn = RiderTurnSnapshot()
        simTimeMs += 1_300L
        aggregator.sampleAndResetWindow()
        assertEquals("Turn-off follower exiting at 7.5 m during 35 deg turn must be suppressed", 0, aggregator.getVehicleCount())

        // (b) Slow roundabout followers (< 1.5 m/s) -> rejected
        for (r in floatArrayOf(15f, 12f, 8f, 4f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(11, r, 1.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.2f)))
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_300L
        aggregator.sampleAndResetWindow()
        assertEquals("Slow < 1.5 m/s follower must not increment vehicle count", 0, aggregator.getVehicleCount())

        // (c) Gate 3 Safeguard #1: Already-tracked approaching car slows to matching speed (ThreatLevel.NONE) in roundabout -> NOT counted
        for (r in floatArrayOf(25f, 16f, 9f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(12, r, 6.0f, ThreatLevel.APPROACHING)))
            simTimeMs += 125L
        }
        // Car matches rider speed (speedY == 0 -> ThreatLevel.NONE) for 3 frames then exits
        for (r in floatArrayOf(9f, 9f, 9.2f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(12, r, 0.0f, ThreatLevel.NONE)))
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_300L
        aggregator.sampleAndResetWindow()
        assertEquals("Tracked car slowing to ThreatLevel.NONE (0 m/s) before exit must not count", 0, aggregator.getVehicleCount())

        // (d) Stationary / receding clutter (brand-new ThreatLevel.NONE within 18 m) -> NOT counted
        for (r in floatArrayOf(15f, 10f, 5f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(13, r, 0.0f, ThreatLevel.NONE)))
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_300L
        aggregator.sampleAndResetWindow()
        assertEquals("Stationary/receding clutter must never increment vehicle count", 0, aggregator.getVehicleCount())

        // (e) Straight-road genuine overtake exiting at 7.5 m -> COUNTED
        simTurn = RiderTurnSnapshot()
        for (r in floatArrayOf(30f, 20f, 12f, 7.5f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(14, r, 8.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.4f)))
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_300L
        aggregator.sampleAndResetWindow()
        assertEquals("Genuine straight-road overtake exiting at 7.5 m must count", 1, aggregator.getVehicleCount())

        // (f) Genuine close overtake (<= 5.5 m) during a turn -> COUNTED
        simTurn = RiderTurnSnapshot(absHeadingDeltaRad = Math.toRadians(35.0), absSustainedYawRateRadPs = 0.45)
        for (r in floatArrayOf(25f, 15f, 8f, 3.0f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(15, r, 9.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.6f)))
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_300L
        aggregator.sampleAndResetWindow()
        assertEquals("Genuine close <= 5.5 m overtake during a curve must still count", 2, aggregator.getVehicleCount())
    }

    @Test
    @Tst("TST-CON-030.4")
    fun testSpeedSpikeFiltering_rejectsUncorroborated1FrameAndKinematicallyInconsistentGlitches() {
        // 1. Standalone 1-frame 40.5 m/s ghost track -> rejected (0.0 m/s)
        aggregator.onTargetsUpdated(listOf(RadarTarget(99, 50f, 40.5f, ThreatLevel.FAST_APPROACHING)))
        assertEquals(0.0, aggregator.sampleAndResetWindow().approachSpeedMps, 0.001)
        simTimeMs += 1_500L
        aggregator.onTargetsUpdated(emptyList())

        // 2. Normal 10 m/s car with isolated 1-frame 40.5 m/s Doppler spike -> remains 10.0 m/s
        val ranges = floatArrayOf(50f, 48.75f, 47.5f, 46.25f, 45.0f, 43.75f, 42.5f)
        val speeds = floatArrayOf(10f, 10f, 40.5f, 10f, 10f, 40.5f, 40.5f) // last two also fail kinematic baseline (~10 m/s)
        for (i in ranges.indices) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(20, ranges[i], speeds[i], ThreatLevel.APPROACHING)))
            simTimeMs += 125L
        }
        val snap = aggregator.sampleAndResetWindow()
        assertEquals("Isolated & kinematically inconsistent 40.5 m/s glitches must not poison speed", 10.0, snap.approachSpeedMps, 0.5)
    }

    @Test
    @Tst("TST-CON-030.4")
    fun testPassingDistanceAndLargeVehicleCount_boundedClearanceAndClosestRangeLatch() {
        // 1. Stray target at 7.0 m lateral offset (> 4.0 m cap) must be ignored in both window and post-pass latch
        for (r in floatArrayOf(30f, 15f, 5f)) {
            aggregator.onTargetsUpdated(
                listOf(RadarTarget(1, r, 10f, ThreatLevel.APPROACHING, lateralOffsetMeters = 7.0f, vehicleSizeCategory = VehicleSizeCategory.CAR))
            )
            simTimeMs += 125L
        }
        assertNull("Stray 7.0 m lateral offset must be ignored", aggregator.sampleAndResetWindow().passingDistanceMeters)
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_300L
        assertNull(aggregator.sampleAndResetWindow().passingDistanceMeters)
        assertEquals(1, aggregator.getVehicleCount())

        // 2. Large truck pulling out from 0.0 m behind at 8 m to -1.4 m at 5 m exit -> latches 1.4 m (not 0.0 m!) & increments large count
        simTimeMs += 1_500L
        aggregator.onTargetsUpdated(
            listOf(RadarTarget(2, 40f, 15f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = 0.0f, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS))
        )
        simTimeMs += 125L
        aggregator.onTargetsUpdated(
            listOf(RadarTarget(2, 8.0f, 15f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = 0.0f, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS))
        )
        simTimeMs += 125L
        aggregator.onTargetsUpdated(
            listOf(RadarTarget(2, 5.0f, 15f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -1.4f, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS))
        )
        val tickTruck = aggregator.sampleAndResetWindow()
        assertNull("In-progress track must NOT emit passing clearance before qualified pass completion", tickTruck.passingDistanceMeters)

        simTimeMs += 125L
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_200L
        val postTruck = aggregator.sampleAndResetWindow()
        assertEquals(2, aggregator.getVehicleCount())
        assertEquals(1, aggregator.getLargeVehicleCount())
        assertEquals(1.4, postTruck.passingDistanceMeters!!, 0.001)

        // Latch decays strictly after 1,000 ms window (REQ-CON-032.22)
        simTimeMs += 500L
        assertEquals(1.4, aggregator.sampleAndResetWindow().passingDistanceMeters!!, 0.001)
        simTimeMs += 501L
        assertNull("Latched passing distance must decay strictly after 1,000 ms", aggregator.sampleAndResetWindow().passingDistanceMeters)
    }

    @Test
    @Tst("TST-CON-030.4")
    fun testPassingDistance_deferredUntilQualifiedPass_guardsLatePulloutTurnSuppressedAndConvoy() {
        // (a) Late-pullout car sampled on 1-Hz tick at 8.0 m / 0.0 m before pulling out to -1.6 m at 5.0 m
        aggregator.onTargetsUpdated(listOf(RadarTarget(30, 30.0f, 10.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(listOf(RadarTarget(30, 8.0f, 10.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f)))
        assertNull("Late-pullout car at 8.0 m / 0.0 m must not emit premature 0.0 m clearance", aggregator.sampleAndResetWindow().passingDistanceMeters)

        simTimeMs += 125L
        aggregator.onTargetsUpdated(listOf(RadarTarget(30, 5.0f, 10.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.6f)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        val snapLatePullout = aggregator.sampleAndResetWindow()
        assertEquals(1, aggregator.getVehicleCount())
        assertEquals("Qualified late-pullout pass must latch final 1.6 m clearance (not 0.0 m)", 1.6, snapLatePullout.passingDistanceMeters!!, 0.001)

        // Wait for latch decay before scenario (b)
        simTimeMs += 1_100L
        assertNull(aggregator.sampleAndResetWindow().passingDistanceMeters)

        // (b) Turn-suppressed follower at 7.5 m / 0.0 m must never emit clearance during approach or after suppression
        simTurn = RiderTurnSnapshot(absHeadingDeltaRad = Math.toRadians(35.0), absSustainedYawRateRadPs = 0.45)
        for (r in floatArrayOf(20.0f, 12.0f, 7.5f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(31, r, 6.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f)))
            assertNull("Turn-suppressed follower must not emit premature clearance while approaching", aggregator.sampleAndResetWindow().passingDistanceMeters)
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        assertNull("Turn-suppressed follower must not emit clearance after grace expiry", aggregator.sampleAndResetWindow().passingDistanceMeters)
        assertEquals("Turn-suppressed follower must not increment vehicle count", 1, aggregator.getVehicleCount())

        // (c) 2-car convoy: Car 1 completes pass with 1.8 m latched clearance while Car 2 is directly behind at 7.5 m / 0.0 m
        simTurn = RiderTurnSnapshot()
        simTimeMs += 1_100L
        aggregator.onTargetsUpdated(listOf(RadarTarget(40, 30.0f, 10.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(listOf(RadarTarget(40, 14.0f, 10.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -0.8f)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(listOf(RadarTarget(40, 4.0f, 10.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.8f)))
        simTimeMs += 125L
        // Car 1 exits while Car 2 approaches in the lane behind
        aggregator.onTargetsUpdated(listOf(RadarTarget(41, 25.0f, 9.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f)))
        simTimeMs += 600L
        aggregator.onTargetsUpdated(listOf(RadarTarget(41, 14.0f, 9.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f)))
        simTimeMs += 650L
        // Car 1's 1,200 ms grace expires now while Car 2 is directly behind at 7.5 m / 0.0 m
        aggregator.onTargetsUpdated(listOf(RadarTarget(41, 7.5f, 9.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f)))
        val snapConvoy = aggregator.sampleAndResetWindow()
        assertEquals(2, aggregator.getVehicleCount())
        assertEquals("Car 2 in-progress at 7.5 m / 0.0 m must NOT override Car 1's 1.8 m latched clearance", 1.8, snapConvoy.passingDistanceMeters!!, 0.001)

        // Car 2 then pulls out to -1.5 m at 3.5 m and completes its pass
        simTimeMs += 125L
        aggregator.onTargetsUpdated(listOf(RadarTarget(41, 3.5f, 9.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.5f)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        val snapCar2 = aggregator.sampleAndResetWindow()
        assertEquals(3, aggregator.getVehicleCount())
        assertEquals("Car 2 qualified pass must latch 1.5 m clearance", 1.5, snapCar2.passingDistanceMeters!!, 0.001)
    }
}
