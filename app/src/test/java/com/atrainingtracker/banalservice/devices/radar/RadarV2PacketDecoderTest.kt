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
}
