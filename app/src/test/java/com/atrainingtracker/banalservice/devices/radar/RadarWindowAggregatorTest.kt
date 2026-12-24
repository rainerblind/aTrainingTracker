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

        // One-shot consume-once semantics: once emitted, subsequent 1 Hz ticks must not repeat the pass (REQ-CON-032.22)
        simTimeMs += 500L
        val afterConsume = aggregator.sampleAndResetWindow()
        assertNull("Consumed passing distance must NOT re-emit on subsequent sample", afterConsume.passingDistanceMeters)
        assertEquals("Consumed pass approach speed must NOT re-emit on subsequent sample", 0.0, afterConsume.approachSpeedMps, 0.001)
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

    @Test
    @Tst("TST-CON-030.4")
    fun testPostPassNegativeRangeNoneTail_preservesClosingSpeedAndCountsAuthenticOvertakes() {
        // 1. Real 2026-12-17 tid=169: approaches 39.2 -> 0.3 m (lat=3.6 m, spd=2.0..8.5 m/s),
        //    followed by 12 post-pass ThreatLevel.NONE tail frames (0.0 -> -4.6 m at 3.0 m/s)
        val tid169Approach = listOf(
            Triple(39.2f, 8.5f, 21.1f),
            Triple(14.9f, 3.0f, 8.7f),
            Triple(4.3f, 2.0f, 2.8f),
            Triple(1.2f, 2.0f, 3.5f),
            Triple(0.8f, 2.0f, 3.5f),
            Triple(0.6f, 2.0f, 3.6f),
            Triple(0.3f, 2.0f, 3.6f)
        )
        for ((r, s, lat) in tid169Approach) {
            aggregator.onTargetsUpdated(
                listOf(
                    RadarTarget(
                        169, r, s, ThreatLevel.APPROACHING,
                        lateralOffsetMeters = lat, vehicleWidthMeters = 1.75f,
                        vehicleLengthMeters = 4.0f, vehicleSizeCategory = VehicleSizeCategory.CAR
                    )
                )
            )
            simTimeMs += 125L
        }
        val tid169NoneTail = floatArrayOf(0.0f, -0.5f, -0.9f, -1.2f, -1.6f, -2.1f, -2.4f, -2.7f, -3.2f, -3.7f, -4.1f, -4.6f)
        for (r in tid169NoneTail) {
            val tailLat = if (r == 0.0f) 3.8f else 2.2f
            aggregator.onTargetsUpdated(
                listOf(
                    RadarTarget(
                        169, r, 3.0f, ThreatLevel.NONE,
                        lateralOffsetMeters = tailLat, vehicleWidthMeters = 1.75f,
                        vehicleLengthMeters = 4.0f, vehicleSizeCategory = VehicleSizeCategory.CAR
                    )
                )
            )
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        val snap169 = aggregator.sampleAndResetWindow()
        assertEquals("tid=169 with 12 post-pass <= 0 m NONE frames must count once", 1, aggregator.getVehicleCount())
        assertEquals(
            "tid=169 must latch its 0.0 m passing-plane clearance (3.8 m) and ignore negative-tail offsets (2.2 m)",
            3.8,
            snap169.passingDistanceMeters!!,
            0.01
        )

        // 2. Real 2026-12-16 tid=250, 251, 10 passing cars with 3-4 post-pass NONE tail frames -> all 3 counted
        val ride1216Cars = listOf(
            Triple(250, floatArrayOf(52.2f, 25.0f, 10.0f, 4.0f, 0.3f) to floatArrayOf(-1.1f, -1.9f, -2.8f), -2.1f to 6.0f),
            Triple(251, floatArrayOf(45.0f, 20.0f, 8.0f, 0.6f) to floatArrayOf(0.0f, -0.6f, -1.8f, -3.0f), -3.1f to 6.5f),
            Triple(10, floatArrayOf(50.0f, 22.0f, 7.0f, 0.5f) to floatArrayOf(-0.3f, -1.2f, -2.1f, -3.0f), -3.4f to 8.0f)
        )
        var expectedCount = 1
        for ((id, rangesPair, latSpd) in ride1216Cars) {
            simTimeMs += 1_500L
            val (approachRanges, tailRanges) = rangesPair
            val (lat, spd) = latSpd
            for (r in approachRanges) {
                aggregator.onTargetsUpdated(
                    listOf(RadarTarget(id, r, spd, ThreatLevel.APPROACHING, lateralOffsetMeters = lat, vehicleSizeCategory = VehicleSizeCategory.CAR))
                )
                simTimeMs += 125L
            }
            for (r in tailRanges) {
                aggregator.onTargetsUpdated(
                    listOf(RadarTarget(id, r, spd + 2.0f, ThreatLevel.NONE, lateralOffsetMeters = lat, vehicleSizeCategory = VehicleSizeCategory.CAR))
                )
                simTimeMs += 125L
            }
            aggregator.onTargetsUpdated(emptyList())
            simTimeMs += 1_250L
            val snap = aggregator.sampleAndResetWindow()
            expectedCount++
            assertEquals("2026-12-16 car tid=$id must be counted despite post-pass NONE tail", expectedCount, aggregator.getVehicleCount())
            assertEquals(kotlin.math.abs(lat.toDouble()), snap.passingDistanceMeters!!, 0.01)
        }

        // 3. Positive-range ThreatLevel.NONE follower (like tid=233 / roundabout matcher) & NaN range must still decay to 0 and reject
        simTimeMs += 1_500L
        for (r in floatArrayOf(25.0f, 15.0f, 7.8f, 7.3f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(233, r, 4.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -0.5f)))
            simTimeMs += 125L
        }
        for (r in floatArrayOf(7.3f, 7.2f, 8.0f, Float.NaN)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(233, r, 0.0f, ThreatLevel.NONE, lateralOffsetMeters = -0.5f)))
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        aggregator.sampleAndResetWindow()
        assertEquals("Positive-range NONE follower must still be rejected", expectedCount, aggregator.getVehicleCount())
    }

    @Test
    @Tst("TST-CON-030.4")
    fun testMaskedZeroLateralOffset_neverCorruptsPassingDistanceOrOverwritesPriorClearance() {
        // (a) Real tid=62 sequence: -23.6..-7.9 m down to 16.0 m, then masked 0x00 -> 0.0 m at 12.2, 8.5, 1.8, -2.6 m
        val tid62Frames = listOf(
            74.9f to -23.6f, 50.1f to -16.8f, 25.7f to -9.0f, 16.0f to -7.9f,
            12.2f to 0.0f, 8.5f to 0.0f, 1.8f to 0.0f
        )
        for ((r, lat) in tid62Frames) {
            aggregator.onTargetsUpdated(
                listOf(
                    RadarTarget(
                        62, r, 37.0f, ThreatLevel.FAST_APPROACHING,
                        lateralOffsetMeters = lat, vehicleWidthMeters = 1.75f,
                        vehicleLengthMeters = 4.0f, vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT
                    )
                )
            )
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(
            listOf(RadarTarget(62, -2.6f, 37.0f, ThreatLevel.NONE, lateralOffsetMeters = 0.0f))
        )
        simTimeMs += 125L
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        val snap62 = aggregator.sampleAndResetWindow()
        assertEquals(1, aggregator.getVehicleCount())
        assertNull("Masked 0.0 m close-range lateral offset must NEVER latch RADAR_PASSING_DISTANCE_m = 0.0 m", snap62.passingDistanceMeters)

        // (b) Real car captures valid 1.6 m at 4.5 m, then radar masks lateral to 0.0 m at 1.8 m -> preserves 1.6 m
        simTimeMs += 1_500L
        aggregator.onTargetsUpdated(listOf(RadarTarget(70, 30.0f, 10.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.2f)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(listOf(RadarTarget(70, 4.5f, 10.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.6f)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(listOf(RadarTarget(70, 1.8f, 10.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        val snapPreserved = aggregator.sampleAndResetWindow()
        assertEquals(2, aggregator.getVehicleCount())
        assertEquals("Masked 0.0 m at 1.8 m must preserve prior valid 1.6 m clearance", 1.6, snapPreserved.passingDistanceMeters!!, 0.001)

        // (c) Gate 3 Guardrail #3: Authentic narrow close passes (0.3 m & 0.5 m) strictly > 0.0 m remain accepted
        for ((id, narrowLat) in listOf(71 to -0.3f, 72 to 0.5f)) {
            simTimeMs += 1_500L
            for (r in floatArrayOf(25.0f, 12.0f, 4.0f)) {
                aggregator.onTargetsUpdated(
                    listOf(RadarTarget(id, r, 9.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = narrowLat))
                )
                simTimeMs += 125L
            }
            aggregator.onTargetsUpdated(emptyList())
            simTimeMs += 1_250L
            val snapNarrow = aggregator.sampleAndResetWindow()
            assertEquals(
                "Valid narrow close pass ${kotlin.math.abs(narrowLat)} m must be latched",
                kotlin.math.abs(narrowLat.toDouble()),
                snapNarrow.passingDistanceMeters!!,
                0.001
            )
        }
    }

    @Test
    @Tst("TST-CON-030.4")
    fun testLargeVehicleClassification_rejectsTransientFarZeroDimTruckAndCountsConfirmedTrucks() {
        // (a) Real tid=62 pattern: 4 far TRUCK_OR_BUS (w=0, l=0) -> 10 closer UNKNOWN_OR_LIGHT with car dims (w=1.75, l=4.0) -> 0 large
        for (r in floatArrayOf(74.9f, 70.7f, 65.1f, 63.1f)) {
            aggregator.onTargetsUpdated(
                listOf(
                    RadarTarget(
                        62, r, 38.5f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -22.0f,
                        vehicleWidthMeters = 0.0f, vehicleLengthMeters = 0.0f,
                        vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                    )
                )
            )
            simTimeMs += 125L
        }
        for (r in floatArrayOf(59.4f, 50.1f, 44.5f, 35.2f, 21.2f, 8.5f, 1.8f)) {
            val w = if (r <= 44.5f) 1.75f else 0.0f
            val l = if (r <= 44.5f) 4.0f else 0.0f
            aggregator.onTargetsUpdated(
                listOf(
                    RadarTarget(
                        62, r, 37.0f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -10.0f,
                        vehicleWidthMeters = w, vehicleLengthMeters = l,
                        vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT
                    )
                )
            )
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        aggregator.sampleAndResetWindow()
        assertEquals(1, aggregator.getVehicleCount())
        assertEquals("Transient far zero-dim TRUCK_OR_BUS resolving to car dims must NOT increment largeVehicleCount", 0, aggregator.getLargeVehicleCount())

        // (b) Transient far TRUCK_OR_BUS (w=0, l=0) resolving to dim-less CAR / UNKNOWN_OR_LIGHT -> 0 large (incl. Frame-1 single-count parity)
        simTimeMs += 1_500L
        aggregator.onTargetsUpdated(
            listOf(RadarTarget(80, 65.0f, 12.0f, ThreatLevel.APPROACHING, vehicleWidthMeters = 0.0f, vehicleLengthMeters = 0.0f, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS))
        )
        simTimeMs += 125L
        aggregator.onTargetsUpdated(
            listOf(RadarTarget(80, 30.0f, 12.0f, ThreatLevel.APPROACHING, vehicleWidthMeters = 0.0f, vehicleLengthMeters = 0.0f, vehicleSizeCategory = VehicleSizeCategory.CAR))
        )
        simTimeMs += 125L
        aggregator.onTargetsUpdated(
            listOf(RadarTarget(80, 4.0f, 12.0f, ThreatLevel.APPROACHING, vehicleWidthMeters = 0.0f, vehicleLengthMeters = 0.0f, vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT))
        )
        simTimeMs += 125L
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        aggregator.sampleAndResetWindow()
        assertEquals(2, aggregator.getVehicleCount())
        assertEquals("Transient far TRUCK_OR_BUS resolving to non-large class must yield 0 large", 0, aggregator.getLargeVehicleCount())

        // (c) Gate 3 Guardrail #1: Per-field non-finite dimension sanitization (Infinity width + valid 4.0 m car length -> NOT large!)
        simTimeMs += 1_500L
        for (r in floatArrayOf(40.0f, 20.0f, 5.0f)) {
            aggregator.onTargetsUpdated(
                listOf(
                    RadarTarget(
                        81, r, 10.0f, ThreatLevel.APPROACHING,
                        vehicleWidthMeters = Float.POSITIVE_INFINITY, vehicleLengthMeters = 4.0f,
                        vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                    )
                )
            )
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        aggregator.sampleAndResetWindow()
        assertEquals("Infinity width with finite 4.0 m car length must NOT satisfy >= 2.25 m", 0, aggregator.getLargeVehicleCount())

        // (d) Authentic RearVue 820 bus/truck (far w=0, l=0 -> closer w=2.25 m, l=15.0 m + NaN width with 8.0 m length -> trailing zero-dim dropout) -> COUNTED
        simTimeMs += 1_500L
        aggregator.onTargetsUpdated(
            listOf(RadarTarget(82, 80.0f, 12.0f, ThreatLevel.APPROACHING, vehicleWidthMeters = 0.0f, vehicleLengthMeters = 0.0f, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS))
        )
        simTimeMs += 125L
        aggregator.onTargetsUpdated(
            listOf(RadarTarget(82, 45.0f, 12.0f, ThreatLevel.APPROACHING, vehicleWidthMeters = 2.25f, vehicleLengthMeters = 15.0f, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS))
        )
        simTimeMs += 125L
        aggregator.onTargetsUpdated(
            listOf(RadarTarget(82, 20.0f, 12.0f, ThreatLevel.APPROACHING, vehicleWidthMeters = Float.NaN, vehicleLengthMeters = 8.0f, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS))
        )
        simTimeMs += 125L
        aggregator.onTargetsUpdated(
            listOf(RadarTarget(82, 4.0f, 12.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.0f, vehicleWidthMeters = 0.0f, vehicleLengthMeters = 0.0f, vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT))
        )
        simTimeMs += 125L
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        aggregator.sampleAndResetWindow()
        assertEquals("Confirmed >= 6.0 m / >= 2.25 m truck with trailing zero-dim frame must increment largeVehicleCount", 1, aggregator.getLargeVehicleCount())

        // (e) Dim-less V1/ANT+/synthetic TRUCK_OR_BUS (width=null, length=null) -> still COUNTED
        simTimeMs += 1_500L
        for (r in floatArrayOf(35.0f, 15.0f, 4.0f)) {
            aggregator.onTargetsUpdated(
                listOf(RadarTarget(83, r, 11.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.8f, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS))
            )
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        aggregator.sampleAndResetWindow()
        assertEquals("Dim-less TRUCK_OR_BUS must continue incrementing largeVehicleCount", 2, aggregator.getLargeVehicleCount())
    }

    @Test
    @Tst("TST-CON-030.4")
    fun testPauseGating_suppressesCountsAndClearanceWhilePausedAndPurgesOnResume() {
        // (a) Track starts & finishes while paused (like bakery id=150 + large truck): live metrics work, pass counters stay 0
        aggregator.setPaused(true)
        assertTrue(aggregator.isPaused())
        aggregator.setPaused(true) // idempotent no-op
        for (r in floatArrayOf(6.5f, 3.2f, 1.1f, 0.2f)) {
            aggregator.onTargetsUpdated(
                listOf(
                    RadarTarget(
                        150, r, 3.5f, ThreatLevel.APPROACHING, lateralOffsetMeters = 3.8f,
                        vehicleWidthMeters = 2.25f, vehicleLengthMeters = 15.0f,
                        vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                    )
                )
            )
            simTimeMs += 125L
        }
        val liveWhilePaused = aggregator.sampleAndResetWindow()
        assertEquals("Live threatCount must stay active while paused", 1, liveWhilePaused.threatCount)
        assertEquals(0.2, liveWhilePaused.closestDistanceMeters!!, 0.01)
        assertEquals(3.5, liveWhilePaused.approachSpeedMps, 0.1)
        assertNull("Passing clearance must not latch while paused", liveWhilePaused.passingDistanceMeters)

        aggregator.onTargetsUpdated(listOf(RadarTarget(150, -0.2f, 3.5f, ThreatLevel.NONE, lateralOffsetMeters = 4.7f)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        val afterPausedPass = aggregator.sampleAndResetWindow()
        assertEquals("Paused pass must NOT increment vehicleCount", 0, aggregator.getVehicleCount())
        assertEquals("Paused pass must NOT increment largeVehicleCount", 0, aggregator.getLargeVehicleCount())
        assertNull("Paused pass must NOT latch passingDistanceMeters", afterPausedPass.passingDistanceMeters)

        // (b) Track passes while paused, then resume fires 500 ms later (< 1,200 ms grace) -> purged on resume, never leaks
        for (r in floatArrayOf(25.0f, 12.0f, 3.0f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(151, r, 8.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.0f)))
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 500L
        aggregator.setPaused(false) // true -> false purges activeTargetInfo
        assertFalse(aggregator.isPaused())
        simTimeMs += 1_000L
        val afterResume = aggregator.sampleAndResetWindow()
        assertEquals("Paused track still in grace window must NOT leak after resume", 0, aggregator.getVehicleCount())
        assertNull(afterResume.passingDistanceMeters)

        // (c) Track active before pause completes while paused -> suppressed; stale pre-pause latch cleared on pause entry
        for (r in floatArrayOf(30.0f, 14.0f, 4.0f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(152, r, 9.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.7f)))
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        assertEquals(1.7, aggregator.sampleAndResetWindow().passingDistanceMeters!!, 0.01)
        assertEquals(1, aggregator.getVehicleCount())

        // Start car 153 while unpaused, then enter pause before it finishes
        aggregator.onTargetsUpdated(listOf(RadarTarget(153, 30.0f, 9.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.5f)))
        simTimeMs += 125L
        aggregator.setPaused(true)
        assertNull("Entering pause must clear any stale passing-distance latch", aggregator.sampleAndResetWindow().passingDistanceMeters)
        for (r in floatArrayOf(15.0f, 3.0f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(153, r, 9.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.5f)))
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        assertEquals("Track completing while paused must NOT count", 1, aggregator.getVehicleCount())

        // (d) Distant car seen at 100 m while paused, rider resumes at 60 m, car genuinely overtakes -> COUNTED!
        aggregator.onTargetsUpdated(listOf(RadarTarget(154, 100.0f, 10.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.2f)))
        simTimeMs += 125L
        aggregator.setPaused(false)
        for (r in floatArrayOf(60.0f, 25.0f, 5.0f, 0.5f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(154, r, 10.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.2f)))
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(listOf(RadarTarget(154, -1.5f, 10.0f, ThreatLevel.NONE, lateralOffsetMeters = -2.2f)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        val snapResumedOvertake = aggregator.sampleAndResetWindow()
        assertEquals("Car overtaking after resume must count", 2, aggregator.getVehicleCount())
        assertEquals(2.2, snapResumedOvertake.passingDistanceMeters!!, 0.01)

        // (e) Rule 1.8 resetSession resets pause state back to false
        aggregator.setPaused(true)
        aggregator.resetSession()
        assertFalse("resetSession() must reset isPaused() to false (Rule 1.8 parity)", aggregator.isPaused())
    }

    @Test
    @Tst("TST-CON-030.4")
    fun testRide20261216_full15TrackReplayWithAutoPauseAndTurnState_countsExactlyThreeOvertakes() {
        fun hex(s: String): ByteArray = ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        // Verbatim RearVue 820 BLE V2 frames covering ALL 15 target IDs from 2026-12-16_060629.radar_raw.csv.gz:
        // Active pre-bakery: tid=250 (00 xx continuation + <=0 m NONE tail), tid=251 (<=0 m NONE tail),
        //   tid=10 (<=0 m NONE tail), tid=62 (>180 m), tid=72 (169->122.9 m)
        // Auto-pause bakery (06:09:50..06:13:03): tid=142, tid=227, tid=104, tid=150 (6.5->-0.2 m, lat=3.8..4.7 m)
        // Post-bakery turn + straight: tid=90 (20.6->3.5 m, lat=-26.8 m during turn), tid=92 (32.7->20.0 m),
        //   tid=102 (17.0->12.2->28.4 m receding follower), tid=135, tid=140, tid=146
        data class ReplayStep(val tMs: Long, val paused: Boolean, val turning: Boolean, val hex: String)
        val steps = listOf(
            // 1-3: tid=250 + tid=251 + tid=10 (3-target overlap with 20-byte 0x00 continuation frames!)
            ReplayStep(97_041L, false, false, "0280FA108350100000FE80"),
            ReplayStep(97_877L, false, false, "0204FA1AF84F101007FA80FB1A3E80180000FF80"),
            ReplayStep(103_880L, false, false, "0200FA1AED270C1007FE80FB1AC4FF151007FD80"),
            ReplayStep(110_929L, false, false, "028CFA1AEB9F071007FC80FB1AE537121007FC80"),
            ReplayStep(115_282L, false, false, "00B4FA1AED67031007F880FB109CFF0D1007FA80"),
            ReplayStep(115_283L, false, false, "02B40A1AEDAF280000F380"),
            ReplayStep(116_697L, false, false, "0068FA1AE39F011007F580FB1AE9C70C1007FB80"),
            ReplayStep(117_300L, false, false, "00B8FA1ADF7F001007F380FB1AE9370C1007FB80"),
            ReplayStep(117_380L, false, false, "00C8FA1ADE4F001007F480FB1AE91F0C1007FB80"),
            ReplayStep(117_528L, false, false, "00D8FA1ADE1F001007F480FB1AEA0F0C1007FB80"),
            ReplayStep(117_666L, false, false, "00E8FA1ADDAFFF1007EF80FB1AEAE70B1007FB80"),
            ReplayStep(117_739L, false, false, "00F8FA1ADD6FFF1007EE80FB1AE9B70B1007FB80"),
            ReplayStep(117_969L, false, false, "000CFA1ADD27FF1007EE80FB1AE59F0B1007FB80"),
            ReplayStep(118_100L, false, false, "021CFB1AE0870B1007FA800A1A94E7231007F580"),
            ReplayStep(119_350L, false, false, "0224FB1AEC97061007F6800A1AD4D71C1007F580"), // tid=250 expires here -> vc=1, lat=3.4
            ReplayStep(125_323L, false, false, "02B8FB1AE157001007F3800A1ABFDF161007F580"),
            ReplayStep(125_408L, false, false, "02C8FB1AE137001007F3800A1ABDBF161007F580"),
            ReplayStep(125_557L, false, false, "02D8FB1AE107001007F3800A1AC08F161007F580"),
            ReplayStep(125_623L, false, false, "02E8FB1AE1D7FF1007F2800A1AC357161007F580"),
            ReplayStep(125_770L, false, false, "02F8FB1AE277FF1007F1800A1AC50F161007F480"),
            ReplayStep(125_991L, false, false, "020CFB1AE317FF1007F1800A1AC0DF151007F580"),
            ReplayStep(126_150L, false, false, "02A00A1AEA970F1007F480"),
            ReplayStep(127_400L, false, false, "02A00A1AEA970F1007F480"),                  // tid=251 expires here -> vc=2, lat=3.1
            // 4: tid=62 (>180 m out-of-range) interleaved with tid=10 pass-through
            ReplayStep(134_630L, false, false, "026C0A1AEE0F021007F0803E1A9607410000FA80"),
            ReplayStep(135_379L, false, false, "02CC0A1AEB97001007F1803E1A6AF73F0000F980"),
            ReplayStep(135_528L, false, false, "02DC0A1AEB2F001007F0803E1A5DBF3F0000F980"),
            ReplayStep(135_678L, false, false, "02EC0A1AEBEFFF1007EE803E1A539F3F0000F980"),
            ReplayStep(135_740L, false, false, "02FC0A1AEBA7FF1007ED803E1A4F7F3F0000F880"),
            ReplayStep(135_911L, false, false, "02000A1AEB5FFF1007EF803E1A526F3F0000F980"),
            ReplayStep(136_041L, false, false, "02100A1AEA17FF1007EF803E1A59473F0000F980"),
            ReplayStep(136_948L, false, false, "02803E1A61573E0000F980"),
            ReplayStep(138_200L, false, false, "02A43E1A7D0F3C1007F880"),                  // tid=10 expires here -> vc=3, lat=2.1
            ReplayStep(141_293L, false, false, "02B83E1A8807391007F880"),
            // 5: tid=72 (169->122.9 m, far non-passing)
            ReplayStep(142_795L, false, false, "027C481AFDD6340000F580"),
            ReplayStep(145_268L, false, false, "02B0481A5A77300000F480"),
            ReplayStep(150_157L, false, false, "022C481A4569261007F280"),
            ReplayStep(152_000L, false, false, "0200"),
            // 6-9: Bakery Auto-Pause window (06:09:50..06:13:03): tid=142, tid=227, tid=104, tid=150
            ReplayStep(218_617L, true, false, "02648E107BC0030000F280"),
            ReplayStep(220_200L, true, false, "02288E1051D0021007FA80"),
            ReplayStep(223_429L, true, false, "02CC8E1A13A0021007FF80"),
            ReplayStep(269_932L, true, false, "020CE31090C8040000F380"),
            ReplayStep(272_395L, true, false, "0240E31A2248031007FD80"),
            ReplayStep(277_198L, true, false, "0298E31052A80310070080"),
            ReplayStep(345_373L, true, false, "02C068106C40030000FC80"),
            ReplayStep(348_075L, true, false, "0218681057D0021007FD80"),
            ReplayStep(349_050L, true, false, "029868105A40021007FD80"),
            ReplayStep(376_196L, true, false, "0220961AFD0F020000F980"), // tid=150: 6.5 m
            ReplayStep(377_170L, true, false, "02A0961A04E0010804F880"), // 6.0 m
            ReplayStep(378_374L, true, false, "0234961A1900010804F980"), // 3.2 m
            ReplayStep(378_904L, true, false, "0284961A2658000804F980"), // 1.1 m, lat=3.8 m
            ReplayStep(379_122L, true, false, "02A4961A2B10000804F980"), // 0.2 m, lat=4.3 m
            ReplayStep(379_270L, true, false, "02B4961A2FF0FF0804F980"), // -0.2 m NONE
            ReplayStep(380_800L, true, false, "0200"),
            // 10-11: Post-bakery rider turn: tid=90 (20.6->3.5 m, lat=-26.8 m) + tid=92 (32.7->20.0 m)
            ReplayStep(451_047L, false, true, "02945A17FD77060000FE80"),
            ReplayStep(451_871L, false, true, "02085A10AA57050000F380"),
            ReplayStep(452_029L, false, true, "02185A1092A7051007F2805C1A37380A0000F580"),
            ReplayStep(452_779L, false, true, "02785A104B9F031007EE805C1A16D8070000F780"),
            ReplayStep(453_529L, false, true, "02D85A100077011007EE805C1AEE5F071007F780"),
            ReplayStep(453_675L, false, true, "02E85A10F41E011007EE805C1AE737071007F780"), // tid=90 exact 3.5 m, lat=-26.8 m
            ReplayStep(454_274L, false, true, "023C5C1AC347061007F780"),
            ReplayStep(455_600L, false, false, "0200"),
            // 12-15: tid=102 (receding follower), tid=135, tid=140, tid=146 (far non-passing)
            ReplayStep(456_522L, false, false, "025066173550050000FC80"),
            ReplayStep(469_496L, false, false, "02D86617DF370710070280"),
            ReplayStep(477_674L, false, false, "02E86617DC370710070080871A71DF280000FB80"), // tid=102 + tid=135
            ReplayStep(480_396L, false, false, "02406617E4570710070080871A00C0260000FB80"),
            ReplayStep(484_654L, false, false, "02686617E6FF07100701808C1AFA8F230000FB80"), // tid=102 + tid=140
            ReplayStep(489_519L, false, false, "02D06617DE1F09100700808C1A00281F1007F980"),
            ReplayStep(492_304L, false, false, "02386617D6170910070080921A4CAF190000F480"), // tid=102 + tid=146
            ReplayStep(495_675L, false, false, "02EC6617E2E70810070080921A538F151007F880"),
            ReplayStep(496_425L, false, false, "0240921A5187141007F880"),
            ReplayStep(498_000L, false, false, "0200")
        )

        val observedTrackIds = mutableSetOf<Int>()
        val recordedClearances = mutableListOf<Double>()
        var lastVc = 0
        var liveApproachingWhilePaused = 0

        for (step in steps) {
            simTimeMs = step.tMs
            simTurn = if (step.turning) {
                RiderTurnSnapshot(absHeadingDeltaRad = Math.toRadians(35.0), absSustainedYawRateRadPs = 0.50)
            } else {
                RiderTurnSnapshot()
            }
            aggregator.setPaused(step.paused)
            val targets = RadarV2PacketDecoder.parseV2ThreatPacket(hex(step.hex))!!
            targets.forEach { observedTrackIds.add(it.targetId) }
            if (step.paused && targets.any { it.threatLevel != ThreatLevel.NONE }) liveApproachingWhilePaused++
            aggregator.onTargetsUpdated(targets, simTimeMs)
            val snap = aggregator.sampleAndResetWindow(simTimeMs)
            if (snap.vehicleCount > lastVc) {
                lastVc = snap.vehicleCount
                snap.passingDistanceMeters?.let { recordedClearances.add(it) }
            }
        }
        simTimeMs += 2_000L
        aggregator.sampleAndResetWindow(simTimeMs)

        assertEquals("Replay fixture must cover all 15 unique target IDs from 2026-12-16_060629", 15, observedTrackIds.size)
        assertTrue("Live approaching frames must remain observable during auto-pause", liveApproachingWhilePaused > 0)
        assertEquals("Final vehicleCount must be strictly 3 (id=250, 251, 10)", 3, aggregator.getVehicleCount())
        assertEquals("Final largeVehicleCount must be 0", 0, aggregator.getLargeVehicleCount())
        assertEquals("Exactly 3 passing clearances must be latched", 3, recordedClearances.size)
        assertEquals(3.4, recordedClearances[0], 0.1)
        assertEquals(3.1, recordedClearances[1], 0.1)
        assertEquals(2.1, recordedClearances[2], 0.1)
    }

    @Test
    @Tst("TST-CON-030.4")
    fun testSpeedMatchedTrailing_tid158AndTid165_noClosestDistanceJump() {
        fun hex(s: String): ByteArray = ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        // Verbatim 2026-12-18_060947 frames: tid=158 speed-matched at 9.0-9.7 m (0.0 m/s) while tid=165 approaches at 74.1-68.2 m (1.5-2.5 m/s)
        val frames = listOf(
            Pair(0L, "02C49E1AED07031007FF80A51AF72F171007FD80"),
            Pair(183L, "02D49E1AEC07031007FF80A51AF11F171007FD80"),
            Pair(351L, "02E49E1AEC07031007FF80A51AEE07171007FD80"),
            Pair(720L, "02189E1AEEFF0210070080A51AEDD7161007FD80"),
            Pair(1001L, "02489E1AF1070310070080A51AEBA7161007FD80"),
            Pair(1264L, "02689E1AF3070310070080A51AF84F161007FC80"),
            Pair(1530L, "02889E1AF40F0310070080A51A0220161007FC80"),
            Pair(1793L, "02A89E1AF60F0310070080A51A14F8151007FC80"),
            Pair(1982L, "02B89E1AF6D70210070080A51A1FE8151007FC80"),
            Pair(2163L, "02D89E1AF4D70210070080A51A2CC8151007FB80"),
            Pair(2429L, "02F89E1AF4DF0210070080A51A23A0151007FC80"),
            Pair(2791L, "022C9E1AF0E7021007FF80A51A1950151007FC80")
        )
        for ((idx, step) in frames.withIndex()) {
            simTimeMs = 1_000L + step.first
            val targets = RadarV2PacketDecoder.parseV2ThreatPacket(hex(step.second))!!
            aggregator.onTargetsUpdated(targets, simTimeMs)
            val snap = aggregator.sampleAndResetWindow(simTimeMs)
            assertEquals("Both tid=158 and tid=165 must be counted in RADAR_THREAT_COUNT", 2, snap.threatCount)
            assertTrue(
                "RADAR_CLOSEST_DISTANCE_m must stay locked on tid=158 (9.0-9.7 m), not jump to 70.3 m (got ${snap.closestDistanceMeters})",
                snap.closestDistanceMeters!! in 9.0..9.7
            )
            // Gate 3 Guardrail #2: once tid=165's closing speed is confirmed (>= 2 frames), RADAR_APPROACH_SPEED_mps
            // must preserve tid=165's closing speed (> 0 m/s) while closest distance stays locked on tid=158
            if (idx >= 2) {
                assertTrue(
                    "RADAR_APPROACH_SPEED_mps must preserve approaching tid=165 (>= 1.5 m/s) while tid=158 is 0.0 m/s (got ${snap.approachSpeedMps})",
                    snap.approachSpeedMps >= 1.5
                )
            }
        }
        assertEquals("Neither trailing car has passed yet", 0, aggregator.getVehicleCount())
    }

    @Test
    @Tst("TST-CON-030.4")
    fun testSpeedMatchedTrailingExpiry_tid203AndZurPostPattern_noFalsePassInflation() {
        // 1. tid=203 pattern: closes 47.5 -> 8.2 m, trails speed-matched (APPROACHING @ 0.0 m/s) for 6 s, then drops back and expires
        for (r in floatArrayOf(47.5f, 30.0f, 15.0f, 8.2f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(203, r, 3.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.4f)), simTimeMs)
            simTimeMs += 250L
        }
        for (r in floatArrayOf(8.5f, 8.8f, 9.0f, 9.2f, 8.6f, 9.1f, 9.4f, 9.5f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(203, r, 0.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.6f)), simTimeMs)
            val snap = aggregator.sampleAndResetWindow(simTimeMs)
            assertEquals("Single speed-matched trailing car must hold threatCount == 1", 1, snap.threatCount)
            assertTrue("Closest distance must remain ~8.2-9.5 m (got ${snap.closestDistanceMeters})", snap.closestDistanceMeters!! in 8.15..9.55)
            simTimeMs += 500L
        }
        aggregator.onTargetsUpdated(emptyList(), simTimeMs)
        simTimeMs += 1_300L
        val snap203 = aggregator.sampleAndResetWindow(simTimeMs)
        assertEquals("Speed-matched tid=203 expiring without passing must NOT increment RADAR_VEHICLE_COUNT", 0, aggregator.getVehicleCount())
        assertNull("Speed-matched tid=203 must NOT latch RADAR_PASSING_DISTANCE_m", snap203.passingDistanceMeters)

        // 2. Zur Post #3 pattern: tid=27 (8.9 -> 20.2 m) and tid=93 (15.9 -> 7.2 m) trailing closely at 0.0 m/s then expiring without passing
        simTimeMs += 2_000L
        for (r in floatArrayOf(15.9f, 11.5f, 8.5f, 7.2f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(93, r, 2.5f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.2f)), simTimeMs)
            simTimeMs += 250L
        }
        for (r in floatArrayOf(7.2f, 7.4f, 7.3f, 7.5f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(93, r, 0.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.2f)), simTimeMs)
            val snap = aggregator.sampleAndResetWindow(simTimeMs)
            assertEquals(1, snap.threatCount)
            assertTrue(snap.closestDistanceMeters!! in 7.15..7.55)
            simTimeMs += 500L
        }
        aggregator.onTargetsUpdated(emptyList(), simTimeMs)
        simTimeMs += 1_300L
        val snap93 = aggregator.sampleAndResetWindow(simTimeMs)
        assertEquals("Non-overtaking speed-matched tid=93 expiring at 7.5 m must NOT increment RADAR_VEHICLE_COUNT", 0, aggregator.getVehicleCount())
        assertNull("Non-overtaking tid=93 must NOT latch RADAR_PASSING_DISTANCE_m", snap93.passingDistanceMeters)

        simTimeMs += 2_000L
        for (r in floatArrayOf(8.9f, 12.0f, 16.5f, 20.2f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(27, r, 0.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.0f)), simTimeMs)
            val snap = aggregator.sampleAndResetWindow(simTimeMs)
            assertEquals(1, snap.threatCount)
            assertNotNull(snap.closestDistanceMeters)
            simTimeMs += 500L
        }
        aggregator.onTargetsUpdated(emptyList(), simTimeMs)
        simTimeMs += 1_300L
        aggregator.sampleAndResetWindow(simTimeMs)
        assertEquals("Non-overtaking speed-matched tid=27 (8.9 -> 20.2 m) must NOT increment RADAR_VEHICLE_COUNT", 0, aggregator.getVehicleCount())
    }

    @Test
    @Tst("TST-CON-030.4")
    fun testPassingDistanceAndPassSpeed_consumeOnceAcross990MsJitter_andExpireWhenUnsampledOver1000Ms() {
        // Criterion 1 (ATT-10719): pass completes at t = 1,000 ms (2.4 m, 6.5 m/s),
        // sampled at t = 1,050 ms -> emits 2.4 m once; sampled at t = 2,040 ms (990 ms later) -> null & 0.0 m/s
        val agg1 = RadarWindowAggregator(clock = { simTimeMs }, turnStateProvider = { RiderTurnSnapshot() })
        agg1.onTargetsUpdated(listOf(RadarTarget(198, 25.0f, 6.5f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.4f)), 100L)
        agg1.onTargetsUpdated(listOf(RadarTarget(198, 6.0f, 6.5f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.4f)), 250L)
        agg1.onTargetsUpdated(listOf(RadarTarget(198, 2.0f, 6.5f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.4f)), 400L)
        // Target ID 198 reused by a new approaching target at 40.0 m (> 25 m jump) at t = 1,000 ms -> finalizes pass immediately
        agg1.onTargetsUpdated(listOf(RadarTarget(198, 40.0f, 6.5f, ThreatLevel.APPROACHING)), 1_000L)
        assertEquals(1, agg1.getVehicleCount())

        val snap1 = agg1.sampleAndResetWindow(1_050L)
        assertEquals("First 1 Hz sample must emit passing clearance 2.4 m", 2.4, snap1.passingDistanceMeters!!, 0.001)
        assertEquals("First 1 Hz sample must emit latched pass speed 6.5 m/s", 6.5, snap1.approachSpeedMps, 0.001)

        val snap2 = agg1.sampleAndResetWindow(2_040L)
        assertNull("Second 1 Hz sample 990 ms later must emit null (no duplicate pass row)", snap2.passingDistanceMeters)
        assertEquals("Second 1 Hz sample 990 ms later must not repeat latched pass speed", 0.0, snap2.approachSpeedMps, 0.001)

        // Criterion 2 (ATT-10719): pass completes at t = 1,000 ms, unsampled until t = 2,500 ms (> 1,000 ms) -> expired
        val agg2 = RadarWindowAggregator(clock = { simTimeMs }, turnStateProvider = { RiderTurnSnapshot() })
        agg2.onTargetsUpdated(listOf(RadarTarget(198, 25.0f, 6.5f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.4f)), 100L)
        agg2.onTargetsUpdated(listOf(RadarTarget(198, 6.0f, 6.5f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.4f)), 250L)
        agg2.onTargetsUpdated(listOf(RadarTarget(198, 2.0f, 6.5f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.4f)), 400L)
        agg2.onTargetsUpdated(listOf(RadarTarget(198, 40.0f, 6.5f, ThreatLevel.APPROACHING)), 1_000L)
        assertEquals(1, agg2.getVehicleCount())

        val staleSnap = agg2.sampleAndResetWindow(2_500L)
        assertNull("Stale unsampled pass > 1,000 ms old must expire to null", staleSnap.passingDistanceMeters)
        assertEquals("Stale unsampled pass speed > 1,000 ms old must expire to 0.0", 0.0, staleSnap.approachSpeedMps, 0.001)
    }

    @Test
    @Tst("TST-CON-030.4")
    fun testPassingDistance_separateOneHzPassesAndSameWindowMinimum_handledCleanly() {
        // (a) Two passes in separate 1 Hz windows each emit once cleanly without bleeding into the next tick
        aggregator.onTargetsUpdated(listOf(RadarTarget(1, 30.0f, 8.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.4f)), 1_000L)
        aggregator.onTargetsUpdated(listOf(RadarTarget(1, 7.0f, 8.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.4f)), 1_125L)
        aggregator.onTargetsUpdated(listOf(RadarTarget(1, 3.0f, 8.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.4f)), 1_250L)
        aggregator.onTargetsUpdated(emptyList(), 1_375L)
        // Grace expires at 2,575 ms (pass 1 completes)
        val pass1Snap = aggregator.sampleAndResetWindow(2_600L)
        assertEquals(1, pass1Snap.vehicleCount)
        assertEquals(2.4, pass1Snap.passingDistanceMeters!!, 0.001)
        assertEquals(8.0, pass1Snap.approachSpeedMps, 0.001)
        // Next 1 Hz tick 990 ms later is clear
        assertNull(aggregator.sampleAndResetWindow(3_590L).passingDistanceMeters)

        // Second pass in next 1 Hz window
        aggregator.onTargetsUpdated(listOf(RadarTarget(2, 30.0f, 11.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.7f)), 4_000L)
        aggregator.onTargetsUpdated(listOf(RadarTarget(2, 7.0f, 11.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.7f)), 4_125L)
        aggregator.onTargetsUpdated(listOf(RadarTarget(2, 3.0f, 11.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.7f)), 4_250L)
        aggregator.onTargetsUpdated(emptyList(), 4_375L)
        val pass2Snap = aggregator.sampleAndResetWindow(5_600L)
        assertEquals(2, pass2Snap.vehicleCount)
        assertEquals(1.7, pass2Snap.passingDistanceMeters!!, 0.001)
        assertEquals(11.0, pass2Snap.approachSpeedMps, 0.001)
        assertNull(aggregator.sampleAndResetWindow(6_590L).passingDistanceMeters)

        // (b) Two passes completing inside the SAME unsampled 1 s window retain closest (min) passing distance
        aggregator.onTargetsUpdated(listOf(RadarTarget(3, 30.0f, 7.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.4f)), 7_000L)
        aggregator.onTargetsUpdated(listOf(RadarTarget(3, 6.0f, 7.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.4f)), 7_125L)
        aggregator.onTargetsUpdated(listOf(RadarTarget(3, 2.0f, 7.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.4f)), 7_250L)
        aggregator.onTargetsUpdated(listOf(RadarTarget(4, 30.0f, 12.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.6f)), 7_300L) // Car 3 absent at 7_300
        aggregator.onTargetsUpdated(listOf(RadarTarget(4, 6.0f, 12.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.6f)), 7_425L)
        aggregator.onTargetsUpdated(listOf(RadarTarget(4, 2.0f, 12.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.6f)), 7_550L)
        aggregator.onTargetsUpdated(emptyList(), 7_600L) // Car 4 absent at 7_600
        // Pass 3 finalizes at 8_500 ms; Pass 4 finalizes at 8_800 ms, both before sampling at 8_900 ms
        aggregator.onTargetsUpdated(emptyList(), 8_500L)
        aggregator.onTargetsUpdated(emptyList(), 8_800L)
        val dualSnap = aggregator.sampleAndResetWindow(8_900L)
        assertEquals(4, dualSnap.vehicleCount)
        assertEquals("Same-window dual pass must retain closest passing clearance min(2.4, 1.6)", 1.6, dualSnap.passingDistanceMeters!!, 0.001)
        assertEquals("Same-window dual pass must retain peak pass approach speed max(7.0, 12.0)", 12.0, dualSnap.approachSpeedMps, 0.001)
        val afterDual = aggregator.sampleAndResetWindow(9_890L)
        assertNull("Subsequent sample after dual-pass window must emit null", afterDual.passingDistanceMeters)
        assertEquals(0.0, afterDual.approachSpeedMps, 0.001)

        // (c) Reverse order inside same unsampled 1 s window: closer pass (1.6 m) first, wider pass (2.4 m) second -> still retains 1.6 m
        aggregator.onTargetsUpdated(listOf(RadarTarget(5, 30.0f, 12.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.6f)), 10_000L)
        aggregator.onTargetsUpdated(listOf(RadarTarget(5, 6.0f, 12.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.6f)), 10_125L)
        aggregator.onTargetsUpdated(listOf(RadarTarget(5, 2.0f, 12.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.6f)), 10_250L)
        aggregator.onTargetsUpdated(listOf(RadarTarget(6, 30.0f, 7.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.4f)), 10_300L) // Car 5 absent at 10_300
        aggregator.onTargetsUpdated(listOf(RadarTarget(6, 6.0f, 7.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.4f)), 10_425L)
        aggregator.onTargetsUpdated(listOf(RadarTarget(6, 2.0f, 7.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.4f)), 10_550L)
        aggregator.onTargetsUpdated(emptyList(), 10_600L) // Car 6 absent at 10_600
        aggregator.onTargetsUpdated(emptyList(), 11_500L)
        aggregator.onTargetsUpdated(emptyList(), 11_800L)
        val dualReverseSnap = aggregator.sampleAndResetWindow(11_900L)
        assertEquals(6, dualReverseSnap.vehicleCount)
        assertEquals("Same-window dual pass (closer first) must retain min(1.6, 2.4)", 1.6, dualReverseSnap.passingDistanceMeters!!, 0.001)
        assertEquals("Same-window dual pass (faster first) must retain max(12.0, 7.0)", 12.0, dualReverseSnap.approachSpeedMps, 0.001)
        assertNull(aggregator.sampleAndResetWindow(12_890L).passingDistanceMeters)
    }

    @Test
    @Tst("TST-CON-030.4")
    fun testPassingPlaneNoneTransition_tid165CapturesZeroMeterAndIgnoresNegativeTailAndMaskedZero() {
        // (a) Real 2026-12-23_144346 tid=165 (15 m TRUCK_OR_BUS): approaches 25 -> 1.7 -> 1.3 -> 0.8 m (lat=-0.9 m),
        //     flips to ThreatLevel.NONE at exact passing plane rng=0.0 m (lat=-0.8 m), followed by negative tail (-0.6 m, lat=-0.4 m)
        val tid165Approach = listOf(
            Triple(25.0f, 16.0f, -2.1f),
            Triple(1.7f, 16.0f, -1.7f),
            Triple(1.3f, 16.0f, -1.2f),
            Triple(0.8f, 16.0f, -0.9f)
        )
        for ((r, spd, lat) in tid165Approach) {
            aggregator.onTargetsUpdated(
                listOf(
                    RadarTarget(
                        165, r, spd, ThreatLevel.FAST_APPROACHING,
                        lateralOffsetMeters = lat, vehicleWidthMeters = 2.5f,
                        vehicleLengthMeters = 15.0f, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                    )
                )
            )
            simTimeMs += 125L
        }
        // Exact passing-plane frame (rng=0.0 m, threat=NONE, lat=-0.8 m) followed by negative post-pass tail (-0.6 m, lat=-0.4 m)
        aggregator.onTargetsUpdated(
            listOf(RadarTarget(165, 0.0f, 16.0f, ThreatLevel.NONE, lateralOffsetMeters = -0.8f, vehicleWidthMeters = 2.5f, vehicleLengthMeters = 15.0f, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS))
        )
        simTimeMs += 125L
        aggregator.onTargetsUpdated(
            listOf(RadarTarget(165, -0.6f, 16.0f, ThreatLevel.NONE, lateralOffsetMeters = -0.4f, vehicleWidthMeters = 2.5f, vehicleLengthMeters = 15.0f, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS))
        )
        simTimeMs += 125L
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        val snap165 = aggregator.sampleAndResetWindow()
        assertEquals("tid=165 must be counted once", 1, aggregator.getVehicleCount())
        assertEquals("tid=165 15 m truck must increment largeVehicleCount", 1, aggregator.getLargeVehicleCount())
        assertEquals("tid=165 must latch 0.8 m from rng=0.0 m passing plane (not 0.9 m or negative-tail 0.4 m)", 0.8, snap165.passingDistanceMeters!!, 0.001)

        // (b) Single ThreatLevel.NONE passing-plane transition within (0.0, 0.5] m (0.3 m) captures clearance
        simTimeMs += 1_500L
        for ((r, lat) in listOf(20.0f to -1.6f, 6.0f to -1.5f, 1.2f to -1.4f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(166, r, 10.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = lat)))
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(listOf(RadarTarget(166, 0.3f, 0.0f, ThreatLevel.NONE, lateralOffsetMeters = -1.1f)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        assertEquals("Single NONE transition at 0.3 m (<= 0.5 m) must capture 1.1 m", 1.1, aggregator.sampleAndResetWindow().passingDistanceMeters!!, 0.001)

        // (c) ThreatLevel.NONE at > 0.5 m (0.6 m) must NOT capture or overwrite prior 1.4 m clearance
        simTimeMs += 1_500L
        for ((r, lat) in listOf(20.0f to -1.6f, 6.0f to -1.5f, 1.5f to -1.4f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(167, r, 10.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = lat)))
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(listOf(RadarTarget(167, 0.6f, 0.0f, ThreatLevel.NONE, lateralOffsetMeters = -0.5f)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        assertEquals("NONE frame at 0.6 m (> 0.5 m) must preserve prior 1.4 m clearance", 1.4, aggregator.sampleAndResetWindow().passingDistanceMeters!!, 0.001)

        // (d) Masked 0.0 m lateral offset at rng=0.0 m (ThreatLevel.NONE) must preserve prior valid 0.9 m clearance
        simTimeMs += 1_500L
        for ((r, lat) in listOf(20.0f to -1.4f, 4.0f to -1.1f, 0.8f to -0.9f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(168, r, 12.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = lat)))
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(listOf(RadarTarget(168, 0.0f, 12.0f, ThreatLevel.NONE, lateralOffsetMeters = 0.0f)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        assertEquals("Masked 0.0 m lateral at rng=0.0 m NONE must preserve prior 0.9 m clearance", 0.9, aggregator.sampleAndResetWindow().passingDistanceMeters!!, 0.001)

        // (e) Brand-new NONE at rng=0.0 m and 1-frame approaching track transitioning to NONE at 0.0 m must NOT capture or count
        simTimeMs += 1_500L
        aggregator.onTargetsUpdated(listOf(RadarTarget(169, 0.0f, 10.0f, ThreatLevel.NONE, lateralOffsetMeters = -0.7f)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(listOf(RadarTarget(170, 8.0f, 10.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.2f)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(listOf(RadarTarget(170, 0.0f, 10.0f, ThreatLevel.NONE, lateralOffsetMeters = -0.7f)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        val snapUnconfirmed = aggregator.sampleAndResetWindow()
        assertEquals("Brand-new and 1-frame NONE tracks must not increment vehicleCount", 4, aggregator.getVehicleCount())
        assertNull("Unconfirmed tracks must not emit passing clearance", snapUnconfirmed.passingDistanceMeters)

        // (f) Stalled multi-frame NONE target inside (0.0, 0.5] m decays speed to 0.0 m/s and is rejected
        simTimeMs += 1_500L
        for (r in floatArrayOf(20.0f, 8.0f, 2.0f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(171, r, 6.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.3f)))
            simTimeMs += 125L
        }
        for (r in floatArrayOf(0.5f, 0.4f, 0.3f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(171, r, 0.0f, ThreatLevel.NONE, lateralOffsetMeters = -0.6f)))
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        val snapStalled = aggregator.sampleAndResetWindow()
        assertEquals("Stalled multi-frame NONE target in (0.0, 0.5] m must decay and not count", 4, aggregator.getVehicleCount())
        assertNull("Stalled multi-frame NONE target must not emit clearance", snapStalled.passingDistanceMeters)
    }

    @Test
    @Tst("TST-CON-030.4")
    fun testSharpTurnClosePass_tid208SuppressesDistortedClearanceWhilePreservingCount() {
        var turnQueryCalls = 0
        aggregator = RadarWindowAggregator(
            clock = { simTimeMs },
            turnStateProvider = { turnQueryCalls++; simTurn }
        )

        // (a) Real 2026-12-23_144346 tid=208 (CAR): 70 deg left turn (0.381 rad/s), sweeps 18 -> 6 -> 2.7/1.2 -> 1.4/0.3
        simTurn = RiderTurnSnapshot(absHeadingDeltaRad = Math.toRadians(70.0), absSustainedYawRateRadPs = 0.381)
        for ((r, lat) in listOf(18.0f to 1.8f, 6.0f to 1.5f, 2.7f to 1.2f, 1.4f to 0.3f)) {
            aggregator.onTargetsUpdated(
                listOf(RadarTarget(208, r, 8.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = lat, vehicleSizeCategory = VehicleSizeCategory.CAR))
            )
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        val snap208 = aggregator.sampleAndResetWindow()
        assertEquals("tid=208 close bypass (<= 5.5 m) during 70 deg turn must still count", 1, aggregator.getVehicleCount())
        assertNull("tid=208 distorted sharp-turn lateral clearance (0.3 m) must be suppressed", snap208.passingDistanceMeters)
        assertEquals("tid=208 pass approach speed must remain preserved", 8.0, snap208.approachSpeedMps, 0.01)

        // (b) Gate 3 Guardrail #1: Pre-turn behind-lane capture (7.5 m / -0.8 m straight) invalidated by closer sharp-turn frame
        //     (2.0 m / 0.3 m) so straightening out > 2.0 s before disappearance still yields null clearance
        simTimeMs += 1_500L
        simTurn = RiderTurnSnapshot()
        for ((r, lat) in listOf(22.0f to -1.0f, 14.0f to -0.9f, 7.5f to -0.8f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(209, r, 9.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = lat)))
            simTimeMs += 125L
        }
        simTurn = RiderTurnSnapshot(absHeadingDeltaRad = Math.toRadians(70.0), absSustainedYawRateRadPs = 0.381)
        aggregator.onTargetsUpdated(listOf(RadarTarget(209, 2.0f, 9.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = 0.3f)))
        simTimeMs += 125L
        // Rider straightens out during negative post-pass tail (> 2.0 s) before track disappears
        simTurn = RiderTurnSnapshot()
        for (r in floatArrayOf(-0.5f, -1.5f, -2.5f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(209, r, 9.0f, ThreatLevel.NONE, lateralOffsetMeters = 0.5f)))
            simTimeMs += 800L
        }
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        val snapPreTurnInvalidated = aggregator.sampleAndResetWindow()
        assertEquals("Pass with closer sharp-turn frame must still count", 2, aggregator.getVehicleCount())
        assertNull("Stale pre-turn 7.5 m behind-lane offset must be cleared by closer sharp-turn frame", snapPreTurnInvalidated.passingDistanceMeters)

        // (c) Pre-turn 7.5 m capture followed by sharp-turn exit suppresses clearance at evaluateAndCompletePassLocked
        simTimeMs += 1_500L
        simTurn = RiderTurnSnapshot()
        for ((r, lat) in listOf(22.0f to -1.1f, 7.5f to -0.9f, 3.0f to -1.0f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(210, r, 8.5f, ThreatLevel.APPROACHING, lateralOffsetMeters = lat)))
            simTimeMs += 125L
        }
        simTurn = RiderTurnSnapshot(absHeadingDeltaRad = Math.toRadians(35.0), absSustainedYawRateRadPs = 0.40)
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        val snapTurnExit = aggregator.sampleAndResetWindow()
        assertEquals(3, aggregator.getVehicleCount())
        assertNull("Sharp-turn exit must suppress pre-turn lateral clearance latch", snapTurnExit.passingDistanceMeters)

        // (d) Mid-turn distorted capture (no prior straight capture) followed by straight-road exit stays suppressed
        simTimeMs += 1_500L
        simTurn = RiderTurnSnapshot(absHeadingDeltaRad = Math.toRadians(45.0), absSustainedYawRateRadPs = 0.42)
        for ((r, lat) in listOf(18.0f to 1.5f, 2.7f to 1.2f, 1.4f to 0.3f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(211, r, 7.5f, ThreatLevel.APPROACHING, lateralOffsetMeters = lat)))
            simTimeMs += 125L
        }
        simTurn = RiderTurnSnapshot()
        aggregator.onTargetsUpdated(listOf(RadarTarget(211, -1.0f, 7.5f, ThreatLevel.NONE, lateralOffsetMeters = 0.4f)))
        simTimeMs += 125L
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        val snapMidTurnStraightExit = aggregator.sampleAndResetWindow()
        assertEquals(4, aggregator.getVehicleCount())
        assertNull("Mid-turn distorted capture must stay suppressed even when rider straightens before exit", snapMidTurnStraightExit.passingDistanceMeters)

        // (e) Gate 3 Guardrail #2: > 25 m range-jump pass completion during sharp turn suppresses clearance and queries turn <= 1 time/frame
        simTimeMs += 1_500L
        simTurn = RiderTurnSnapshot()
        for ((r, lat) in listOf(24.0f to -1.6f, 8.0f to -1.5f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(212, r, 10.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = lat)))
            simTimeMs += 125L
        }
        // Keep target 212 present alongside target 213 so 212.absentSinceMs == null on the > 25 m jump frame while 213 becomes absent
        aggregator.onTargetsUpdated(
            listOf(
                RadarTarget(212, 2.5f, 10.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.4f),
                RadarTarget(213, 30.0f, 5.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.0f)
            )
        )
        simTimeMs += 125L
        simTurn = RiderTurnSnapshot(absHeadingDeltaRad = Math.toRadians(30.0), absSustainedYawRateRadPs = 0.40)
        turnQueryCalls = 0
        // Target 212 jumps 2.5 m -> 45.0 m (> 25 m jump completes pass immediately at L214) while target 213 becomes absent in the same frame
        aggregator.onTargetsUpdated(listOf(RadarTarget(212, 45.0f, 10.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.5f)))
        assertEquals("Range-jump completion + absence marking must share lazy per-frame turn query (<= 1 call)", 1, turnQueryCalls)
        val snapRangeJump = aggregator.sampleAndResetWindow()
        assertEquals(5, aggregator.getVehicleCount())
        assertNull("Range-jump completion during sharp turn must suppress passing clearance", snapRangeJump.passingDistanceMeters)

        // (f) Exact threshold boundaries: 25.0 deg alone & 0.35 rad/s alone suppress clearance; mild curve (24.9 deg, 0.34 rad/s) preserves clearance
        simTimeMs += 2_000L
        simTurn = RiderTurnSnapshot(absHeadingDeltaRad = RadarWindowAggregator.TURN_GUARD_MIN_HEADING_DELTA_RAD, absSustainedYawRateRadPs = 0.0)
        for (r in floatArrayOf(20.0f, 8.0f, 2.5f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(214, r, 9.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.2f)))
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        val snap25Deg = aggregator.sampleAndResetWindow()
        assertEquals(6, aggregator.getVehicleCount())
        assertNull("Exact 25 deg heading delta must suppress passing clearance", snap25Deg.passingDistanceMeters)

        simTimeMs += 1_500L
        simTurn = RiderTurnSnapshot(absHeadingDeltaRad = 0.0, absSustainedYawRateRadPs = RadarWindowAggregator.TURN_GUARD_MIN_YAW_RATE_RADPS)
        for (r in floatArrayOf(20.0f, 8.0f, 2.5f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(215, r, 9.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.2f)))
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        val snap035Yaw = aggregator.sampleAndResetWindow()
        assertEquals(7, aggregator.getVehicleCount())
        assertNull("Exact 0.35 rad/s yaw rate must suppress passing clearance", snap035Yaw.passingDistanceMeters)

        simTimeMs += 1_500L
        simTurn = RiderTurnSnapshot(absHeadingDeltaRad = Math.toRadians(24.9), absSustainedYawRateRadPs = 0.34)
        for (r in floatArrayOf(20.0f, 8.0f, 2.5f)) {
            aggregator.onTargetsUpdated(listOf(RadarTarget(216, r, 9.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.4f)))
            simTimeMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList())
        simTimeMs += 1_250L
        val snapMildCurve = aggregator.sampleAndResetWindow()
        assertEquals(8, aggregator.getVehicleCount())
        assertEquals("Mild curve (< 25 deg and < 0.35 rad/s) must preserve valid 1.4 m clearance", 1.4, snapMildCurve.passingDistanceMeters!!, 0.001)
    }
}
