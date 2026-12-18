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
import org.junit.Test

/**
 * Unit verification suite for [RadarV2PacketDecoder] (`REQ-CON-030.3.1`–`.3.3`, `TST-CON-030.3`).
 */
class RadarV2PacketDecoderTest {

    private fun encodeTarget(
        targetId: Int,
        targetClass: Int,
        rangeMeters: Float,
        lateralMeters: Float,
        rawSpeedY: Byte,
        rawSpeedX: Byte = 0x80.toByte()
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
            16, 8, rawSpeedY, rawSpeedX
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
    fun testSpeedYSentinelAndStationaryRecedingClutter_decodeAsThreatNone() {
        val payload = byteArrayOf(0x02, 0x38) +
            encodeTarget(1, 26, 12.0f, -1.5f, 0x80.toByte()) + // 0x80 unknown sentinel (previously +64 m/s!)
            encodeTarget(2, 26, 9.7f, -1.1f, 0x00) +           // stationary / parked (speedY == 0)
            encodeTarget(3, 26, 14.0f, 1.8f, 0x06) +           // receding (speedY == +3.0 m/s)
            encodeTarget(4, 26, 185.0f, -1.0f, (-20).toByte()) + // out of plausible range (> 180 m)
            encodeTarget(5, 36, 35.0f, -2.0f, (-30).toByte())    // genuine fast truck (15.0 m/s)

        val targets = RadarV2PacketDecoder.parseV2ThreatPacket(payload)!!
        assertEquals(5, targets.size)

        // Target 1: 0x80 sentinel -> 0.0 m/s, null longitudinalSpeedMps, ThreatLevel.NONE
        assertEquals(0.0f, targets[0].approachSpeedMps, 0.001f)
        assertNull(targets[0].longitudinalSpeedMps)
        assertEquals(ThreatLevel.NONE, targets[0].threatLevel)

        // Target 2: stationary -> ThreatLevel.NONE
        assertEquals(0.0f, targets[1].approachSpeedMps, 0.001f)
        assertEquals(ThreatLevel.NONE, targets[1].threatLevel)

        // Target 3: receding -> ThreatLevel.NONE
        assertEquals(0.0f, targets[2].approachSpeedMps, 0.001f)
        assertEquals(ThreatLevel.NONE, targets[2].threatLevel)

        // Target 4: out of range (> 180 m) -> ThreatLevel.NONE
        assertEquals(ThreatLevel.NONE, targets[3].threatLevel)

        // Target 5: genuine fast truck -> FAST_APPROACHING
        assertEquals(15.0f, targets[4].approachSpeedMps, 0.001f)
        assertEquals(ThreatLevel.FAST_APPROACHING, targets[4].threatLevel)
        assertEquals(VehicleSizeCategory.TRUCK_OR_BUS, targets[4].vehicleSizeCategory)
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
        assertEquals(3.6, snap169.passingDistanceMeters!!, 0.05)

        // 2. Verbatim 2026-12-17_060455.radar_raw.csv.gz payloads for tid=62 (4 far zero-dim TRUCK_OR_BUS -> car dims + masked 0x00 lateral)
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
            if (idx < 4) {
                assertEquals(VehicleSizeCategory.TRUCK_OR_BUS, t62.vehicleSizeCategory)
                assertEquals(0.0f, t62.vehicleWidthMeters!!, 0.001f)
                assertEquals(0.0f, t62.vehicleLengthMeters!!, 0.001f)
            } else if (idx >= 8) {
                assertEquals(1.75f, t62.vehicleWidthMeters!!, 0.001f)
                assertEquals(4.0f, t62.vehicleLengthMeters!!, 0.001f)
            }
            if (idx >= 15) {
                assertEquals("Masked 0x00 byte decodes to 0.0f for live centerline continuity", 0.0f, t62.lateralOffsetMeters!!, 0.001f)
            }
            aggregator.onTargetsUpdated(decoded, nowMs)
            nowMs += 125L
        }
        aggregator.onTargetsUpdated(emptyList(), nowMs)
        nowMs += 1_250L
        val snap62 = aggregator.sampleAndResetWindow(nowMs)
        assertNull("Verbatim tid=62 masked 0.0 m frames must NOT latch RADAR_PASSING_DISTANCE_m", snap62.passingDistanceMeters)
        assertEquals("Verbatim tid=62 transient far TRUCK_OR_BUS must NOT increment RADAR_LARGE_VEHICLE_COUNT", 0, aggregator.getLargeVehicleCount())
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
}
