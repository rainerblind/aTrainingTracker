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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit verification suite for [RadarV2PacketDecoder] (`REQ-CON-030.3.1`–`.3.6`, `TST-CON-030.3`).
 */
class RadarV2PacketDecoderTest {

    @Before
    fun setUpPoseStore() {
        RadarPoseTrailStore.clear()
    }

    @After
    fun tearDownPoseStore() {
        RadarPoseTrailStore.clear()
    }

    private fun encodeTarget(
        targetId: Int,
        targetClass: Int,
        rangeMeters: Float,
        lateralMeters: Float,
        rawSpeedY: Byte,
        rawSpeedX: Byte = 0x80.toByte(),
        lengthRaw: Byte = 16,
        widthRaw: Byte = 8
    ): ByteArray {
        val latDm = Math.round(lateralMeters * 10.0f) and 0x7FF
        val rangeDm = Math.round(rangeMeters * 10.0f) and 0x1FFF
        val packed = latDm or (rangeDm shl 11)
        return byteArrayOf(
            targetId.toByte(),
            targetClass.toByte(),
            (packed and 0xFF).toByte(),
            ((packed ushr 8) and 0xFF).toByte(),
            ((packed ushr 16) and 0xFF).toByte(),
            lengthRaw, widthRaw, rawSpeedY, rawSpeedX
        )
    }

    @Test
    @Tst("TST-CON-030.3")
    fun testV2StatusFrames_detectedAndReturnNullFromThreatParser() {
        val status6 = byteArrayOf(0x06, 0x88.toByte(), 0x05, 0x00, 0x00, 0x1d)
        val status5 = byteArrayOf(0x06, 0x00, 0x01, 0x02, 0x03)
        assertTrue(RadarV2PacketDecoder.isV2StatusFrame(status6))
        assertTrue(RadarV2PacketDecoder.isV2StatusFrame(status5))
        assertNull("6-byte status frame must return null, never all-clear emptyList", RadarV2PacketDecoder.parseV2ThreatPacket(status6))
        assertNull("5-byte status frame must return null, never all-clear emptyList", RadarV2PacketDecoder.parseV2ThreatPacket(status5))

        assertFalse(RadarV2PacketDecoder.isV2StatusFrame(byteArrayOf(0x02, 0x00)))
        assertFalse(RadarV2PacketDecoder.isV2StatusFrame(byteArrayOf(0x02, 0x38, 1, 2, 3, 4)))
        assertFalse(RadarV2PacketDecoder.isV2StatusFrame(null))
    }

    @Test
    @Tst("TST-CON-030.3")
    fun testV2HeaderValidation_rejectsInvalid11BytePacketsAndAcceptsAuthenticHeaders() {
        val validTarget = encodeTarget(1, 26, 40.0f, -1.2f, (-20).toByte()) // 10.0 m/s
        assertNotNull(RadarV2PacketDecoder.parseV2ThreatPacket(byteArrayOf(0x02, 0x38) + validTarget))
        assertNotNull(RadarV2PacketDecoder.parseV2ThreatPacket(byteArrayOf(0x02, 0x00) + validTarget))
        assertNotNull(RadarV2PacketDecoder.parseV2ThreatPacket(byteArrayOf(0x12, 0x38) + validTarget))

        // Invalid headers on 11-byte packets must be rejected
        assertNull("Header 0x00 0x00 must be rejected", RadarV2PacketDecoder.parseV2ThreatPacket(byteArrayOf(0x00, 0x00) + validTarget))
        assertNull("Header 0x06 0x88 (status bit) must be rejected", RadarV2PacketDecoder.parseV2ThreatPacket(byteArrayOf(0x06, 0x88.toByte()) + validTarget))
        assertNull("Header 0xFF 0xFF must be rejected", RadarV2PacketDecoder.parseV2ThreatPacket(byteArrayOf(0xFF.toByte(), 0xFF.toByte()) + validTarget))
        assertNull("Header 0x01 0x00 must be rejected", RadarV2PacketDecoder.parseV2ThreatPacket(byteArrayOf(0x01, 0x00) + validTarget))
    }

    @Test
    @Tst("TST-CON-030.3")
    fun testSpeedYSentinelRecedingAndSpeedMatchedClassification() {
        val payload = byteArrayOf(0x02, 0x38) +
            encodeTarget(1, 26, 12.0f, -1.5f, 0x80.toByte()) + // 0x80 unknown sentinel (previously +64 m/s!)
            encodeTarget(2, 26, 9.7f, -1.1f, 0x00) +           // speed-matched NORMAL_STABLE (0.0 m/s) -> APPROACHING
            encodeTarget(3, 23, 9.5f, -0.8f, 0x00) +           // speed-matched NORMAL (0.0 m/s) -> APPROACHING
            encodeTarget(4, 36, 9.2f, -1.0f, 0x00) +           // speed-matched HIGH (0.0 m/s) -> APPROACHING
            encodeTarget(5, 16, 9.5f, -1.0f, 0x00) +           // off-corridor LOW (0.0 m/s) -> NONE
            encodeTarget(6, 13, 9.5f, -1.0f, 0x00) +           // off-corridor LOW_STABLE (0.0 m/s) -> NONE
            encodeTarget(7, 4, 9.5f, -1.0f, 0x00) +            // UNKNOWN (0.0 m/s) -> NONE
            encodeTarget(8, 26, 14.0f, 1.8f, 0x01) +           // receding (-0.5 m/s, rawSpeedY=+1) -> NONE
            encodeTarget(9, 26, 14.0f, 1.8f, 0x06) +           // receding (-3.0 m/s, rawSpeedY=+6) -> NONE
            encodeTarget(10, 26, 0.0f, -2.5f, 0x00) +          // post-pass zero range -> NONE
            encodeTarget(11, 26, -2.1f, -2.8f, (-12).toByte()) + // post-pass negative range -> NONE
            encodeTarget(12, 26, 185.0f, -1.0f, (-20).toByte()) + // out of plausible range (> 180 m) -> NONE
            encodeTarget(13, 36, 35.0f, -2.0f, (-30).toByte(), lengthRaw = 32, widthRaw = 10) // genuine fast truck (8.0x2.5 m, 15.0 m/s)

        val targets = RadarV2PacketDecoder.parseV2ThreatPacket(payload)!!
        assertEquals(13, targets.size)

        // Target 1: 0x80 sentinel -> 0.0 m/s, null longitudinalSpeedMps, ThreatLevel.NONE
        assertEquals(0.0f, targets[0].approachSpeedMps, 0.001f)
        assertNull(targets[0].longitudinalSpeedMps)
        assertEquals(ThreatLevel.NONE, targets[0].threatLevel)

        // Targets 2-4: speed-matched active-corridor (NORMAL_STABLE, NORMAL, HIGH) -> APPROACHING @ 0.0 m/s
        for (idx in 1..3) {
            assertEquals(0.0f, targets[idx].approachSpeedMps, 0.001f)
            assertEquals(0.0f, targets[idx].longitudinalSpeedMps!!, 0.001f)
            assertEquals("Active-corridor speed-matched target idx=$idx must stay APPROACHING", ThreatLevel.APPROACHING, targets[idx].threatLevel)
        }

        // Targets 5-7: off-corridor LOW / LOW_STABLE / UNKNOWN at 0.0 m/s -> ThreatLevel.NONE
        for (idx in 4..6) {
            assertEquals("Non-active threat class idx=$idx must remain NONE", ThreatLevel.NONE, targets[idx].threatLevel)
        }

        // Targets 8-9: receding (rawSpeedY > 0) -> 0.0 m/s clamped, ThreatLevel.NONE
        for (idx in 7..8) {
            assertEquals(0.0f, targets[idx].approachSpeedMps, 0.001f)
            assertEquals("Receding target idx=$idx must decode NONE", ThreatLevel.NONE, targets[idx].threatLevel)
        }

        // Targets 10-12: post-pass (<= 0 m) and out-of-range (> 180 m) -> ThreatLevel.NONE
        assertEquals(ThreatLevel.NONE, targets[9].threatLevel)
        assertEquals(ThreatLevel.NONE, targets[10].threatLevel)
        assertEquals(ThreatLevel.NONE, targets[11].threatLevel)

        // Target 13: genuine fast truck -> FAST_APPROACHING
        assertEquals(15.0f, targets[12].approachSpeedMps, 0.001f)
        assertEquals(ThreatLevel.FAST_APPROACHING, targets[12].threatLevel)
        assertEquals(VehicleSizeCategory.TRUCK_OR_BUS, targets[12].vehicleSizeCategory)
    }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }

    @Test
    @Tst("TST-CON-030.3")
    fun testRearVue820RealCaptureWireSequences_postPassTailMaskedZeroLatAndTransientTruck() {
        var nowMs = 10_000L
        val aggregator = RadarWindowAggregator(clock = { nowMs }, turnStateProvider = { RiderTurnSnapshot() })

        // 1. Verbatim 2026-12-17_060455.radar_raw.csv.gz payloads for tid=169 (approach 39.2 -> 0.3 m + 12 post-pass NONE frames 0.0 -> -4.6 m)
        val tid169Payloads = listOf(
            "0210A910D3400C0000EF80", // seq=3601 rng=39.2, lat=21.1, spd=8.5
            "02DCA91057A8041007FA80", // seq=3666 rng=14.9, lat=8.7,  spd=3.0
            "02F8A91A1C58011007FC80", // seq=3719 rng=4.3,  lat=2.8,  spd=2.0
            "02DCA91A2360001007FC80", // seq=3734 rng=1.2,  lat=3.5,  spd=2.0
            "02ECA91A2340001007FC80", // seq=3735 rng=0.8,  lat=3.5,  spd=2.0
            "02FCA91A2430001007FC80", // seq=3736 rng=0.6,  lat=3.6,  spd=2.0
            "0200A91A2418001007FC80", // seq=3737 rng=0.3,  lat=3.6,  spd=2.0
            "0210A91A2500001007FA80", // seq=3738 rng=0.0,  lat=3.7,  spd=3.0 -> ThreatLevel.NONE
            "0220A91A25D8FF1007FA80", // seq=3739 rng=-0.5, lat=3.7,  spd=3.0 -> ThreatLevel.NONE
            "0230A91A25B8FF1007FA80", // seq=3740 rng=-0.9, lat=3.7,  spd=3.0 -> ThreatLevel.NONE
            "0240A91A25A0FF1007FA80", // seq=3741 rng=-1.2, lat=3.7,  spd=3.0 -> ThreatLevel.NONE
            "0250A91A2580FF1007FA80", // seq=3742 rng=-1.6, lat=3.7,  spd=3.0 -> ThreatLevel.NONE
            "0260A91A2558FF1007FA80", // seq=3743 rng=-2.1, lat=3.7,  spd=3.0 -> ThreatLevel.NONE
            "0270A91A2640FF1007FA80", // seq=3744 rng=-2.4, lat=3.8,  spd=3.0 -> ThreatLevel.NONE
            "0280A91A2628FF1007FA80", // seq=3745 rng=-2.7, lat=3.8,  spd=3.0 -> ThreatLevel.NONE
            "0290A91A2600FF1007FA80", // seq=3746 rng=-3.2, lat=3.8,  spd=3.0 -> ThreatLevel.NONE
            "02A0A91A27D8FE1007FA80", // seq=3748 rng=-3.7, lat=3.9,  spd=3.0 -> ThreatLevel.NONE
            "02B0A91A27B8FE1007FA80", // seq=3749 rng=-4.1, lat=3.9,  spd=3.0 -> ThreatLevel.NONE
            "02C0A91A2790FE1007FA80"  // seq=3750 rng=-4.6, lat=3.9,  spd=3.0 -> ThreatLevel.NONE
        )
        for ((idx, hex) in tid169Payloads.withIndex()) {
            val decoded = RadarV2PacketDecoder.parseV2ThreatPacket(hexToBytes(hex))!!
            assertEquals(1, decoded.size)
            val t = decoded[0]
            assertEquals(169, t.targetId)
            if (idx >= 7) {
                assertTrue("Post-pass frame $idx must decode <= 0.0 m", t.rangeMeters <= 0.0f)
                assertEquals("Post-pass frame $idx must decode ThreatLevel.NONE for live overlay", ThreatLevel.NONE, t.threatLevel)
                assertEquals(3.0f, t.approachSpeedMps, 0.01f)
            }
            aggregator.onTargetsUpdated(decoded, nowMs)
            nowMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList(), nowMs)
        nowMs += 1_250L
        val snap169 = aggregator.sampleAndResetWindow(nowMs)
        assertEquals("Verbatim tid=169 wire sequence must count strictly once", 1, aggregator.getVehicleCount())
        assertEquals("Verbatim tid=169 must latch rng=0.0 m passing-plane clearance (3.7 m)", 3.7, snap169.passingDistanceMeters!!, 0.05)

        // 2. Verbatim 2026-12-17_060455.radar_raw.csv.gz payloads for phantom tid=62 (4 far zero-dim HIGH -> LOW + masked 0x00 lateral)
        nowMs += 2_000L
        val tid62Payloads = listOf(
            "02F8D81A558F181007FD803E24146F170000B280", // seq=4065 rng=74.9, lat=-23.6, tc=36, w=0, l=0
            "020CD81A5A7F181007FD803E24141F160000B280", // seq=4066 rng=70.7, lat=-23.6, tc=36, w=0, l=0
            "021CD81A5F77181007FD803E24145F140000B280", // seq=4067 rng=65.1, lat=-23.6, tc=36, w=0, l=0
            "022CD81A6377181007FD803E2425BF130000B380", // seq=4069 rng=63.1, lat=-21.9, tc=36, w=0, l=0
            "023CD81A6877181007FD803E103597120000B680", // seq=4070 rng=59.4, lat=-20.3, tc=16, w=0, l=0
            "024CD81A6E77181007FD803E10486F110000B680", // seq=4071 rng=55.7, lat=-18.4, tc=16, w=0, l=0
            "025CD81A7B37181007FE803E1058AF0F0000B680", // seq=4072 rng=50.1, lat=-16.8, tc=16, w=0, l=0
            "026CD81A8437181007FE803E1066170F0000B680", // seq=4073 rng=48.2, lat=-15.4, tc=16, w=0, l=0
            "027CD81A903F181007FE803E1073EF0D1007B680", // seq=4074 rng=44.5, lat=-14.1, tc=16, w=1.75, l=4.0
            "028CD81A972F181007FE803E1081BF0C1007B680", // seq=4075 rng=40.7, lat=-12.7, tc=16, w=1.75, l=4.0
            "029CD81A9F17181007FE803E108F070B1007B680", // seq=4076 rng=35.2, lat=-11.3, tc=16, w=1.75, l=4.0
            "02ACD81AAA1F181007FE803E109D2F091007B680", // seq=4078 rng=29.3, lat=-9.9,  tc=16, w=1.75, l=4.0
            "02BCD81AB20F181007FE803E10A60F081007B680", // seq=4079 rng=25.7, lat=-9.0,  tc=16, w=1.75, l=4.0
            "02CCD81AB907181007FE803E10AAA7061007B680", // seq=4080 rng=21.2, lat=-8.6,  tc=16, w=1.75, l=4.0
            "02DCD81AC0C7171007FD803E10B107051007B680", // seq=4081 rng=16.0, lat=-7.9,  tc=16, w=1.75, l=4.0
            "02ECD81AC3A7171007FD803E1000D0031007B680", // seq=4082 rng=12.2, lat=0.0 (masked 0x00), w=1.75, l=4.0
            "02FCD81AC587171007FD803E1000A8021007B680", // seq=4083 rng=8.5,  lat=0.0 (masked 0x00), w=1.75, l=4.0
            "0200D81AC65F171007FD803E100090001007B680", // seq=4084 rng=1.8,  lat=0.0 (masked 0x00), w=1.75, l=4.0
            "0210D81AC657171007FD803E100030FF1007B680"  // seq=4085 rng=-2.6, lat=0.0 (masked 0x00), NONE
        )
        for ((idx, hex) in tid62Payloads.withIndex()) {
            val decoded = RadarV2PacketDecoder.parseV2ThreatPacket(hexToBytes(hex))!!
            val t62 = decoded.first { it.targetId == 62 }
            assertEquals("Phantom tid=62 frame $idx must decode ThreatLevel.NONE", ThreatLevel.NONE, t62.threatLevel)
            if (idx < 4) {
                assertEquals("Zero-dim tid=62 must NEVER classify as TRUCK_OR_BUS", VehicleSizeCategory.UNKNOWN_OR_LIGHT, t62.vehicleSizeCategory)
                assertEquals(0.0f, t62.vehicleWidthMeters!!, 0.001f)
                assertEquals(0.0f, t62.vehicleLengthMeters!!, 0.001f)
            } else if (idx >= 8) {
                assertEquals(VehicleSizeCategory.CAR, t62.vehicleSizeCategory)
                assertEquals(1.75f, t62.vehicleWidthMeters!!, 0.001f)
                assertEquals(4.0f, t62.vehicleLengthMeters!!, 0.001f)
            }
            if (idx >= 15) {
                assertEquals("Masked 0x00 byte decodes to 0.0f for raw fidelity", 0.0f, t62.lateralOffsetMeters!!, 0.001f)
            }
            aggregator.onTargetsUpdated(decoded, nowMs)
            nowMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList(), nowMs)
        nowMs += 1_250L
        val snap62 = aggregator.sampleAndResetWindow(nowMs)
        assertNull("Verbatim tid=62 masked 0.0 m frames must NOT latch RADAR_PASSING_DISTANCE_m", snap62.passingDistanceMeters)
        assertEquals("Verbatim tid=62 phantom must NOT increment RADAR_VEHICLE_COUNT (vehicle count must stay exactly 1 for real tid=169 only)", 1, aggregator.getVehicleCount())
        assertEquals("Verbatim tid=62 phantom must NOT increment RADAR_LARGE_VEHICLE_COUNT", 0, aggregator.getLargeVehicleCount())
    }

    @Test
    @Tst("TST-CON-030.3")
    fun testV2MultiFragmentContinuation_decodes20Byte0x00AndRejects11Byte0x00() {
        val cont20 = hexToBytes("00D8FA1ADE1F001007F480FB1AEA0F0C1007FB80") // seq=1030: tid=250 (0.3 m) + tid=251 (38.5 m)
        val final11 = hexToBytes("02D80A1AAED7241007F580")                    // seq=1031: tid=10 (117.8 m)
        val invalid11 = byteArrayOf(0x00, 0x00) + encodeTarget(1, 26, 40.0f, -1.2f, (-20).toByte())
        val status20 = hexToBytes("06D8FA1ADE1F001007F480FB1AEA0F0C1007FB80") // STATUS_BIT (0x04) set

        assertTrue("20-byte 0x00 fragment must be classified as continuation", RadarV2PacketDecoder.isV2ContinuationFrame(cont20))
        assertFalse("11-byte 0x02 final frame is not a continuation", RadarV2PacketDecoder.isV2ContinuationFrame(final11))
        assertFalse("11-byte 0x00 packet is not a valid continuation", RadarV2PacketDecoder.isV2ContinuationFrame(invalid11))
        assertFalse("Status-bit 0x06 packet must never be classified as continuation", RadarV2PacketDecoder.isV2ContinuationFrame(status20))
        assertFalse(RadarV2PacketDecoder.isV2ContinuationFrame(null))

        assertNull("Invalid 11-byte 0x00 0x00 packet must still return null", RadarV2PacketDecoder.parseV2ThreatPacket(invalid11))
        assertNull("Status-bit 20-byte packet must return null", RadarV2PacketDecoder.parseV2ThreatPacket(status20))

        // Replay verbatim 2026-12-16 3-target overlap (tid=250 crossing 10.8 -> 0.3 -> -2.8 m inside 00 xx fragments)
        var nowMs = 10_000L
        val aggregator = RadarWindowAggregator(clock = { nowMs }, turnStateProvider = { RiderTurnSnapshot() })
        val tid250Overlap = listOf(
            "0280FA108350100000FE80",                   // seq=831  rng=52.2
            "028CFA1AEB9F071007FC80FB1AE537121007FC80", // seq=955  rng=24.3
            "00B4FA1AED67031007F880FB109CFF0D1007FA80", // seq=993  rng=10.8 (00 xx continuation!)
            "02B40A1AEDAF280000F380",                   // seq=994  tid=10 final fragment
            "0058FA1AE4BF011007F780FB1AE8DF0C1007FB80", // seq=1013 rng=5.5
            "00B8FA1ADF7F001007F380FB1AE9370C1007FB80", // seq=1026 rng=1.5, lat=-3.3
            "00C8FA1ADE4F001007F480FB1AE91F0C1007FB80", // seq=1028 rng=0.9, lat=-3.4
            "00D8FA1ADE1F001007F480FB1AEA0F0C1007FB80", // seq=1030 rng=0.3, lat=-3.4
            "02D80A1AAED7241007F580",                   // seq=1031 tid=10 final fragment
            "00E8FA1ADDAFFF1007EF80FB1AEAE70B1007FB80", // seq=1033 rng=-1.1 (NONE)
            "00F8FA1ADD6FFF1007EE80FB1AE9B70B1007FB80", // seq=1035 rng=-1.9 (NONE)
            "000CFA1ADD27FF1007EE80FB1AE59F0B1007FB80"  // seq=1037 rng=-2.8 (NONE)
        )
        for (hex in tid250Overlap) {
            val decoded = RadarV2PacketDecoder.parseV2ThreatPacket(hexToBytes(hex))
            assertNotNull("Verbatim RearVue 820 payload $hex must decode", decoded)
            aggregator.onTargetsUpdated(decoded!!, nowMs)
            nowMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList(), nowMs)
        nowMs += 1_250L
        val snap = aggregator.sampleAndResetWindow(nowMs)
        assertEquals("tid=250 in 20-byte 0x00 continuation fragments must count strictly once", 1, aggregator.getVehicleCount())
        assertEquals("tid=250 passing clearance must match 3.4 m", 3.4, snap.passingDistanceMeters!!, 0.05)
    }

    @Test
    @Tst("TST-CON-030.3")
    fun testDecodeV2Packet_exposesSequenceByteAndContinuationFlags() {
        val cont = RadarV2PacketDecoder.decodeV2Packet(hexToBytes("00B4FA1AED67031007F880FB109CFF0D1007FA80"))
        assertNotNull(cont)
        assertEquals(0xB4, cont!!.sequenceByte)
        assertTrue(cont.isContinuation)
        assertFalse(cont.isFinal)
        assertEquals(2, cont.targets.size)
        assertEquals(250, cont.targets[0].targetId)
        assertEquals(10.8f, cont.targets[0].rangeMeters, 0.05f)
        assertEquals(251, cont.targets[1].targetId)
        assertEquals(44.7f, cont.targets[1].rangeMeters, 0.05f)

        val finalFrame = RadarV2PacketDecoder.decodeV2Packet(hexToBytes("02B40A1AEDAF280000F380"))
        assertNotNull(finalFrame)
        assertEquals(0xB4, finalFrame!!.sequenceByte)
        assertFalse(finalFrame.isContinuation)
        assertTrue(finalFrame.isFinal)
        assertEquals(listOf(10), finalFrame.targets.map { it.targetId })
        assertEquals(130.1f, finalFrame.targets[0].rangeMeters, 0.05f)

        val idle00 = RadarV2PacketDecoder.decodeV2Packet(byteArrayOf(0x02, 0x00))
        assertNotNull(idle00)
        assertEquals(0x00, idle00!!.sequenceByte)
        assertTrue(idle00.isFinal)
        assertTrue(idle00.targets.isEmpty())

        val idle90 = RadarV2PacketDecoder.decodeV2Packet(byteArrayOf(0x02, 0x90.toByte()))
        assertNotNull(idle90)
        assertEquals(0x90, idle90!!.sequenceByte)
        assertTrue(idle90.isFinal)
        assertTrue(idle90.targets.isEmpty())

        assertNull("6-byte status frame must decode to null", RadarV2PacketDecoder.decodeV2Packet(hexToBytes("06580500001D")))
        assertNull("Invalid 11-byte 0x00 frame must decode to null", RadarV2PacketDecoder.decodeV2Packet(byteArrayOf(0x00, 0x00) + encodeTarget(1, 26, 20f, -1f, (-10).toByte())))
        assertNull(RadarV2PacketDecoder.decodeV2Packet(null))
        assertNull(RadarV2PacketDecoder.decodeV2Packet(byteArrayOf(0x02)))
    }

    @Test
    @Tst("TST-CON-030.3")
    fun testV2ThreatClassEnumAndDimensionVehicleSize_decodesAuthentically() {
        assertEquals(RadarV2ThreatClass.HIGH, RadarV2ThreatClass.fromWireCode(36))
        assertEquals(RadarV2ThreatClass.NORMAL_STABLE, RadarV2ThreatClass.fromWireCode(26))
        assertEquals(RadarV2ThreatClass.NORMAL, RadarV2ThreatClass.fromWireCode(23))
        assertEquals(RadarV2ThreatClass.LOW, RadarV2ThreatClass.fromWireCode(16))
        assertEquals(RadarV2ThreatClass.LOW_STABLE, RadarV2ThreatClass.fromWireCode(13))
        assertEquals(RadarV2ThreatClass.UNKNOWN, RadarV2ThreatClass.fromWireCode(4))
        assertEquals(RadarV2ThreatClass.UNKNOWN, RadarV2ThreatClass.fromWireCode(99))

        val payload = byteArrayOf(0x02, 0x38) +
            // 0: Light 2.0 x 1.0 m with byte[1]=26 -> UNKNOWN_OR_LIGHT + APPROACHING
            encodeTarget(10, 26, 25.0f, -1.5f, (-12).toByte(), lengthRaw = 8, widthRaw = 4) +
            // 1: Light 2.0 x 1.0 m with byte[1]=23 -> UNKNOWN_OR_LIGHT + APPROACHING
            encodeTarget(11, 23, 18.0f, -1.0f, (-6).toByte(), lengthRaw = 8, widthRaw = 4) +
            // 2: Car 4.0 x 1.75 m with byte[1]=26 -> CAR + APPROACHING
            encodeTarget(12, 26, 40.0f, -2.0f, (-16).toByte(), lengthRaw = 16, widthRaw = 7) +
            // 3: Truck 6.0 x 2.0 m with byte[1]=26 -> TRUCK_OR_BUS + APPROACHING
            encodeTarget(13, 26, 55.0f, -2.2f, (-20).toByte(), lengthRaw = 24, widthRaw = 8) +
            // 4: Wide bus 4.5 x 2.25 m with byte[1]=36, 5 m/s -> TRUCK_OR_BUS + APPROACHING
            encodeTarget(14, 36, 35.0f, -2.0f, (-10).toByte(), lengthRaw = 18, widthRaw = 9) +
            // 5: Zero-dim in-corridor fast vehicle (byte[1]=36, lat=-2.0 m, 22 m/s) -> UNKNOWN_OR_LIGHT + FAST_APPROACHING
            encodeTarget(15, 36, 90.0f, -2.0f, (-44).toByte(), lengthRaw = 0, widthRaw = 0) +
            // 6: Zero-dim wide-lateral high-speed phantom (byte[1]=36, lat=-15.1 m, 15.0 m/s) -> UNKNOWN_OR_LIGHT + NONE
            encodeTarget(16, 36, 70.0f, -15.1f, (-30).toByte(), lengthRaw = 0, widthRaw = 0) +
            // 7: LOW (16) high-speed ghost (37 m/s) -> ThreatLevel.NONE
            encodeTarget(17, 16, 40.0f, -8.0f, (-74).toByte(), lengthRaw = 16, widthRaw = 7) +
            // 8: LOW_STABLE (13) -> ThreatLevel.NONE
            encodeTarget(18, 13, 30.0f, -3.0f, (-24).toByte(), lengthRaw = 16, widthRaw = 7) +
            // 9: UNKNOWN (4) -> ThreatLevel.NONE
            encodeTarget(19, 4, 20.0f, -2.0f, (-20).toByte(), lengthRaw = 16, widthRaw = 7)

        val targets = RadarV2PacketDecoder.parseV2ThreatPacket(payload)!!
        assertEquals(10, targets.size)
        assertEquals(VehicleSizeCategory.UNKNOWN_OR_LIGHT, targets[0].vehicleSizeCategory)
        assertEquals(ThreatLevel.APPROACHING, targets[0].threatLevel)
        assertEquals(VehicleSizeCategory.UNKNOWN_OR_LIGHT, targets[1].vehicleSizeCategory)
        assertEquals(ThreatLevel.APPROACHING, targets[1].threatLevel)
        assertEquals(VehicleSizeCategory.CAR, targets[2].vehicleSizeCategory)
        assertEquals(ThreatLevel.APPROACHING, targets[2].threatLevel)
        assertEquals(VehicleSizeCategory.TRUCK_OR_BUS, targets[3].vehicleSizeCategory)
        assertEquals(ThreatLevel.APPROACHING, targets[3].threatLevel)
        assertEquals(VehicleSizeCategory.TRUCK_OR_BUS, targets[4].vehicleSizeCategory)
        assertEquals(ThreatLevel.APPROACHING, targets[4].threatLevel)
        assertEquals(VehicleSizeCategory.UNKNOWN_OR_LIGHT, targets[5].vehicleSizeCategory)
        assertEquals(ThreatLevel.FAST_APPROACHING, targets[5].threatLevel)
        assertEquals(VehicleSizeCategory.UNKNOWN_OR_LIGHT, targets[6].vehicleSizeCategory)
        assertEquals(ThreatLevel.NONE, targets[6].threatLevel)
        assertEquals(ThreatLevel.NONE, targets[7].threatLevel)
        assertEquals(ThreatLevel.NONE, targets[8].threatLevel)
        assertEquals(ThreatLevel.NONE, targets[9].threatLevel)
    }

    @Test
    @Tst("TST-CON-030.3")
    fun testPhantomTrackFilter_suppressesWideLatSnapToZeroAndRecoversOnSmoothCorridorEntry() {
        val filter = RadarV2PhantomTrackFilter()

        // 1. Verbatim 2026-12-19_085437 tid=96 (40.5 m/s, 140.7 m -> 105.9 m over 860 ms, lat=-25.1 -> 0.0 m)
        val t96Start = RadarV2PacketDecoder.parseV2ThreatPacket(hexToBytes("029C602405FF2B0000AF80"))!!
        val t96Snap = RadarV2PacketDecoder.parseV2ThreatPacket(hexToBytes("020060240018210000AF80"))!!
        val f96a = filter.filterScan(t96Start, 10_000L)
        val f96b = filter.filterScan(t96Snap, 10_860L)
        assertTrue(f96a.liveDisplayTargets.isEmpty())
        assertTrue(f96b.liveDisplayTargets.isEmpty())
        assertEquals(ThreatLevel.NONE, f96b.aggregatorTargets.single().threatLevel)

        // 2. Verbatim 2026-12-19_085437 tid=251 (29.0 m/s, 78.4 m -> 46.8 m over 1,090 ms, lat=-28.2 -> 0.0 m + 4.0x1.75 dims)
        val t251Start = RadarV2PacketDecoder.parseV2ThreatPacket(hexToBytes("02C8FB24E686180000C680"))!!
        val t251Snap = RadarV2PacketDecoder.parseV2ThreatPacket(hexToBytes("025CFB2400A00E1007C680"))!!
        assertTrue(filter.filterScan(t251Start, 20_000L).liveDisplayTargets.isEmpty())
        val f251b = filter.filterScan(t251Snap, 21_090L)
        assertTrue(f251b.liveDisplayTargets.isEmpty())
        assertEquals(ThreatLevel.NONE, f251b.aggregatorTargets.single().threatLevel)

        // 3. Snap-unmask false recovery guard: -28.0 -> 0.0 -> -7.9 m MUST stay suppressed!
        val unmask = listOf(RadarTarget(251, 42.0f, 29.0f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -7.9f, vehicleWidthMeters = 1.75f, vehicleLengthMeters = 4.0f, vehicleSizeCategory = VehicleSizeCategory.CAR))
        assertTrue("Snap-unmask -28 -> 0.0 -> -7.9 m MUST NOT recover", filter.filterScan(unmask, 21_250L).liveDisplayTargets.isEmpty())

        // 4. Direct inward teleport guard: -25.0 -> -7.5 -> -7.4 m MUST stay suppressed!
        val tele0 = listOf(RadarTarget(70, 90.0f, 30.0f, ThreatLevel.NONE, lateralOffsetMeters = -25.0f, vehicleWidthMeters = 0.0f, vehicleLengthMeters = 0.0f))
        val tele1 = listOf(RadarTarget(70, 86.0f, 30.0f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -7.5f, vehicleWidthMeters = 1.75f, vehicleLengthMeters = 4.0f))
        val tele2 = listOf(RadarTarget(70, 82.0f, 30.0f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -7.4f, vehicleWidthMeters = 1.75f, vehicleLengthMeters = 4.0f))
        assertTrue(filter.filterScan(tele0, 30_000L).liveDisplayTargets.isEmpty())
        assertTrue("Teleport step 1 (-25 -> -7.5 m) MUST stay suppressed", filter.filterScan(tele1, 30_125L).liveDisplayTargets.isEmpty())
        assertTrue("Teleport step 2 (-7.4 m) MUST stay suppressed", filter.filterScan(tele2, 30_250L).liveDisplayTargets.isEmpty())

        // 5. Smooth inward curve recovery: -16.0 -> -13.0 -> -10.0 -> -7.5 m recovers cleanly
        val curve = listOf(-16.0f, -13.0f, -10.0f, -7.5f)
        for ((i, lat) in curve.withIndex()) {
            val t = listOf(RadarTarget(71, 80.0f - i * 3.0f, 20.0f, if (i == 0) ThreatLevel.NONE else ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = lat, vehicleWidthMeters = if (i == 0) 0.0f else 1.75f, vehicleLengthMeters = if (i == 0) 0.0f else 4.0f))
            val res = filter.filterScan(t, 40_000L + i * 125L)
            if (i < 3) assertTrue("Curve frame $i (lat=$lat) still off-corridor", res.liveDisplayTargets.isEmpty())
            else assertEquals("Smooth curve entering -7.5 m MUST recover", ThreatLevel.FAST_APPROACHING, res.liveDisplayTargets.single().threatLevel)
        }

        // 6. Genuine in-corridor fast car (lat=-2.0 m, len=0, wid=0) alerts on Frame 0
        val fastReal = listOf(RadarTarget(72, 120.0f, 25.0f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -2.0f, vehicleWidthMeters = 0.0f, vehicleLengthMeters = 0.0f))
        assertEquals(ThreatLevel.FAST_APPROACHING, filter.filterScan(fastReal, 50_000L).liveDisplayTargets.single().threatLevel)

        // 7. LOW(16) in-corridor NEVER latches everInCorridor: subsequent wide-lat -> 0.0 snap still suppresses
        val lowInLane = listOf(RadarTarget(73, 50.0f, 20.0f, ThreatLevel.NONE, lateralOffsetMeters = -2.0f, vehicleWidthMeters = 1.75f, vehicleLengthMeters = 4.0f))
        val wideAfterLow = listOf(RadarTarget(73, 47.0f, 25.0f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -18.0f, vehicleWidthMeters = 1.75f, vehicleLengthMeters = 4.0f))
        val snapAfterLow = listOf(RadarTarget(73, 44.0f, 25.0f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = 0.0f, vehicleWidthMeters = 1.75f, vehicleLengthMeters = 4.0f))
        assertTrue(filter.filterScan(lowInLane, 60_000L).liveDisplayTargets.isEmpty())
        filter.filterScan(wideAfterLow, 60_125L)
        assertTrue("LOW frame must NEVER latch everInCorridor", filter.filterScan(snapAfterLow, 60_250L).liveDisplayTargets.isEmpty())

        // 8. Bidirectional closer-range 8-bit tid reuse (135 -> 45 m in 600 ms) resets phantom; 40.5 m/s dropout (0.5-1.0 s) stays suppressed; TTL > 2000 ms resets
        val pFar = listOf(RadarTarget(80, 140.7f, 40.5f, ThreatLevel.NONE, lateralOffsetMeters = -25.1f, vehicleWidthMeters = 0.0f, vehicleLengthMeters = 0.0f))
        val pDrop500 = listOf(RadarTarget(80, 120.4f, 40.5f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = 0.0f, vehicleWidthMeters = 0.0f, vehicleLengthMeters = 0.0f))
        val pDrop1000 = listOf(RadarTarget(80, 79.9f, 40.5f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = 0.0f, vehicleWidthMeters = 0.0f, vehicleLengthMeters = 0.0f))
        assertTrue(filter.filterScan(pFar, 70_000L).liveDisplayTargets.isEmpty())
        assertTrue("40.5 m/s phantom across 500 ms dropout stays suppressed", filter.filterScan(pDrop500, 70_500L).liveDisplayTargets.isEmpty())
        assertTrue("40.5 m/s phantom across 1000 ms dropout stays suppressed", filter.filterScan(pDrop1000, 71_500L).liveDisplayTargets.isEmpty())

        // TTL expiry (> 2000 ms) clears stale phantom state on tid=80
        val realAfterTtl = listOf(RadarTarget(80, 60.0f, 10.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f, vehicleWidthMeters = 1.75f, vehicleLengthMeters = 4.0f))
        assertEquals(ThreatLevel.APPROACHING, filter.filterScan(realAfterTtl, 73_600L).liveDisplayTargets.single().threatLevel)

        // Closer-range reuse on tid=81: 135 m phantom -> 600 ms later real car at 45 m (delta 90 > max(25, 40)) -> alerts immediately!
        val pReuse = listOf(RadarTarget(81, 135.0f, 35.0f, ThreatLevel.NONE, lateralOffsetMeters = -24.0f, vehicleWidthMeters = 0.0f, vehicleLengthMeters = 0.0f))
        val realCloser = listOf(RadarTarget(81, 45.0f, 12.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.0f, vehicleWidthMeters = 1.75f, vehicleLengthMeters = 4.0f))
        assertTrue(filter.filterScan(pReuse, 80_000L).liveDisplayTargets.isEmpty())
        assertEquals("Closer-range 8-bit tid reuse MUST reset phantom state", ThreatLevel.APPROACHING, filter.filterScan(realCloser, 80_600L).liveDisplayTargets.single().threatLevel)

        // 9. Null & non-finite range/lateral safety (on active suppressed track)
        val nanRange = listOf(RadarTarget(90, Float.NaN, 12.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.0f))
        val nanRes = filter.filterScan(nanRange, 90_000L)
        assertTrue(nanRes.liveDisplayTargets.isEmpty())
        assertEquals(ThreatLevel.NONE, nanRes.aggregatorTargets.single().threatLevel)

        val supStart = listOf(RadarTarget(91, 90.0f, 29.0f, ThreatLevel.NONE, lateralOffsetMeters = -25.0f, vehicleWidthMeters = 0.0f, vehicleLengthMeters = 0.0f))
        val nullLatOnSuppressed = listOf(RadarTarget(91, 86.0f, 29.0f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = null))
        assertTrue(filter.filterScan(supStart, 90_100L).liveDisplayTargets.isEmpty())
        assertTrue("Null lateral on suppressed track must stay suppressed", filter.filterScan(nullLatOnSuppressed, 90_225L).liveDisplayTargets.isEmpty())
    }

    @Test
    @Tst("TST-CON-030.3")
    fun testRide20261217_suppressesPhantomTid62AndPreservesRealVehicles() {
        val stream = javaClass.classLoader!!.getResourceAsStream("fixtures/att10651_2026_12_17_radar_v2_raw.csv")
        assertNotNull("Compact 2026-12-17 V2 replay fixture must exist", stream)

        val reassembler = RadarV2ScanReassembler()
        val phantomFilter = RadarV2PhantomTrackFilter()
        var simTimeMs = 1_000L
        val aggregator = RadarWindowAggregator(clock = { simTimeMs }, turnStateProvider = { RiderTurnSnapshot() })

        val liveCounts = HashMap<Int, Int>()
        val fastCounts = HashMap<Int, Int>()
        val decodedSizes = HashMap<Int, MutableSet<VehicleSizeCategory>>()
        var tid169Clearance: Double? = null

        stream!!.bufferedReader().useLines { lines ->
            for (line in lines.drop(1)) {
                if (line.isBlank()) continue
                val parts = line.split(',')
                simTimeMs = 1_000L + parts[0].toLong()
                val decoded = RadarV2PacketDecoder.decodeV2Packet(hexToBytes(parts[2])) ?: continue
                for (t in decoded.targets) {
                    decodedSizes.getOrPut(t.targetId) { mutableSetOf() }.add(t.vehicleSizeCategory)
                }
                val reassembled = reassembler.onDecodedFrame(decoded, simTimeMs)
                for (scan in reassembled.completedScans) {
                    val filtered = phantomFilter.filterScan(scan, simTimeMs)
                    for (t in filtered.liveDisplayTargets) {
                        liveCounts[t.targetId] = (liveCounts[t.targetId] ?: 0) + 1
                        if (t.threatLevel == ThreatLevel.FAST_APPROACHING) {
                            fastCounts[t.targetId] = (fastCounts[t.targetId] ?: 0) + 1
                        }
                    }
                    aggregator.onTargetsUpdated(filtered.aggregatorTargets, simTimeMs)
                    val snap = aggregator.sampleAndResetWindow(simTimeMs)
                    if (snap.passingDistanceMeters != null && tid169Clearance == null) {
                        tid169Clearance = snap.passingDistanceMeters
                    }
                }
            }
        }
        simTimeMs += 2_000L
        aggregator.sampleAndResetWindow(simTimeMs)

        // Phantom tid=62: 0 live frames, 0 FAST_APPROACHING, never TRUCK_OR_BUS
        assertEquals("Phantom tid=62 MUST have 0 live overlay frames", 0, liveCounts[62] ?: 0)
        assertEquals("Phantom tid=62 MUST have 0 FAST_APPROACHING frames", 0, fastCounts[62] ?: 0)
        assertFalse("Phantom tid=62 MUST NEVER classify as TRUCK_OR_BUS", VehicleSizeCategory.TRUCK_OR_BUS in (decodedSizes[62] ?: emptySet()))

        // Real vehicles preserved
        assertTrue("Real passing car tid=169 must have live detection", (liveCounts[169] ?: 0) >= 60)
        assertTrue("Real car tid=209 must preserve in-corridor live detection", (liveCounts[209] ?: 0) >= 150)
        assertEquals("Diverging LOW(16) exit of tid=209 must emit 0 FAST_APPROACHING frames", 0, fastCounts[209] ?: 0)
        assertTrue("Real car tid=216 must preserve in-corridor live detection", (liveCounts[216] ?: 0) >= 250)
        assertTrue("Real car tid=85 must preserve live detection", (liveCounts[85] ?: 0) >= 15)
        assertTrue("Real car tid=109 must preserve live detection", (liveCounts[109] ?: 0) >= 10)
        assertEquals("Light 2.0x1.0 m tid=233 must decode strictly as UNKNOWN_OR_LIGHT", setOf(VehicleSizeCategory.UNKNOWN_OR_LIGHT), decodedSizes[233])
        assertEquals("Real passing car tid=169 must count cleanly without phantom tid=62", 1, aggregator.getVehicleCount())
        assertEquals("No large vehicles in 2026-12-17 ride", 0, aggregator.getLargeVehicleCount())
        assertEquals("Verbatim tid=169 must latch rng=0.0 m passing-plane clearance (3.7 m)", 3.7, tid169Clearance!!, 0.05)
    }

    @Test
    @Tst("TST-CON-030.3")
    fun testRide20261218_tid158AndTid165SpeedMatched_retainsClosestDistanceAndThreatCount() {
        val phantomFilter = RadarV2PhantomTrackFilter()
        var simTimeMs = 10_000L
        val aggregator = RadarWindowAggregator(clock = { simTimeMs }, turnStateProvider = { RiderTurnSnapshot() })

        // Verbatim 2026-12-18_060947.radar_raw.csv.gz frames: tid=158 trails at 9.0-9.7 m with rawSpeedY=0x00 while tid=165 approaches at 74.1-67.3 m
        val twoCarSequence = listOf(
            Pair(0L, "02C49E1AED07031007FF80A51AF72F171007FD80"),    // 06:11:19.600 tid=158 9.6 m @ 0.5 m/s, tid=165 74.1 m @ 1.5 m/s
            Pair(717L, "02089E1AEDFF021007FF80A51AEDE7161007FD80"),  // 06:11:20.317 tid=158 9.5 m @ 0.5 m/s, tid=165 73.2 m @ 1.5 m/s
            Pair(720L, "02189E1AEEFF0210070080A51AEDD7161007FD80"),  // 06:11:20.320 tid=158 9.5 m @ 0.0 m/s (speed-matched!)
            Pair(984L, "02389E1AEF070310070080A51AEBAF161007FD80"),  // 06:11:20.584 tid=158 9.6 m @ 0.0 m/s
            Pair(1264L, "02689E1AF3070310070080A51AF84F161007FC80"), // 06:11:20.864 tid=158 9.6 m @ 0.0 m/s, tid=165 71.3 m @ 2.0 m/s
            Pair(1530L, "02889E1AF40F0310070080A51A0220161007FC80"), // 06:11:21.130 tid=158 9.7 m @ 0.0 m/s, tid=165 70.8 m @ 2.0 m/s
            Pair(1793L, "02A89E1AF60F0310070080A51A14F8151007FC80"), // 06:11:21.393 tid=158 9.7 m @ 0.0 m/s, tid=165 70.3 m @ 2.0 m/s
            Pair(1982L, "02B89E1AF6D70210070080A51A1FE8151007FC80"), // 06:11:21.582 tid=158 9.0 m @ 0.0 m/s, tid=165 70.1 m @ 2.0 m/s
            Pair(2163L, "02D89E1AF4D70210070080A51A2CC8151007FB80"), // 06:11:21.763 tid=158 9.0 m @ 0.0 m/s, tid=165 69.7 m @ 2.5 m/s
            Pair(2429L, "02F89E1AF4DF0210070080A51A23A0151007FC80"), // 06:11:22.029 tid=158 9.1 m @ 0.0 m/s, tid=165 69.2 m @ 2.0 m/s
            Pair(2791L, "022C9E1AF0E7021007FF80A51A1950151007FC80")  // 06:11:22.391 tid=158 9.2 m @ 0.5 m/s, tid=165 68.2 m @ 2.0 m/s
        )
        for ((dt, hex) in twoCarSequence) {
            simTimeMs = 10_000L + dt
            val decoded = RadarV2PacketDecoder.parseV2ThreatPacket(hexToBytes(hex))!!
            val t158 = decoded.first { it.targetId == 158 }
            assertEquals("Speed-matched tid=158 at ${t158.rangeMeters} m must stay APPROACHING", ThreatLevel.APPROACHING, t158.threatLevel)
            val filtered = phantomFilter.filterScan(decoded, simTimeMs)
            assertEquals("Both tid=158 and tid=165 must remain in liveDisplayTargets", listOf(158, 165), filtered.liveDisplayTargets.map { it.targetId })
            aggregator.onTargetsUpdated(filtered.aggregatorTargets, simTimeMs)
            val snap = aggregator.sampleAndResetWindow(simTimeMs)
            assertTrue("Threat count must stay >= 2 while both cars are tracked", snap.threatCount >= 2)
            assertTrue("Closest distance must remain near tid=158 (9.0-9.7 m), not jump to 70.3 m (got ${snap.closestDistanceMeters})", snap.closestDistanceMeters!! in 9.0..9.7)
        }

        // Subsequent acceleration and overtake of tid=158 (continuous track 9.6 -> 4.6 -> -2.1 m @ 6.0 m/s) still counts strictly once
        val overtakeFrames = listOf(
            Pair(3592L, "028C9E1AE7070310070080A51A21B8141007FC80"), // rng=9.6, 0.0 m/s
            Pair(4406L, "02FC9E1AF3FF0210070080"),                   // rng=9.5, 0.0 m/s
            Pair(5304L, "02609E1AF4BF021007FD80"),                   // rng=8.7, 1.5 m/s
            Pair(6112L, "02D09E1AEF27021007FB80"),                   // rng=6.8, 2.5 m/s
            Pair(7021L, "02449E1AEC77011007FA80C617EECF080000FB80"), // rng=4.6, 3.0 m/s
            Pair(7284L, "02649E1AE71F011007F780C617EB77080000FB80"), // rng=3.5, 4.5 m/s
            Pair(7552L, "02849E1AE6D7001007F380C617E207091007FB80"), // rng=2.6, 6.5 m/s
            Pair(7732L, "00A49E1AE55F001007F480C617EEE7081007FA80"), // rng=1.1, 6.0 m/s
            Pair(8017L, "00C49E1AE50F001007F580C617EFA7081007FA80"), // rng=0.1, 5.5 m/s
            Pair(8199L, "00D49E1AE4DFFF1007F480C617ED7F081007FA80"), // rng=-0.5 -> NONE post-pass tail
            Pair(8464L, "00F49E1AE45FFF1007F480C617EB1F081007F980")  // rng=-2.1 -> NONE post-pass tail
        )
        for ((dt, hex) in overtakeFrames) {
            simTimeMs = 10_000L + dt
            val decoded = RadarV2PacketDecoder.parseV2ThreatPacket(hexToBytes(hex))!!
            val t158 = decoded.first { it.targetId == 158 }
            if (t158.rangeMeters <= 0.0f) {
                assertEquals("Post-pass negative range must stay ThreatLevel.NONE", ThreatLevel.NONE, t158.threatLevel)
            }
            val filtered = phantomFilter.filterScan(decoded, simTimeMs)
            aggregator.onTargetsUpdated(filtered.aggregatorTargets, simTimeMs)
        }
        simTimeMs += 125L
        aggregator.onTargetsUpdated(emptyList(), simTimeMs)
        simTimeMs += 1_300L
        aggregator.sampleAndResetWindow(simTimeMs)
        assertEquals("Overtaking tid=158 must count strictly once", 1, aggregator.getVehicleCount())
    }

    @Test
    @Tst("TST-CON-030.3")
    fun testRide20261218_tid203SpeedMatchedThenReceding_persistsWhileTrailingAndClearsOnRecede() {
        val phantomFilter = RadarV2PhantomTrackFilter()
        var simTimeMs = 20_000L
        val aggregator = RadarWindowAggregator(clock = { simTimeMs }, turnStateProvider = { RiderTurnSnapshot() })

        // Verbatim 2026-12-18_060947.radar_raw.csv.gz frames for tid=203: approach -> 12 s speed-matched (0.0 m/s) -> receding (rawSpeedY=+1..+3) -> exit at 15.1 m
        val approachFrames = listOf(
            Pair(0L, "02A4CB1AF2DF0E0000FA80"),     // 47.5 m @ 3.0 m/s
            Pair(8912L, "0218CB1AEC47061007FB80"),  // 20.0 m @ 2.5 m/s
            Pair(12689L, "02FCCB1AF4A7031007FE80")  // 11.6 m @ 1.0 m/s
        )
        val speedMatchedFrames = listOf(
            Pair(15762L, "0284CB1AF6970210070080"), // 06:11:43.095 8.2 m @ 0.0 m/s
            Pair(16921L, "02F4CB1AEEDF0210070080"), // 06:11:44.254 9.1 m @ 0.0 m/s
            Pair(17823L, "0288CB1AEDE70210070080"), // 06:11:45.156 9.2 m @ 0.0 m/s
            Pair(18554L, "02D8CB1AF0D70210070080"), // 06:11:45.887 9.0 m @ 0.0 m/s
            Pair(19449L, "025CCB1AEDEF0210070080"), // 06:11:46.782 9.3 m @ 0.0 m/s
            Pair(20441L, "02BCCB1AEBAF0210070080"), // 06:11:47.774 8.5 m @ 0.0 m/s
            Pair(21327L, "0230CB1AEFE70210070080"), // 06:11:48.660 9.2 m @ 0.0 m/s
            Pair(22134L, "02B0CB1AF4EF0210070080"), // 06:11:49.467 9.3 m @ 0.0 m/s
            Pair(23035L, "0214CB1AEDE70210070080"), // 06:11:50.368 9.2 m @ 0.0 m/s
            Pair(24124L, "02B4CB1AF1E70210070080"), // 06:11:51.457 9.2 m @ 0.0 m/s
            Pair(25288L, "0248CB1AF3FF0210070080"), // 06:11:52.621 9.5 m @ 0.0 m/s
            Pair(26546L, "02D8CB1A0BF80210070080"), // 06:11:53.879 9.5 m @ 0.0 m/s
            Pair(27268L, "023CCB1A16100310070080")  // 06:11:54.601 9.8 m @ 0.0 m/s
        )
        val recedingFrames = listOf(
            Pair(27634L, "027CCB1A1D080310070180"), // 06:11:54.967 9.7 m @ -0.5 m/s (rawSpeedY=+1)
            Pair(28891L, "0200CB1A2A700310070280"), // 06:11:56.224 11.0 m @ -1.0 m/s (rawSpeedY=+2)
            Pair(29711L, "0270CB1A2B080410070280"), // 06:11:57.044 12.9 m @ -1.0 m/s (rawSpeedY=+2)
            Pair(30692L, "02F0CB1A19680410070380")  // 06:11:58.025 14.1 m @ -1.5 m/s (rawSpeedY=+3)
        )

        for ((dt, hex) in approachFrames) {
            simTimeMs = 20_000L + dt
            val filtered = phantomFilter.filterScan(RadarV2PacketDecoder.parseV2ThreatPacket(hexToBytes(hex))!!, simTimeMs)
            aggregator.onTargetsUpdated(filtered.aggregatorTargets, simTimeMs)
        }
        for ((dt, hex) in speedMatchedFrames) {
            simTimeMs = 20_000L + dt
            val decoded = RadarV2PacketDecoder.parseV2ThreatPacket(hexToBytes(hex))!!
            assertEquals("Speed-matched tid=203 must stay APPROACHING", ThreatLevel.APPROACHING, decoded.single().threatLevel)
            assertEquals(0.0f, decoded.single().approachSpeedMps, 0.001f)
            val filtered = phantomFilter.filterScan(decoded, simTimeMs)
            assertEquals("Speed-matched tid=203 must stay visible in liveDisplayTargets", listOf(203), filtered.liveDisplayTargets.map { it.targetId })
            aggregator.onTargetsUpdated(filtered.aggregatorTargets, simTimeMs)
            val snap = aggregator.sampleAndResetWindow(simTimeMs)
            assertEquals("RADAR_THREAT_COUNT must stay 1 while tid=203 trails at 0.0 m/s", 1, snap.threatCount)
            assertTrue("RADAR_CLOSEST_DISTANCE_m must remain ~8-10 m (got ${snap.closestDistanceMeters})", snap.closestDistanceMeters!! in 8.0..10.0)
        }
        for ((idx, pair) in recedingFrames.withIndex()) {
            val (dt, hex) = pair
            simTimeMs = 20_000L + dt
            val decoded = RadarV2PacketDecoder.parseV2ThreatPacket(hexToBytes(hex))!!
            assertEquals("Receding tid=203 (rawSpeedY > 0) must decode ThreatLevel.NONE", ThreatLevel.NONE, decoded.single().threatLevel)
            assertEquals(0.0f, decoded.single().approachSpeedMps, 0.001f)
            val filtered = phantomFilter.filterScan(decoded, simTimeMs)
            assertEquals("aggregatorTargets must stay raw ThreatLevel.NONE on receding tid=203", ThreatLevel.NONE, filtered.aggregatorTargets.single().threatLevel)
            // Chesterton's Fence (ATT-10850 / REQ-CON-030.3.6): brief mild receding (+1/+2 within <= 2,000 ms & <= +3.0 m)
            // bridges live display, then expires cleanly once sustained receding exceeds 2,000 ms (idx=2) or rawSpeedY >= +3 (idx=3).
            if (idx < 2) {
                assertEquals("Brief mild receding blip idx=$idx within 2s close pacing grace bridges live display", ThreatLevel.APPROACHING, filtered.liveDisplayTargets.single().threatLevel)
            } else {
                assertTrue("Sustained/strong receding tid=203 idx=$idx must clear from liveDisplayTargets", filtered.liveDisplayTargets.isEmpty())
            }
            aggregator.onTargetsUpdated(filtered.aggregatorTargets, simTimeMs)
        }
        simTimeMs += 125L
        aggregator.onTargetsUpdated(emptyList(), simTimeMs)
        simTimeMs += 1_300L
        val finalSnap = aggregator.sampleAndResetWindow(simTimeMs)
        assertEquals("Non-passing speed-matched tid=203 must NOT increment RADAR_VEHICLE_COUNT", 0, aggregator.getVehicleCount())
        assertNull("Non-passing tid=203 must NOT latch RADAR_PASSING_DISTANCE_m", finalSnap.passingDistanceMeters)
    }

    @Test
    @Tst("TST-CON-030.3")
    fun testRide20261222_preservesClosePacingRoundaboutLowAndSuppressesPostTurnSnapsAndClutter() {
        val stream = javaClass.classLoader!!.getResourceAsStream("fixtures/att10850_2026_12_22_radar_v2_raw.csv")
        assertNotNull("Compact 2026-12-22_074337 V2 replay fixture must exist", stream)

        var currentTurn = RiderTurnSnapshot()
        var simTimeMs = 1_000L
        val reassembler = RadarV2ScanReassembler()
        val phantomFilter = RadarV2PhantomTrackFilter(turnStateProvider = { currentTurn })
        val leg4Aggregator = RadarWindowAggregator(clock = { simTimeMs }, turnStateProvider = { currentTurn })

        var tid207RoundaboutLowTotal = 0
        var tid207RoundaboutLowBridged = 0
        var tid207RoundaboutLowAggPromoted = 0
        var tid207PacingFrames = 0
        var tid207PacingDrops = 0
        var tid207PacingAggPromoted = 0
        var tid113PostSnapLive = 0
        var tid113PostSnapCount = 0
        var tid213PostSnapLive = 0
        var tid213PostSnapCount = 0
        var clutterLowBridged = 0
        var tid160Total = 0
        var tid160Live = 0
        var tid160Clearance: Double? = null
        var lastLeg4Ms = 0L
        var lastLeg4Turn = RiderTurnSnapshot()

        stream!!.bufferedReader().useLines { lines ->
            for (line in lines.drop(1)) {
                if (line.isBlank()) continue
                val parts = line.split(',')
                simTimeMs = 1_000L + parts[0].toLong()
                val cet = parts[2]
                val payloadHex = parts[3]
                currentTurn = RiderTurnSnapshot(
                    absHeadingDeltaRad = Math.toRadians(parts[4].toDouble()),
                    absSustainedYawRateRadPs = parts[5].toDouble()
                )
                val decoded = RadarV2PacketDecoder.decodeV2Packet(hexToBytes(payloadHex)) ?: continue
                val reassembled = reassembler.onDecodedFrame(decoded, simTimeMs)
                for (scan in reassembled.completedScans) {
                    val filtered = phantomFilter.filterScan(scan, simTimeMs)
                    val liveById = filtered.liveDisplayTargets.associateBy { it.targetId }
                    val aggById = filtered.aggregatorTargets.associateBy { it.targetId }

                    for (raw in scan) {
                        val live = liveById[raw.targetId]
                        val agg = aggById[raw.targetId]!!
                        if (raw.targetId == 207 && cet in "07:46:38.600".."07:46:40.600" && raw.wireThreatClass == RadarV2ThreatClass.LOW) {
                            tid207RoundaboutLowTotal++
                            if (live?.threatLevel == ThreatLevel.APPROACHING) tid207RoundaboutLowBridged++
                            if (agg.threatLevel != ThreatLevel.NONE) tid207RoundaboutLowAggPromoted++
                        }
                        if (raw.targetId == 207 && cet in "07:47:00.000".."07:47:07.900") {
                            tid207PacingFrames++
                            if (live == null || live.threatLevel != ThreatLevel.APPROACHING) tid207PacingDrops++
                            if ((raw.rawWireSpeedY ?: 0) > 0 && agg.threatLevel != ThreatLevel.NONE) tid207PacingAggPromoted++
                        }
                        if (raw.targetId == 113 && cet >= "07:47:08.337") {
                            tid113PostSnapCount++
                            if (live != null) tid113PostSnapLive++
                            assertEquals("Post-turn snap tid=113 must be NONE in aggregatorTargets", ThreatLevel.NONE, agg.threatLevel)
                        }
                        if (raw.targetId == 213 && cet >= "07:56:32.938") {
                            tid213PostSnapCount++
                            if (live != null) tid213PostSnapLive++
                            assertEquals("Post-turn snap tid=213 must be NONE in aggregatorTargets", ThreatLevel.NONE, agg.threatLevel)
                        }
                        if (raw.targetId in setOf(78, 80, 205) && raw.wireThreatClass == RadarV2ThreatClass.LOW && live != null) {
                            clutterLowBridged++
                        }
                        if (raw.targetId == 160) {
                            tid160Total++
                            if (live != null) tid160Live++
                        }
                    }

                    if (cet >= "07:55:50.000" && cet <= "07:56:08.000") {
                        lastLeg4Ms = simTimeMs
                        lastLeg4Turn = currentTurn
                        leg4Aggregator.onTargetsUpdated(filtered.aggregatorTargets, simTimeMs)
                        val snap = leg4Aggregator.sampleAndResetWindow(simTimeMs)
                        if (snap.passingDistanceMeters != null && tid160Clearance == null) {
                            tid160Clearance = snap.passingDistanceMeters
                        }
                    }
                }
            }
        }
        // Flush Leg 4 tid=160 pass completion under its 07:56:08 straight-road turn state (not the later 07:56:33 sharp turn)
        val flushMs = lastLeg4Ms + 1_300L
        currentTurn = lastLeg4Turn
        leg4Aggregator.onTargetsUpdated(emptyList(), flushMs)
        val leg4Snap = leg4Aggregator.sampleAndResetWindow(flushMs)
        if (leg4Snap.passingDistanceMeters != null && tid160Clearance == null) {
            tid160Clearance = leg4Snap.passingDistanceMeters
        }

        // Criterion 2: Roundabout 0x10 bridge for established tid=207 vs clutter tid=78/80/205
        assertEquals("Verbatim tid=207 roundabout fixture must contain all 16 LOW frames", 16, tid207RoundaboutLowTotal)
        assertEquals("All 16 tid=207 roundabout LOW frames must bridge to APPROACHING in liveDisplayTargets", 16, tid207RoundaboutLowBridged)
        assertEquals("Roundabout LOW bridge must NEVER promote aggregatorTargets", 0, tid207RoundaboutLowAggPromoted)
        assertEquals("Clutter tid=78/80/205 LOW frames must NEVER be bridged", 0, clutterLowBridged)

        // Criterion 1: Close pacing continuity for tid=207 during 07:47:00-07:47:07
        assertTrue("Verbatim tid=207 pacing window must include >= 50 frames", tid207PacingFrames >= 50)
        assertEquals("tid=207 must suffer 0 liveDisplayTargets dropouts during 07:47:00-07:47:07 pacing", 0, tid207PacingDrops)
        assertEquals("Close pacing mild-receding bridge must NEVER promote aggregatorTargets", 0, tid207PacingAggPromoted)

        // Criterion 3: Post-turn masked lat=0.0 snap suppression for tid=113 & bonus tid=213
        assertEquals("Verbatim tid=113 post-snap burst has 11 frames", 11, tid113PostSnapCount)
        assertEquals("tid=113 post-turn masked lat=0.0 snap must emit 0 live overlay frames", 0, tid113PostSnapLive)
        assertEquals("Verbatim tid=213 post-snap burst has 3 frames", 3, tid213PostSnapCount)
        assertEquals("tid=213 post-turn masked lat=0.0 snap must emit 0 live overlay frames", 0, tid213PostSnapLive)

        // Criterion 4: Leg 4 tid=160 authentic overtake preserved cleanly
        assertEquals("Leg 4 tid=160 fixture must contain all 128 frames", 128, tid160Total)
        assertEquals("Leg 4 tid=160 must remain continuously visible across all 128 frames", 128, tid160Live)
        assertEquals("Leg 4 tid=160 authentic overtake must count strictly once", 1, leg4Aggregator.getVehicleCount())
        assertTrue("Leg 4 tid=160 passing clearance must match ~3.0 m (got $tid160Clearance)", tid160Clearance != null && tid160Clearance in 2.7..3.3)
    }

    @Test
    @Tst("TST-CON-030.3")
    fun testPhantomTrackFilter_closePacingRoundaboutLowAndPostTurnSnapBoundariesAndAntiRelatch() {
        var turn = RiderTurnSnapshot()
        val filter = RadarV2PhantomTrackFilter(turnStateProvider = { turn })

        fun mkTarget(
            id: Int, rangeM: Float, latM: Float?, cls: RadarV2ThreatClass, rawY: Int?,
            threat: ThreatLevel = if (cls.isActiveCorridorThreat && rawY != null && rawY <= 0 && rangeM > 0f) ThreatLevel.APPROACHING else ThreatLevel.NONE
        ) = RadarTarget(
            targetId = id, rangeMeters = rangeM,
            approachSpeedMps = if (rawY != null && rawY < 0) -rawY * 0.5f else 0.0f,
            threatLevel = threat, lateralOffsetMeters = latM,
            vehicleWidthMeters = 1.75f, vehicleLengthMeters = 4.0f,
            vehicleSizeCategory = VehicleSizeCategory.CAR,
            wireThreatClass = cls, rawWireSpeedY = rawY
        )

        // 1. Close pacing grace expiry (2,000 ms) + anti-re-latch + genuine active recovery + range-growth/strong-recede guards
        var t = 10_000L
        assertEquals(ThreatLevel.APPROACHING, filter.filterScan(listOf(mkTarget(1, 18.0f, -1.0f, RadarV2ThreatClass.HIGH, 0)), t).liveDisplayTargets.single().threatLevel)
        // Mild receding +1 at +1,900 ms still bridged; aggregator stays NONE
        val p1 = filter.filterScan(listOf(mkTarget(1, 18.8f, -1.0f, RadarV2ThreatClass.HIGH, 1)), t + 100L)
        assertEquals(ThreatLevel.APPROACHING, p1.liveDisplayTargets.single().threatLevel)
        assertEquals(ThreatLevel.NONE, p1.aggregatorTargets.single().threatLevel)
        assertEquals(ThreatLevel.APPROACHING, filter.filterScan(listOf(mkTarget(1, 19.5f, -1.0f, RadarV2ThreatClass.HIGH, 2)), t + 2_000L).liveDisplayTargets.single().threatLevel)
        // Past 2,000 ms (t + 2,200 ms -> dt = 2,100 ms > 2,000 ms): expires and MUST NOT re-latch on subsequent +1 frames!
        assertTrue("Past 2,000 ms pacing grace must expire", filter.filterScan(listOf(mkTarget(1, 19.6f, -1.0f, RadarV2ThreatClass.HIGH, 1)), t + 2_200L).liveDisplayTargets.isEmpty())
        assertTrue("Expired pacing bridge must NOT re-latch on continued +1", filter.filterScan(listOf(mkTarget(1, 19.6f, -1.0f, RadarV2ThreatClass.HIGH, 1)), t + 2_325L).liveDisplayTargets.isEmpty())
        // Genuine active frame (rawY=0) clears block so a new brief blip can bridge again
        assertEquals(ThreatLevel.APPROACHING, filter.filterScan(listOf(mkTarget(1, 19.6f, -1.0f, RadarV2ThreatClass.HIGH, 0)), t + 2_450L).liveDisplayTargets.single().threatLevel)
        assertEquals(ThreatLevel.APPROACHING, filter.filterScan(listOf(mkTarget(1, 20.0f, -1.0f, RadarV2ThreatClass.HIGH, 1)), t + 2_575L).liveDisplayTargets.single().threatLevel)
        // Strong receding rawY=+3 immediately drops AND blocks re-latch on +2 without active return
        assertTrue(filter.filterScan(listOf(mkTarget(1, 20.5f, -1.0f, RadarV2ThreatClass.HIGH, 3)), t + 2_700L).liveDisplayTargets.isEmpty())
        assertTrue("After rawY=+3 strong receding, +2 must NOT re-latch", filter.filterScan(listOf(mkTarget(1, 20.5f, -1.0f, RadarV2ThreatClass.HIGH, 2)), t + 2_825L).liveDisplayTargets.isEmpty())
        // Range growth > +3.0 m expires cleanly
        assertEquals(ThreatLevel.APPROACHING, filter.filterScan(listOf(mkTarget(1, 18.0f, -1.0f, RadarV2ThreatClass.HIGH, 0)), t + 3_000L).liveDisplayTargets.single().threatLevel)
        assertEquals(ThreatLevel.APPROACHING, filter.filterScan(listOf(mkTarget(1, 18.0f, -1.0f, RadarV2ThreatClass.HIGH, 1)), t + 3_125L).liveDisplayTargets.single().threatLevel)
        assertTrue("Range growth > +3.0 m must expire pacing bridge", filter.filterScan(listOf(mkTarget(1, 21.2f, -1.0f, RadarV2ThreatClass.HIGH, 1)), t + 3_250L).liveDisplayTargets.isEmpty())
        // Distant (> 30 m) and never-active mild receding targets stay NONE
        assertEquals(ThreatLevel.APPROACHING, filter.filterScan(listOf(mkTarget(2, 31.0f, -1.0f, RadarV2ThreatClass.NORMAL_STABLE, 0)), t).liveDisplayTargets.single().threatLevel)
        assertTrue("Distant > 30 m receding must stay NONE", filter.filterScan(listOf(mkTarget(2, 31.0f, -1.0f, RadarV2ThreatClass.NORMAL_STABLE, 1)), t + 125L).liveDisplayTargets.isEmpty())
        assertTrue("Never-active close receding must stay NONE", filter.filterScan(listOf(mkTarget(3, 15.0f, -1.0f, RadarV2ThreatClass.HIGH, 1)), t).liveDisplayTargets.isEmpty())

        // 2. Roundabout 0x10 bridge: maturity, close-lane non-zero gating, straight-entry anti-re-latch, coast & total expiry, NaN turn guard
        t = 30_000L
        // Track 10: only 15 active frames (< 16) -> MUST NOT bridge 0x10 even during turn
        turn = RiderTurnSnapshot(absHeadingDeltaRad = Math.toRadians(22.0), absSustainedYawRateRadPs = 0.25)
        repeat(15) { i -> filter.filterScan(listOf(mkTarget(10, 18.0f, -1.0f, RadarV2ThreatClass.HIGH, -2)), t + i * 125L) }
        assertTrue("Track with < 16 active frames must NOT bridge 0x10", filter.filterScan(listOf(mkTarget(10, 18.0f, -6.5f, RadarV2ThreatClass.LOW, -2)), t + 15 * 125L).liveDisplayTargets.isEmpty())

        // Track 11: 20 active frames at lat=3.0 m (never <= 2.5 m close lane) -> MUST NOT bridge 0x10
        repeat(20) { i -> filter.filterScan(listOf(mkTarget(11, 18.0f, 3.0f, RadarV2ThreatClass.HIGH, -2)), t + i * 125L) }
        assertTrue("Track never inside <= 2.5 m close lane must NOT bridge 0x10", filter.filterScan(listOf(mkTarget(11, 18.0f, 6.5f, RadarV2ThreatClass.LOW, -2)), t + 20 * 125L).liveDisplayTargets.isEmpty())

        // Track 12: 16 active frames at lat=0.0 m (masked zero, never non-zero close lane) -> MUST NOT bridge 0x10
        repeat(16) { i -> filter.filterScan(listOf(mkTarget(12, 18.0f, 0.0f, RadarV2ThreatClass.HIGH, -2)), t + i * 125L) }
        assertTrue("Masked 0.0 m frames must NOT latch everInCloseLane", filter.filterScan(listOf(mkTarget(12, 18.0f, -6.0f, RadarV2ThreatClass.LOW, -2)), t + 16 * 125L).liveDisplayTargets.isEmpty())

        // Track 13: mature close-lane track enters 0x10 on STRAIGHT road -> blocked, and MUST NOT latch if rider turns 200 ms later
        t = 50_000L
        turn = RiderTurnSnapshot(0.0, 0.0)
        repeat(18) { i -> filter.filterScan(listOf(mkTarget(13, 18.0f, -1.0f, RadarV2ThreatClass.HIGH, -2)), t + i * 125L) }
        t += 18 * 125L
        assertTrue("Straight-road 0x10 must NOT bridge", filter.filterScan(listOf(mkTarget(13, 18.0f, -7.0f, RadarV2ThreatClass.LOW, -2)), t).liveDisplayTargets.isEmpty())
        turn = RiderTurnSnapshot(absHeadingDeltaRad = Math.toRadians(30.0), absSustainedYawRateRadPs = 0.30)
        assertTrue("Straight-entered 0x10 must NOT re-latch when turn starts later", filter.filterScan(listOf(mkTarget(13, 18.0f, -7.0f, RadarV2ThreatClass.LOW, -2)), t + 200L).liveDisplayTargets.isEmpty())

        // Track 14: mature close-lane track enters 0x10 during active turn -> bridges across <= 1,000 ms straight coast, expires > 1,000 ms coast without re-latching!
        t = 70_000L
        turn = RiderTurnSnapshot(absHeadingDeltaRad = Math.toRadians(22.0), absSustainedYawRateRadPs = 0.25)
        repeat(16) { i -> filter.filterScan(listOf(mkTarget(14, 18.0f, -1.0f, RadarV2ThreatClass.HIGH, -2)), t + i * 125L) }
        t += 16 * 125L
        val b0 = filter.filterScan(listOf(mkTarget(14, 18.0f, -7.5f, RadarV2ThreatClass.LOW, -2)), t)
        assertEquals(ThreatLevel.APPROACHING, b0.liveDisplayTargets.single().threatLevel)
        assertEquals(ThreatLevel.NONE, b0.aggregatorTargets.single().threatLevel)
        // Straight coast at +900 ms still bridged, > 1,000 ms (+1,100 ms) expires and does NOT re-latch even if turn resumes!
        turn = RiderTurnSnapshot(0.0, 0.0)
        assertEquals(ThreatLevel.APPROACHING, filter.filterScan(listOf(mkTarget(14, 18.5f, -7.2f, RadarV2ThreatClass.LOW, 0)), t + 900L).liveDisplayTargets.single().threatLevel)
        assertTrue("Post-turn straight coast > 1,000 ms must expire 0x10 bridge", filter.filterScan(listOf(mkTarget(14, 18.6f, -7.0f, RadarV2ThreatClass.LOW, 0)), t + 1_100L).liveDisplayTargets.isEmpty())
        turn = RiderTurnSnapshot(absHeadingDeltaRad = Math.toRadians(30.0), absSustainedYawRateRadPs = 0.35)
        assertTrue("Expired 0x10 bridge must NOT re-latch when turn resumes", filter.filterScan(listOf(mkTarget(14, 18.6f, -7.0f, RadarV2ThreatClass.LOW, 0)), t + 1_225L).liveDisplayTargets.isEmpty())
        // NaN RiderTurnSnapshot fails closed
        turn = RiderTurnSnapshot(Double.NaN, Double.POSITIVE_INFINITY)
        filter.filterScan(listOf(mkTarget(14, 18.0f, -1.0f, RadarV2ThreatClass.HIGH, -2)), t + 1_350L)
        assertTrue("Non-finite RiderTurnSnapshot must fail closed", filter.filterScan(listOf(mkTarget(14, 18.0f, -7.0f, RadarV2ThreatClass.LOW, -2)), t + 1_475L).liveDisplayTargets.isEmpty())

        // 3. Post-turn masked lat=0.0 snap guard: straight center-lane preserved; sharp-turn distant off-axis suppressed & recovers cleanly post-turn
        t = 100_000L
        turn = RiderTurnSnapshot(0.0, 0.0)
        // Straight road lat=0.0 center-lane car -> unaffected
        filter.filterScan(listOf(mkTarget(20, 60.0f, -6.0f, RadarV2ThreatClass.NORMAL_STABLE, -12)), t)
        assertEquals("Straight-road lat=0.0 without sharp turn must NOT be suppressed", ThreatLevel.APPROACHING, filter.filterScan(listOf(mkTarget(20, 58.0f, 0.0f, RadarV2ThreatClass.NORMAL_STABLE, -12)), t + 125L).liveDisplayTargets.single().threatLevel)
        // Distant (50 m) track WITH prior everInCorridor=true swings off-axis (-6.0 m) then snaps to 0.0 m during sharp turn -> suppressed across masked 0.0 frames even after turn ends, recovers on post-turn non-zero in-corridor unmask
        filter.filterScan(listOf(mkTarget(21, 55.0f, -0.5f, RadarV2ThreatClass.NORMAL_STABLE, -12)), t)
        filter.filterScan(listOf(mkTarget(21, 52.0f, -6.0f, RadarV2ThreatClass.NORMAL_STABLE, -12)), t + 125L)
        turn = RiderTurnSnapshot(absHeadingDeltaRad = Math.toRadians(30.0), absSustainedYawRateRadPs = 0.40)
        val snapRes = filter.filterScan(listOf(mkTarget(21, 50.0f, 0.0f, RadarV2ThreatClass.NORMAL_STABLE, -12)), t + 250L)
        assertTrue("Post-turn distant off-axis -> 0.0 m snap must suppress live overlay", snapRes.liveDisplayTargets.isEmpty())
        assertEquals("Post-turn snap must suppress aggregatorTargets too", ThreatLevel.NONE, snapRes.aggregatorTargets.single().threatLevel)
        turn = RiderTurnSnapshot(0.0, 0.0)
        assertTrue("Subsequent masked 0.0 m frames must stay suppressed after turn ends", filter.filterScan(listOf(mkTarget(21, 48.0f, 0.0f, RadarV2ThreatClass.NORMAL_STABLE, -12)), t + 375L).liveDisplayTargets.isEmpty())
        assertEquals("Post-turn non-zero in-corridor unmask recovers cleanly once straight", ThreatLevel.APPROACHING, filter.filterScan(listOf(mkTarget(21, 46.0f, -1.5f, RadarV2ThreatClass.NORMAL_STABLE, -12)), t + 500L).liveDisplayTargets.single().threatLevel)
    }
}
