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
import com.atrainingtracker.banalservice.devices.radar.RadarV2PacketDecoder
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.devices.radar.VehicleSizeCategory
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM verification suite for [RadarDisplayDropoutHoldSession] and the 4-stage live radar
 * overlay session pipeline (`RadarDisplayDropoutHoldSession` -> `RadarRangeLatchSession` ->
 * `RadarThreatHysteresisSession` -> `RadarPassOutExitSession`), including verbatim RearVue 820
 * `2026-12-16_060629.radar_raw.csv.gz` reflection-dropout and close-overtake replays
 * (`ATT-10608`, `REQ-TRK-107`, `TST-TRK-107`).
 */
class RadarDisplayDropoutHoldTest {

    private data class RawV2Frame(val seq: Int, val tMs: Long, val hex: String)

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }

    private fun connectedState(
        targets: List<RadarTarget>,
        nowMs: Long,
        overall: ThreatLevel = when {
            targets.any { it.threatLevel == ThreatLevel.FAST_APPROACHING } -> ThreatLevel.FAST_APPROACHING
            targets.any { it.threatLevel == ThreatLevel.APPROACHING } -> ThreatLevel.APPROACHING
            else -> ThreatLevel.NONE
        },
        source: RadarSource = RadarSource.BLE
    ): RadarState = RadarState(
        connectionState = RadarConnectionState.CONNECTED,
        overallThreatLevel = overall,
        targets = targets,
        lastUpdateRealtimeMs = nowMs,
        source = source
    )

    private fun carTarget(
        id: Int,
        rangeM: Float,
        speedMps: Float = 8.0f,
        threat: ThreatLevel = ThreatLevel.APPROACHING,
        lateralM: Float? = -1.4f
    ): RadarTarget = RadarTarget(
        targetId = id,
        rangeMeters = rangeM,
        approachSpeedMps = speedMps,
        threatLevel = threat,
        lateralOffsetMeters = lateralM,
        vehicleSizeCategory = if (lateralM != null) VehicleSizeCategory.CAR else VehicleSizeCategory.UNKNOWN_OR_LIGHT,
        laneState = if (lateralM != null) LaneState.PASSING_LANE else LaneState.UNKNOWN
    )

    @Test
    @Tst("TST-TRK-107.1")
    fun bridgesTransientIdleBlipsWithoutFlickerOrDownstreamSessionResets_tstTrk107_1() {
        val holdSession = RadarDisplayDropoutHoldSession()
        val latchSession = RadarRangeLatchSession()
        val hysteresisSession = RadarThreatHysteresisSession()
        val passOutSession = RadarPassOutExitSession()

        // Step 1: Active V2 vehicle id=227 at 12.0 m (APPROACHING), latched at 175 m, with 2/3 FAST hysteresis pending
        val t0 = 10_000L
        val activeApproach = connectedState(listOf(carTarget(227, 12.0f, 3.0f, ThreatLevel.APPROACHING)), t0)
        val r0 = holdSession.stabilize(activeApproach, t0)
        assertNull(r0.nextExpiryAtMs)
        assertEquals(175.0f, latchSession.resolve(r0.radarState), 0.01f)
        val h0 = hysteresisSession.stabilize(r0.radarState)
        assertEquals(ThreatLevel.APPROACHING, h0.targets.single().threatLevel)
        assertTrue(passOutSession.update(h0, 175.0f, true, isConnected = true, isSmartOverlay = true).isEmpty())

        // Feed 2 frames of FAST_APPROACHING (hysteresis still displays APPROACHING, pendingCount = 2)
        val fast1 = connectedState(listOf(carTarget(227, 11.8f, 16.0f, ThreatLevel.FAST_APPROACHING)), t0 + 100L)
        val fast2 = connectedState(listOf(carTarget(227, 11.5f, 16.5f, ThreatLevel.FAST_APPROACHING)), t0 + 200L)
        val h1 = hysteresisSession.stabilize(holdSession.stabilize(fast1, t0 + 100L).radarState)
        val h2 = hysteresisSession.stabilize(holdSession.stabilize(fast2, t0 + 200L).radarState)
        assertEquals(ThreatLevel.APPROACHING, h1.targets.single().threatLevel)
        assertEquals(ThreatLevel.APPROACHING, h2.targets.single().threatLevel)

        // Step 2: Two consecutive empty 02 xx idle frames spanning 250 ms (t0+325, t0+450)
        val empty1 = connectedState(emptyList(), t0 + 325L)
        val held1 = holdSession.stabilize(empty1, t0 + 325L)
        assertEquals(listOf(227), held1.radarState.targets.map { it.targetId })
        assertEquals(setOf(227), held1.heldTargetIds)
        assertEquals(t0 + 200L + RadarDisplayDropoutHoldSession.DISPLAY_DROPOUT_HOLD_MS, held1.nextExpiryAtMs)
        assertEquals(ThreatLevel.FAST_APPROACHING, held1.radarState.overallThreatLevel)
        assertEquals("Range latch must stay 175 m across blip", 175.0f, latchSession.resolve(held1.radarState), 0.01f)
        val hHeld1 = hysteresisSession.stabilize(held1.radarState)
        assertEquals("Threat hysteresis must continue smoothly without resetting", ThreatLevel.FAST_APPROACHING, hHeld1.targets.single().threatLevel)
        assertTrue(
            "No spurious pass-out exit during 12 m reflection blip",
            passOutSession.update(hHeld1, 175.0f, true, isConnected = true, isSmartOverlay = true).isEmpty()
        )

        val empty2 = connectedState(emptyList(), t0 + 450L)
        val held2 = holdSession.stabilize(empty2, t0 + 450L)
        assertEquals(listOf(227), held2.radarState.targets.map { it.targetId })
        assertEquals(t0 + 200L + RadarDisplayDropoutHoldSession.DISPLAY_DROPOUT_HOLD_MS, held2.nextExpiryAtMs)
        assertEquals(175.0f, latchSession.resolve(held2.radarState), 0.01f)
        val hHeld2 = hysteresisSession.stabilize(held2.radarState)
        assertEquals(ThreatLevel.FAST_APPROACHING, hHeld2.targets.single().threatLevel)
        assertTrue(passOutSession.update(hHeld2, 175.0f, true, isConnected = true, isSmartOverlay = true).isEmpty())

        // Step 3: Normal frame resumes id=227 at t0 + 550 ms -> held set clears, zero flicker
        val resumed = connectedState(listOf(carTarget(227, 10.9f, 16.0f, ThreatLevel.FAST_APPROACHING)), t0 + 550L)
        val rResumed = holdSession.stabilize(resumed, t0 + 550L)
        assertTrue(rResumed.heldTargetIds.isEmpty())
        assertNull(rResumed.nextExpiryAtMs)
        assertEquals(listOf(227), rResumed.radarState.targets.map { it.targetId })
        assertEquals(175.0f, latchSession.resolve(rResumed.radarState), 0.01f)
        assertTrue(passOutSession.update(hysteresisSession.stabilize(rResumed.radarState), 175.0f, true, true, true).isEmpty())
    }

    @Test
    @Tst("TST-TRK-107.2")
    fun releasesCloseOvertakesDisconnectsAndInactiveOverlayWithZeroLag_tstTrk107_2() {
        val holdSession = RadarDisplayDropoutHoldSession()
        val passOutSession = RadarPassOutExitSession()

        // 1. Overtake already past rider (range <= 0.0 m): 0 ms hold -> immediate pass-out exit
        val pastState = connectedState(listOf(carTarget(10, -0.5f, 8.0f, ThreatLevel.NONE)), 1_000L)
        val rPast = holdSession.stabilize(pastState, 1_000L)
        passOutSession.update(rPast.radarState, 175.0f, true, isConnected = true, isSmartOverlay = true)

        val clearAfterPast = holdSession.stabilize(connectedState(emptyList(), 1_050L), 1_050L)
        assertTrue("Target <= 0 m must release immediately with 0 ms hold", clearAfterPast.radarState.targets.isEmpty())
        assertNull(clearAfterPast.nextExpiryAtMs)
        val pastExits = passOutSession.update(clearAfterPast.radarState, 140.0f, false, isConnected = true, isSmartOverlay = true)
        assertEquals("Immediate pass-out glide must trigger on 0 m release", 1, pastExits.size)
        assertEquals(10, pastExits.single().target.targetId)

        // 2. Active closing vehicle inside <= 2.0 m: 0 ms hold -> immediate pass-out exit
        passOutSession.reset()
        val closeClosing = connectedState(listOf(carTarget(11, 2.0f, 6.0f, ThreatLevel.APPROACHING)), 2_000L)
        val rClose = holdSession.stabilize(closeClosing, 2_000L)
        passOutSession.update(rClose.radarState, 175.0f, true, isConnected = true, isSmartOverlay = true)

        val clearAfterClose = holdSession.stabilize(connectedState(emptyList(), 2_050L), 2_050L)
        assertTrue("Closing target <= 2.0 m must release immediately", clearAfterClose.radarState.targets.isEmpty())
        assertNull(clearAfterClose.nextExpiryAtMs)
        val closeExits = passOutSession.update(clearAfterClose.radarState, 140.0f, false, isConnected = true, isSmartOverlay = true)
        assertEquals(1, closeExits.size)
        assertEquals(11, closeExits.single().target.targetId)

        // Boundary check: target at 2.0 m with 0 m/s (not closing) OR 2.1 m closing IS held
        assertFalse(RadarDisplayDropoutHoldSession.shouldReleaseImmediately(carTarget(12, 2.0f, 0.0f)))
        assertFalse(RadarDisplayDropoutHoldSession.shouldReleaseImmediately(carTarget(13, 2.1f, 12.0f)))
        assertTrue(RadarDisplayDropoutHoldSession.shouldReleaseImmediately(carTarget(14, 0.0f, 0.0f)))
        assertTrue(RadarDisplayDropoutHoldSession.shouldReleaseImmediately(carTarget(15, Float.NaN, 5.0f)))

        // 3. Disconnect (DISCONNECTED / DISCONNECTED_ERROR / CONNECTING) clears held targets immediately
        for (nonConnected in listOf(
            RadarConnectionState.DISCONNECTED,
            RadarConnectionState.DISCONNECTED_ERROR,
            RadarConnectionState.CONNECTING
        )) {
            holdSession.stabilize(connectedState(listOf(carTarget(20, 45.0f)), 3_000L), 3_000L)
            val held = holdSession.stabilize(connectedState(emptyList(), 3_100L), 3_100L)
            assertEquals(listOf(20), held.radarState.targets.map { it.targetId })

            val disconnected = holdSession.stabilize(
                RadarState(connectionState = nonConnected, targets = emptyList(), lastUpdateRealtimeMs = 3_150L),
                3_150L
            )
            assertTrue("$nonConnected must immediately drop held targets", disconnected.radarState.targets.isEmpty())
            assertNull(disconnected.nextExpiryAtMs)
            // Reconnecting on clear road must NOT resurrect dropped target
            val reconnectedEmpty = holdSession.stabilize(connectedState(emptyList(), 3_200L), 3_200L)
            assertTrue(reconnectedEmpty.radarState.targets.isEmpty())
        }

        // 4. Inactive overlay (ScreenMode != TRACKING) clears held targets immediately
        holdSession.stabilize(connectedState(listOf(carTarget(25, 30.0f)), 4_000L), 4_000L)
        assertEquals(1, holdSession.stabilize(connectedState(emptyList(), 4_100L), 4_100L).radarState.targets.size)
        val inactive = holdSession.stabilize(connectedState(emptyList(), 4_150L), 4_150L, isActive = false)
        assertTrue(inactive.radarState.targets.isEmpty())
        assertNull(inactive.nextExpiryAtMs)
        assertTrue(holdSession.stabilize(connectedState(emptyList(), 4_200L), 4_200L, isActive = true).radarState.targets.isEmpty())
    }

    @Test
    @Tst("TST-TRK-107.3")
    fun expiresGenuineDeparturesAt500MsWithoutFramesAndGuardsBackwardClock_tstTrk107_3() {
        val holdSession = RadarDisplayDropoutHoldSession()
        val latchSession = RadarRangeLatchSession()

        // 1. Distant vehicle (45 m) turns off onto side street; expires cleanly at exact 500 ms deadline
        val seen = holdSession.stabilize(connectedState(listOf(carTarget(31, 45.0f)), 5_000L), 5_000L)
        assertEquals(175.0f, latchSession.resolve(seen.radarState), 0.01f)

        val emptyFrame = connectedState(emptyList(), 5_120L)
        val heldAt120 = holdSession.stabilize(emptyFrame, 5_120L)
        assertEquals(listOf(31), heldAt120.radarState.targets.map { it.targetId })
        assertEquals(5_500L, heldAt120.nextExpiryAtMs)

        // Still held at 499 ms
        val heldAt499 = holdSession.stabilize(emptyFrame, 5_499L)
        assertEquals(listOf(31), heldAt499.radarState.targets.map { it.targetId })
        assertEquals(5_500L, heldAt499.nextExpiryAtMs)

        // Timer fires at 500 ms with SAME emptyFrame (zero further frames received) -> expires cleanly!
        val expiredAt500 = holdSession.stabilize(emptyFrame, 5_500L)
        assertTrue("Held distant vehicle must expire at exact 500 ms deadline", expiredAt500.radarState.targets.isEmpty())
        assertEquals(ThreatLevel.NONE, expiredAt500.radarState.overallThreatLevel)
        assertNull(expiredAt500.nextExpiryAtMs)
        assertEquals("Range latch resets to 140 m after genuine expiry", 140.0f, latchSession.resolve(expiredAt500.radarState), 0.01f)

        // 2. Staggered multi-target expiry reports earliest deadline first, then second deadline
        holdSession.stabilize(connectedState(listOf(carTarget(41, 40.0f), carTarget(42, 60.0f)), 10_000L), 10_000L)
        val drop41 = holdSession.stabilize(connectedState(listOf(carTarget(42, 58.0f)), 10_200L), 10_200L)
        assertEquals(setOf(41), drop41.heldTargetIds)
        assertEquals(10_500L, drop41.nextExpiryAtMs)

        val dropBoth = holdSession.stabilize(connectedState(emptyList(), 10_300L), 10_300L)
        assertEquals(setOf(41, 42), dropBoth.heldTargetIds)
        assertEquals("Earliest deadline must be target 41 (10_500 ms)", 10_500L, dropBoth.nextExpiryAtMs)

        val afterFirstExpiry = holdSession.stabilize(connectedState(emptyList(), 10_500L), 10_500L)
        assertEquals(listOf(42), afterFirstExpiry.radarState.targets.map { it.targetId })
        assertEquals("Remaining deadline must advance to target 42 (10_700 ms)", 10_700L, afterFirstExpiry.nextExpiryAtMs)

        val afterSecondExpiry = holdSession.stabilize(connectedState(emptyList(), 10_700L), 10_700L)
        assertTrue(afterSecondExpiry.radarState.targets.isEmpty())
        assertNull(afterSecondExpiry.nextExpiryAtMs)

        // 3. Backward clock jump (nowMs < lastSeenMs) fail-safe expires immediately (never stuck!)
        holdSession.stabilize(connectedState(listOf(carTarget(50, 35.0f)), 20_000L), 20_000L)
        val backwardClock = holdSession.stabilize(connectedState(emptyList(), 19_900L), 19_900L)
        assertTrue("Backward clock jump must fail-safe expire held target immediately", backwardClock.radarState.targets.isEmpty())
        assertNull(backwardClock.nextExpiryAtMs)
    }

    @Test
    @Tst("TST-TRK-107.4")
    fun replay20261216_id142Id227Id104_zeroTransientDisappearancesOrFalsePassOuts_tstTrk107_4() {
        // Authentic verbatim wire frames from 2026-12-16_060629.radar_raw.csv.gz (Jira attachment 11517)
        val id142Sequence = listOf(
            RawV2Frame(1917, 0L, "02688E103E58021007FC80"),
            RawV2Frame(1918, 145L, "02788E1A3648021007FE80"),
            RawV2Frame(1919, 296L, "0288"), // 1-frame empty blip (222 ms gap)
            RawV2Frame(1920, 367L, "02988E1A2768021007FE80"),
            RawV2Frame(1921, 522L, "02A88E1A1D50021007FD80"),
            RawV2Frame(1922, 677L, "02B88E1A0C40021007FC80")
        )
        val id227Sequence = listOf(
            RawV2Frame(2324, 0L, "02DCE31049E8031007FF80"),
            RawV2Frame(2325, 162L, "02ECE3104880031007FD80"),
            RawV2Frame(2326, 376L, "02FC"), // Blip 1: 2 consecutive empty frames (368 ms gap)
            RawV2Frame(2327, 378L, "0200"),
            RawV2Frame(2328, 530L, "0210E31A3868031007FF80"),
            RawV2Frame(2329, 683L, "0220E31A2268031007FF80"),
            RawV2Frame(2330, 756L, "0230E31A1560031007FF80"),
            RawV2Frame(2331, 903L, "0240E31A2248031007FD80"),
            RawV2Frame(2332, 1084L, "0250E31A2758031007FE80"),
            RawV2Frame(2333, 1127L, "0260E31A3120031007FB80"),
            RawV2Frame(2334, 1282L, "0270"), // Blip 2: 2 consecutive empty frames (374 ms gap)
            RawV2Frame(2335, 1428L, "0280"),
            RawV2Frame(2336, 1501L, "0290E31A2688031007FF80"),
            RawV2Frame(2337, 1669L, "02A0E31A1770031007FF80"),
            RawV2Frame(2338, 1823L, "02B0E31A1360031007FD80")
        )
        val id104Sequence = listOf(
            RawV2Frame(2916, 0L, "02D068106A38030000FC80"),
            RawV2Frame(2917, 158L, "02E068106928030000FD80"),
            RawV2Frame(2918, 213L, "02F0"), // Blip 1: 2 consecutive empty frames (349 ms gap)
            RawV2Frame(2919, 360L, "0204"),
            RawV2Frame(2920, 507L, "021468105E30030000FF80"),
            RawV2Frame(2921, 583L, "022468105928030000FF80"),
            RawV2Frame(2922, 735L, "0234"), // Blip 2: 2 consecutive empty frames (453 ms gap)
            RawV2Frame(2923, 887L, "0244"),
            RawV2Frame(2924, 1036L, "025468105B900310070080"),
            RawV2Frame(2925, 1111L, "026468105468031007FF80"),
            RawV2Frame(2926, 1266L, "027468104E48031007FE80")
        )

        fun verifyZeroFlickerSequence(expectedId: Int, frames: List<RawV2Frame>) {
            val holdSession = RadarDisplayDropoutHoldSession()
            val latchSession = RadarRangeLatchSession()
            val hysteresisSession = RadarThreatHysteresisSession()
            val passOutSession = RadarPassOutExitSession()
            var rawEmptyFramesObserved = 0
            var disappearances = 0
            var falsePassOuts = 0
            var latchDrops = 0

            for (raw in frames) {
                val decoded = RadarV2PacketDecoder.decodeV2Packet(hexToBytes(raw.hex))
                assertNotNull("Frame seq=${raw.seq} must decode", decoded)
                val rawTargets = decoded!!.targets
                if (rawTargets.isEmpty()) rawEmptyFramesObserved++

                val incoming = connectedState(rawTargets, 1_000L + raw.tMs)
                val held = holdSession.stabilize(incoming, 1_000L + raw.tMs)
                val maxRange = latchSession.resolve(held.radarState)
                val stabilized = hysteresisSession.stabilize(held.radarState)
                val exits = passOutSession.update(
                    radarState = stabilized,
                    maxRangeMeters = maxRange,
                    has2DLateralData = RadarOverlayMath.hasFullScreen2DLateralData(stabilized),
                    isConnected = true,
                    isSmartOverlay = true
                )
                if (stabilized.targets.none { it.targetId == expectedId }) disappearances++
                if (maxRange < RadarOverlayMath.MAX_RADAR_RANGE_V2_METERS) latchDrops++
                if (exits.isNotEmpty()) falsePassOuts++
            }
            assertTrue("Sequence for id=$expectedId must exercise real empty frames", rawEmptyFramesObserved > 0)
            assertEquals("Zero transient disappearances for id=$expectedId", 0, disappearances)
            assertEquals("Zero false pass-out exit glides for id=$expectedId", 0, falsePassOuts)
            assertEquals("Zero 175 m -> 140 m latch resets for id=$expectedId", 0, latchDrops)
        }

        verifyZeroFlickerSequence(142, id142Sequence)
        verifyZeroFlickerSequence(227, id227Sequence)
        verifyZeroFlickerSequence(104, id104Sequence)

        // Authentic close overtake id=150 (seq=3180..3187, crosses -0.2 m at seq=3184 -> 02C4 empty at seq=3185):
        // MUST release with 0 ms lag and immediately spawn the 250 ms pass-out exit glide!
        val id150Overtake = listOf(
            RawV2Frame(3180, 0L, "0274961A2470000804F980"),
            RawV2Frame(3181, 150L, "0284961A2658000804F980"),
            RawV2Frame(3182, 300L, "0294961A2930000804F980"),
            RawV2Frame(3183, 367L, "02A4961A2B10000804F980"),
            RawV2Frame(3184, 516L, "02B4961A2FF0FF0804F980"), // range = -0.2 m (passed rider)
            RawV2Frame(3185, 741L, "02C4") // first empty frame -> immediate 0 ms release
        )
        val holdSession = RadarDisplayDropoutHoldSession()
        val latchSession = RadarRangeLatchSession()
        val passOutSession = RadarPassOutExitSession()
        var lastExits: List<RadarPassingExitTarget> = emptyList()
        var lastHeldTargets: List<RadarTarget> = emptyList()
        for (raw in id150Overtake) {
            val decoded = RadarV2PacketDecoder.decodeV2Packet(hexToBytes(raw.hex))!!
            val incoming = connectedState(decoded.targets, 5_000L + raw.tMs)
            val held = holdSession.stabilize(incoming, 5_000L + raw.tMs)
            val maxRange = latchSession.resolve(held.radarState)
            lastHeldTargets = held.radarState.targets
            lastExits = passOutSession.update(
                radarState = held.radarState,
                maxRangeMeters = maxRange,
                has2DLateralData = RadarOverlayMath.hasFullScreen2DLateralData(held.radarState),
                isConnected = true,
                isSmartOverlay = true
            )
        }
        assertTrue("Real overtake id=150 (-0.2 m) must release immediately on first empty frame", lastHeldTargets.isEmpty())
        assertEquals("Real overtake id=150 must immediately trigger pass-out exit glide", 1, lastExits.size)
        assertEquals(150, lastExits.single().target.targetId)
    }

    @Test
    @Tst("TST-TRK-110.2")
    fun standstillHold_retainsP6TrafficLightStopFor90PlusSecondsAndClearsImmediatelyOnResume_tstTrk110_2() {
        val holdSession = RadarDisplayDropoutHoldSession()
        val latchSession = RadarRangeLatchSession()
        val hysteresisSession = RadarThreatHysteresisSession()
        val passOutSession = RadarPassOutExitSession()
        val coastSession = RadarLongitudinalCoastSession()

        // Field evidence 2026-12-23_144346 P6 (25 s red light): 4 vehicles slow behind stopped rider + 3.0 m close stopped car
        val p6Targets = listOf(
            RadarTarget(
                targetId = 46,
                rangeMeters = 11.7f,
                approachSpeedMps = 1.2f,
                threatLevel = ThreatLevel.APPROACHING,
                lateralOffsetMeters = 0.0f,
                vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS,
                laneState = LaneState.IN_RIDER_LANE
            ),
            carTarget(126, 23.9f, 1.5f, ThreatLevel.APPROACHING, 0.0f),
            carTarget(182, 25.2f, 0.8f, ThreatLevel.APPROACHING, -1.6f),
            carTarget(206, 32.6f, 2.0f, ThreatLevel.APPROACHING, 0.0f),
            carTarget(299, 3.0f, 0.5f, ThreatLevel.APPROACHING, 0.0f)
        )
        val t0 = 20_000L
        val r0 = holdSession.stabilize(connectedState(p6Targets, t0), t0, isActive = true, isRiderStandstill = true)
        assertTrue(r0.standstillHeldTargetIds.isEmpty())
        val m0 = latchSession.resolve(r0.radarState)
        val h0 = hysteresisSession.stabilize(r0.radarState, r0.standstillHeldTargetIds)
        passOutSession.update(h0, m0, true, isConnected = true, isSmartOverlay = true, standstillHeldTargetIds = r0.standstillHeldTargetIds)

        // AC1: RearVue Doppler zero-velocity cutoff drops all tracks (targetCount = 0)
        val empty1 = connectedState(emptyList(), t0 + 200L)
        val rHeld = holdSession.stabilize(empty1, t0 + 200L, isActive = true, isRiderStandstill = true)
        assertEquals(setOf(46, 126, 182, 206, 299), rHeld.standstillHeldTargetIds)
        assertEquals(ThreatLevel.NONE, rHeld.radarState.overallThreatLevel)
        assertNull("Standstill hold must not arm a 500 ms expiry timer", rHeld.nextExpiryAtMs)
        assertTrue("Standstill targets must not enter moving RF dropout heldTargetIds", rHeld.heldTargetIds.isEmpty())
        assertTrue(rHeld.radarState.targets.all { it.threatLevel == ThreatLevel.NONE && it.approachSpeedMps == 0.0f })

        val hHeld = hysteresisSession.stabilize(rHeld.radarState, rHeld.standstillHeldTargetIds)
        assertEquals(ThreatLevel.NONE, hHeld.overallThreatLevel)
        val heldExits = passOutSession.update(
            hHeld,
            latchSession.resolve(hHeld),
            true,
            isConnected = true,
            isSmartOverlay = true,
            standstillHeldTargetIds = rHeld.standstillHeldTargetIds
        )
        assertTrue("Entering standstill hold (including 3.0 m) must NOT fire PASS_OUT_TOP", heldExits.isEmpty())
        assertNull(
            "Zero 60 fps coasting loop ticks while only standstill targets are held",
            coastSession.ingest(hHeld.targets, rHeld.heldTargetIds, nowMs = t0 + 200L, isConnectedAndActive = true)
        )

        // AC2: Still held 120 seconds (90+ s) later while rider remains stopped
        val emptyAfter120s = connectedState(emptyList(), t0 + 120_000L)
        val rHeld120s = holdSession.stabilize(emptyAfter120s, t0 + 120_000L, isActive = true, isRiderStandstill = true)
        assertEquals(setOf(46, 126, 182, 206, 299), rHeld120s.standstillHeldTargetIds)
        assertEquals(ThreatLevel.NONE, rHeld120s.radarState.overallThreatLevel)

        // AC2: Rider resumes riding (riderSpeed > autoPauseThreshold -> isRiderStandstill = false) -> clears immediately with 0 pass-out glides!
        val rResumed = holdSession.stabilize(connectedState(emptyList(), t0 + 120_500L), t0 + 120_500L, isActive = true, isRiderStandstill = false)
        assertTrue("All standstill targets must clear immediately on rider resume", rResumed.radarState.targets.isEmpty())
        assertTrue(rResumed.standstillHeldTargetIds.isEmpty())
        val resumeExits = passOutSession.update(
            rResumed.radarState,
            latchSession.resolve(rResumed.radarState),
            false,
            isConnected = true,
            isSmartOverlay = true,
            standstillHeldTargetIds = rResumed.standstillHeldTargetIds
        )
        assertTrue("Clearing stopped cars (including 3.0 m) on rider resume must NOT fire PASS_OUT_TOP", resumeExits.isEmpty())

        // Path 2: Tracked vehicle slowing down and dropping to ThreatLevel.NONE while stopped -> retained dimmed
        val rSlow = holdSession.stabilize(connectedState(listOf(carTarget(77, 15.0f, 1.5f, ThreatLevel.APPROACHING)), 200_000L), 200_000L, isRiderStandstill = true)
        assertTrue(rSlow.standstillHeldTargetIds.isEmpty())
        val rDropNone = holdSession.stabilize(
            connectedState(listOf(carTarget(77, 14.8f, 0.0f, ThreatLevel.NONE)), 200_200L, overall = ThreatLevel.NONE),
            200_200L,
            isRiderStandstill = true
        )
        assertEquals(setOf(77), rDropNone.standstillHeldTargetIds)
        assertEquals(ThreatLevel.NONE, rDropNone.radarState.overallThreatLevel)
    }

    @Test
    @Tst("TST-TRK-110.3")
    fun standstillHold_excludesCloseFastDistantTargetsAndEvictsOnDisconnectOrLiveOverlap_tstTrk110_3() {
        // AC3: Eligibility boundary matrix
        assertFalse("range == 2.0 m excluded", RadarDisplayDropoutHoldSession.isStandstillHoldEligible(carTarget(1, 2.0f, 1.0f)))
        assertFalse("range < 2.0 m excluded", RadarDisplayDropoutHoldSession.isStandstillHoldEligible(carTarget(2, 1.5f, 0.0f)))
        assertTrue("range == 2.01 m, speed 4.0 m/s eligible", RadarDisplayDropoutHoldSession.isStandstillHoldEligible(carTarget(3, 2.01f, 4.0f)))
        assertTrue("range == 40.0 m, speed 0.0 m/s eligible", RadarDisplayDropoutHoldSession.isStandstillHoldEligible(carTarget(4, 40.0f, 0.0f)))
        assertFalse("range > 40.0 m excluded", RadarDisplayDropoutHoldSession.isStandstillHoldEligible(carTarget(5, 40.1f, 1.0f)))
        assertFalse("approachSpeed > 4.0 m/s excluded", RadarDisplayDropoutHoldSession.isStandstillHoldEligible(carTarget(6, 15.0f, 4.1f)))
        assertFalse("NaN range excluded", RadarDisplayDropoutHoldSession.isStandstillHoldEligible(carTarget(7, Float.NaN, 1.0f)))
        assertFalse("NaN speed excluded", RadarDisplayDropoutHoldSession.isStandstillHoldEligible(carTarget(8, 15.0f, Float.NaN)))

        val holdSession = RadarDisplayDropoutHoldSession()
        val hysteresisSession = RadarThreatHysteresisSession()
        // Close overtake (1.8 m, 3.0 m/s) + fast passing car (18 m, 12.0 m/s) + distant car (45 m, 1.5 m/s)
        holdSession.stabilize(
            connectedState(
                listOf(
                    carTarget(10, 1.8f, 3.0f),
                    carTarget(11, 18.0f, 12.0f),
                    carTarget(12, 45.0f, 1.5f)
                ),
                1_000L
            ),
            1_000L,
            isRiderStandstill = true
        )
        val afterExit = holdSession.stabilize(connectedState(emptyList(), 1_600L), 1_600L, isRiderStandstill = true)
        assertTrue("Close/fast/distant cars must NEVER become standstill ghosts", afterExit.standstillHeldTargetIds.isEmpty())
        assertTrue(afterExit.radarState.targets.isEmpty())

        // AC4: Disconnect clears standstill-held targets immediately and reconnect does not resurrect them
        holdSession.stabilize(connectedState(listOf(carTarget(46, 12.0f, 1.0f, lateralM = 0.0f)), 5_000L), 5_000L, isRiderStandstill = true)
        assertEquals(setOf(46), holdSession.stabilize(connectedState(emptyList(), 5_200L), 5_200L, isRiderStandstill = true).standstillHeldTargetIds)
        val disconnected = holdSession.stabilize(
            RadarState(connectionState = RadarConnectionState.DISCONNECTED_ERROR, targets = emptyList(), lastUpdateRealtimeMs = 5_400L),
            5_400L,
            isRiderStandstill = true
        )
        assertTrue(disconnected.standstillHeldTargetIds.isEmpty())
        assertTrue(disconnected.radarState.targets.isEmpty())
        assertTrue(holdSession.stabilize(connectedState(emptyList(), 5_600L), 5_600L, isRiderStandstill = true).standstillHeldTargetIds.isEmpty())

        // AC4: Inactive overlay clears standstill-held targets immediately
        holdSession.stabilize(connectedState(listOf(carTarget(47, 14.0f, 1.0f, lateralM = 0.0f)), 6_000L), 6_000L, isRiderStandstill = true)
        assertEquals(setOf(47), holdSession.stabilize(connectedState(emptyList(), 6_200L), 6_200L, isRiderStandstill = true).standstillHeldTargetIds)
        val inactive = holdSession.stabilize(connectedState(emptyList(), 6_400L), 6_400L, isActive = false, isRiderStandstill = true)
        assertTrue(inactive.standstillHeldTargetIds.isEmpty())

        // AC4: Same-targetId live reappearance immediately replaces dimmed marker with Frame-1 live threat (0 hysteresis lag)
        holdSession.stabilize(
            connectedState(
                listOf(
                    carTarget(46, 12.0f, 1.0f, ThreatLevel.APPROACHING, lateralM = 0.0f),
                    carTarget(206, 32.0f, 1.0f, ThreatLevel.APPROACHING, lateralM = 0.0f)
                ),
                7_000L
            ),
            7_000L,
            isRiderStandstill = true
        )
        val bothHeld = holdSession.stabilize(connectedState(emptyList(), 7_200L), 7_200L, isRiderStandstill = true)
        assertEquals(setOf(46, 206), bothHeld.standstillHeldTargetIds)
        hysteresisSession.stabilize(bothHeld.radarState, bothHeld.standstillHeldTargetIds)

        val liveSameId = holdSession.stabilize(
            connectedState(listOf(carTarget(46, 11.5f, 4.5f, ThreatLevel.APPROACHING, lateralM = 0.0f)), 8_000L),
            8_000L,
            isRiderStandstill = true
        )
        assertEquals(setOf(206), liveSameId.standstillHeldTargetIds)
        assertEquals(ThreatLevel.APPROACHING, liveSameId.radarState.overallThreatLevel)
        val hLive = hysteresisSession.stabilize(liveSameId.radarState, liveSameId.standstillHeldTargetIds)
        assertEquals("Frame-1 live reappearance must adopt APPROACHING with 0 lag", ThreatLevel.APPROACHING, hLive.targets.first { it.targetId == 46 }.threatLevel)
        assertEquals(ThreatLevel.NONE, hLive.targets.first { it.targetId == 206 }.threatLevel)

        // AC4: Reassigned different targetId overlapping tid=206 (32.0 m, lat 0.0 m) evicts tid=206; passing-lane car does NOT evict rider-lane ghost
        // (tid=46 had speed 4.5 m/s > 4.0 m/s so it accelerated away and is not re-held when absent)
        val passingLaneCar = holdSession.stabilize(
            connectedState(listOf(carTarget(301, 31.5f, 6.0f, ThreatLevel.APPROACHING, lateralM = -2.2f)), 8_500L),
            8_500L,
            isRiderStandstill = true
        )
        assertEquals("Adjacent passing lane (|dLat|=2.2m > 1.8m) keeps rider-lane stopped car held", setOf(206), passingLaneCar.standstillHeldTargetIds)

        val sameLaneOverlap = holdSession.stabilize(
            connectedState(listOf(carTarget(302, 30.5f, 4.0f, ThreatLevel.APPROACHING, lateralM = 0.2f)), 9_000L),
            9_000L,
            isRiderStandstill = true
        )
        assertTrue("Overlapping live vehicle in same lane must evict stopped ghost tid=206", sameLaneOverlap.standstillHeldTargetIds.isEmpty())
    }
}
