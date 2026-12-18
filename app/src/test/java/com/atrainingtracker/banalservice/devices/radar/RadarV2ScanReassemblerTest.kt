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
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM verification suite for [RadarV2ScanReassembler] covering sequence-keyed `0x00` + `0x02`
 * atomic multi-fragment reassembly, fail-safe flush conditions, and verbatim 46-frame `2026-12-16_060629`
 * `seq=993..1038` RearVue 820 replay (`REQ-CON-030.3.3`–`.3.4`, `TST-CON-030.3`).
 */
class RadarV2ScanReassemblerTest {

    private data class RawV2Frame(val seq: Int, val tMs: Long, val hex: String)

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }

    private fun target(id: Int, rangeM: Float, speedMps: Float = 5.0f, latM: Float = -2.0f): RadarTarget =
        RadarTarget(
            targetId = id,
            rangeMeters = rangeM,
            approachSpeedMps = speedMps,
            threatLevel = if (rangeM > 0f && speedMps > 0f) ThreatLevel.APPROACHING else ThreatLevel.NONE,
            lateralOffsetMeters = latM
        )

    @Test
    @Tst("TST-CON-030.3")
    fun testReassembler_mergesMatchingContinuationAndFinalAtomically() {
        val reassembler = RadarV2ScanReassembler()

        // 1. 3-target pair: 00 B4 ([250, 251]) + 1 ms -> 02 B4 ([10]) -> single atomic [250, 251, 10]
        val f1 = RadarV2PacketDecoder.decodeV2Packet(hexToBytes("00B4FA1AED67031007F880FB109CFF0D1007FA80"))!!
        val f2 = RadarV2PacketDecoder.decodeV2Packet(hexToBytes("02B40A1AEDAF280000F380"))!!
        val r1 = reassembler.onDecodedFrame(f1, 1_000L)
        assertTrue("Continuation frame must buffer without emitting half-scan", r1.completedScans.isEmpty())
        assertTrue(r1.hasPending)
        assertEquals(RadarV2ScanReassembler.REASSEMBLY_TIMEOUT_MS, r1.pendingRemainingMs)
        assertTrue(reassembler.hasPendingFragment())

        val r2 = reassembler.onDecodedFrame(f2, 1_001L)
        assertEquals(1, r2.completedScans.size)
        assertEquals(listOf(250, 251, 10), r2.completedScans[0].map { it.targetId })
        assertFalse(r2.hasPending)
        assertFalse(reassembler.hasPendingFragment())

        // 2. Real +33 ms BLE connection-interval gap (seq=1024 -> 1025, b1=0xA8) still merges atomically
        val gapCont = RadarV2PacketDecoder.decodeV2Packet(hexToBytes("00A8FA1ADFCF001007F380FB1AEA570C1007FB80"))!!
        val gapFinal = RadarV2PacketDecoder.decodeV2Packet(hexToBytes("02A80A1ACE9F251007F580"))!!
        assertTrue(reassembler.onDecodedFrame(gapCont, 2_000L).completedScans.isEmpty())
        val gapMerged = reassembler.onDecodedFrame(gapFinal, 2_033L)
        assertEquals(1, gapMerged.completedScans.size)
        assertEquals(listOf(250, 251, 10), gapMerged.completedScans[0].map { it.targetId })

        // 3. 3-fragment 5-target scan (00 10 + 00 10 + 02 10) + duplicate targetId replacement & bounded timeout
        val m1 = reassembler.onDecodedFrame(RadarV2DecodedFrame(0x10, true, listOf(target(1, 10f), target(2, 20f))), 3_000L)
        assertTrue(m1.completedScans.isEmpty())
        val m2 = reassembler.onDecodedFrame(RadarV2DecodedFrame(0x10, true, listOf(target(3, 30f), target(4, 40f))), 3_015L)
        assertTrue(m2.completedScans.isEmpty())
        assertEquals("Second continuation must not extend initial timeout deadline", 65L, m2.pendingRemainingMs)
        val m3 = reassembler.onDecodedFrame(RadarV2DecodedFrame(0x10, false, listOf(target(2, 19.5f), target(5, 50f))), 3_020L)
        assertEquals(1, m3.completedScans.size)
        assertEquals(listOf(1, 2, 3, 4, 5), m3.completedScans[0].map { it.targetId })
        assertEquals(19.5f, m3.completedScans[0][1].rangeMeters, 0.001f)

        // 4. MAX_PENDING_FRAGMENTS (4) memory cap flushes safely on 5th continuation with same sequenceByte
        for (i in 0 until RadarV2ScanReassembler.MAX_PENDING_FRAGMENTS) {
            val res = reassembler.onDecodedFrame(RadarV2DecodedFrame(0x22, true, listOf(target(10 + i, 20f + i))), 4_000L + i)
            assertTrue(res.completedScans.isEmpty())
        }
        val capped = reassembler.onDecodedFrame(RadarV2DecodedFrame(0x22, true, listOf(target(99, 60f))), 4_010L)
        assertEquals("5th continuation exceeding MAX_PENDING_FRAGMENTS must flush prior 4", 1, capped.completedScans.size)
        assertEquals(listOf(10, 11, 12, 13), capped.completedScans[0].map { it.targetId })
        assertTrue(capped.hasPending)
    }

    @Test
    @Tst("TST-CON-030.3")
    fun testReassembler_flushesOnSequenceChangeIdleHeartbeatAndTimeout() {
        val reassembler = RadarV2ScanReassembler()

        // 1. Sequence-byte change when 02 B4 is dropped -> newer 02 C4 flushes [250, 251] first then emits [10]
        reassembler.onDecodedFrame(RadarV2DecodedFrame(0xB4, true, listOf(target(250, 8f), target(251, 40f))), 1_000L)
        val onNewFinal = reassembler.onDecodedFrame(RadarV2DecodedFrame(0xC4, false, listOf(target(10, 110f))), 1_050L)
        assertEquals(2, onNewFinal.completedScans.size)
        assertEquals(listOf(250, 251), onNewFinal.completedScans[0].map { it.targetId })
        assertEquals(listOf(10), onNewFinal.completedScans[1].map { it.targetId })
        assertFalse(onNewFinal.hasPending)

        // 2. Sequence-byte change into newer 00 D4 -> flushes old 00 C4 and buffers 00 D4
        reassembler.onDecodedFrame(RadarV2DecodedFrame(0xC4, true, listOf(target(250, 6f))), 2_000L)
        val onNewCont = reassembler.onDecodedFrame(RadarV2DecodedFrame(0xD4, true, listOf(target(250, 5f))), 2_040L)
        assertEquals(1, onNewCont.completedScans.size)
        assertEquals(6f, onNewCont.completedScans[0][0].rangeMeters, 0.001f)
        assertTrue(onNewCont.hasPending)
        reassembler.reset()

        // 3. Idle heartbeat 02 00 colliding with pending sequenceByte == 0x00 MUST flush threats THEN emit emptyList
        reassembler.onDecodedFrame(RadarV2DecodedFrame(0x00, true, listOf(target(250, 3f), target(251, 35f))), 3_000L)
        val onIdleCollision = reassembler.onDecodedFrame(RadarV2DecodedFrame(0x00, false, emptyList()), 3_010L)
        assertEquals(2, onIdleCollision.completedScans.size)
        assertEquals(listOf(250, 251), onIdleCollision.completedScans[0].map { it.targetId })
        assertTrue("All-clear idle heartbeat must still emit emptyList after flushing pending", onIdleCollision.completedScans[1].isEmpty())
        assertFalse(onIdleCollision.hasPending)

        // 4. Bounded 80 ms timeout + stale timer non-flush immunity
        reassembler.onDecodedFrame(RadarV2DecodedFrame(0xE8, true, listOf(target(250, 2f), target(251, 30f))), 4_000L)
        val early = reassembler.flushIfExpired(4_040L)
        assertTrue("Stale/early timer firing at 40 ms must NOT flush prematurely", early.completedScans.isEmpty())
        assertTrue(early.hasPending)
        assertEquals(40L, early.pendingRemainingMs)

        val expired = reassembler.flushIfExpired(4_000L + RadarV2ScanReassembler.REASSEMBLY_TIMEOUT_MS)
        assertEquals(1, expired.completedScans.size)
        assertEquals(listOf(250, 251), expired.completedScans[0].map { it.targetId })
        assertFalse(expired.hasPending)
        assertTrue(reassembler.flushIfExpired(4_200L).completedScans.isEmpty())

        // 5. Backward clock jump flushes safely; reset() clears pending cleanly
        reassembler.onDecodedFrame(RadarV2DecodedFrame(0xF8, true, listOf(target(250, 1f))), 5_000L)
        val backward = reassembler.flushIfExpired(4_900L)
        assertEquals(1, backward.completedScans.size)
        assertFalse(backward.hasPending)

        reassembler.onDecodedFrame(RadarV2DecodedFrame(0x0C, true, listOf(target(250, 0.5f))), 6_000L)
        assertTrue(reassembler.hasPendingFragment())
        reassembler.reset()
        assertFalse(reassembler.hasPendingFragment())
        assertTrue(reassembler.flushIfExpired(7_000L).completedScans.isEmpty())
    }

    @Test
    @Tst("TST-CON-030.3")
    fun testRide20261216_seq993To1038Replay_zeroDroppedFragmentsAndZeroSpuriousAbsences() {
        // All 46 verbatim wire frames (seq=993..1038) from 2026-12-16_060629.radar_raw.csv.gz:
        // 22 paired 0x00 continuation + 0x02 final scans (incl. +33 ms BLE gap at seq=1024->1025)
        // + 2 interleaved 6-byte status frames (seq=1015, seq=1032).
        val rawFrames = listOf(
            RawV2Frame(993, 115_283L, "00B4FA1AED67031007F880FB109CFF0D1007FA80"),
            RawV2Frame(994, 115_284L, "02B40A1AEDAF280000F380"),
            RawV2Frame(995, 115_435L, "00C4FA1AEA17031007F780FB1AAAE70D1007FA80"),
            RawV2Frame(996, 115_435L, "02C40A1AED67280000F380"),
            RawV2Frame(997, 115_500L, "00D4FA1AE9F7021007F780FB1AB4E70D1007FB80"),
            RawV2Frame(998, 115_501L, "02D40A1AEC17280000F480"),
            RawV2Frame(999, 115_649L, "00E4FA1AE8DF021007F880FB1ABCDF0D1007FB80"),
            RawV2Frame(1000, 115_649L, "02E40A1AEBD7270000F480"),
            RawV2Frame(1001, 115_799L, "00F4FA1AE9AF021007F780FB1AC4AF0D1007FB80"),
            RawV2Frame(1002, 115_800L, "02F40A1AEBA7270000F480"),
            RawV2Frame(1003, 116_094L, "0008FA1AEB7F021007F880FB1ACE8F0D1007FB80"),
            RawV2Frame(1004, 116_095L, "02080A1AF667270000F480"),
            RawV2Frame(1005, 116_095L, "0018FA1AEC5F021007F780FB1AD6770D1007FB80"),
            RawV2Frame(1006, 116_095L, "02180A1A0030270000F480"),
            RawV2Frame(1007, 116_166L, "0028FA1AEB37021007F780FB1ADD570D1007FB80"),
            RawV2Frame(1008, 116_167L, "02280A1A0AF8260000F480"),
            RawV2Frame(1009, 116_249L, "0038FA1AE8F7011007F680FB1AE53F0D1007FB80"),
            RawV2Frame(1010, 116_250L, "02380A1AF597260000F580"),
            RawV2Frame(1011, 116_398L, "0048FA1AE6DF011007F780FB1AE7070D1007FA80"),
            RawV2Frame(1012, 116_399L, "02480A1A00D8261007F480"),
            RawV2Frame(1013, 116_696L, "0058FA1AE4BF011007F780FB1AE8DF0C1007FB80"),
            RawV2Frame(1014, 116_697L, "02580A1AF6B7261007F480"),
            RawV2Frame(1015, 116_697L, "06580500001D"),
            RawV2Frame(1016, 116_698L, "0068FA1AE39F011007F580FB1AE9C70C1007FB80"),
            RawV2Frame(1017, 116_701L, "02680A1AE987261007F580"),
            RawV2Frame(1018, 116_783L, "0078FA1AE25F011007F680FB1AE98F0C1007FB80"),
            RawV2Frame(1019, 116_784L, "02780A1ADE47261007F580"),
            RawV2Frame(1020, 116_932L, "0088FA1AE137011007F580FB1AE9870C1007FB80"),
            RawV2Frame(1021, 116_933L, "02880A1AD80F261007F580"),
            RawV2Frame(1022, 116_996L, "0098FA1AE007011007F480FB1AE97F0C1007FB80"),
            RawV2Frame(1023, 116_997L, "02980A1AD3DF251007F580"),
            RawV2Frame(1024, 117_146L, "00A8FA1ADFCF001007F380FB1AEA570C1007FB80"),
            RawV2Frame(1025, 117_179L, "02A80A1ACE9F251007F580"),
            RawV2Frame(1026, 117_301L, "00B8FA1ADF7F001007F380FB1AE9370C1007FB80"),
            RawV2Frame(1027, 117_301L, "02B80A1AC147251007F580"),
            RawV2Frame(1028, 117_381L, "00C8FA1ADE4F001007F480FB1AE91F0C1007FB80"),
            RawV2Frame(1029, 117_382L, "02C80A1AB717251007F580"),
            RawV2Frame(1030, 117_529L, "00D8FA1ADE1F001007F480FB1AEA0F0C1007FB80"),
            RawV2Frame(1031, 117_530L, "02D80A1AAED7241007F580"),
            RawV2Frame(1032, 117_530L, "06D80500001C"),
            RawV2Frame(1033, 117_667L, "00E8FA1ADDAFFF1007EF80FB1AEAE70B1007FB80"),
            RawV2Frame(1034, 117_668L, "02E80A1AA077241007F580"),
            RawV2Frame(1035, 117_739L, "00F8FA1ADD6FFF1007EE80FB1AE9B70B1007FB80"),
            RawV2Frame(1036, 117_741L, "02F80A1A9B4F241007F580"),
            RawV2Frame(1037, 117_970L, "000CFA1ADD27FF1007EE80FB1AE59F0B1007FB80"),
            RawV2Frame(1038, 117_971L, "020C0A1A971F241007F580")
        )

        val reassembler = RadarV2ScanReassembler()
        var simTimeMs = 115_283L
        val aggregator = RadarWindowAggregator(clock = { simTimeMs }, turnStateProvider = { RiderTurnSnapshot() })
        val emittedScans = mutableListOf<List<RadarTarget>>()
        var decodedContinuations = 0
        var statusFrames = 0
        var maxThreatCountObserved = 0

        for (raw in rawFrames) {
            simTimeMs = raw.tMs
            val bytes = hexToBytes(raw.hex)
            if (RadarV2PacketDecoder.isV2StatusFrame(bytes)) {
                statusFrames++
                continue
            }
            val decoded = RadarV2PacketDecoder.decodeV2Packet(bytes)
            assertNotNull("Verbatim RearVue frame seq=${raw.seq} must decode", decoded)
            if (decoded!!.isContinuation) decodedContinuations++
            val res = reassembler.onDecodedFrame(decoded, simTimeMs)
            for (scan in res.completedScans) {
                emittedScans.add(scan)
                aggregator.onTargetsUpdated(scan, simTimeMs)
                val snap = aggregator.sampleAndResetWindow(simTimeMs)
                if (snap.threatCount > maxThreatCountObserved) maxThreatCountObserved = snap.threatCount
            }
        }

        assertEquals("All 22/22 0x00 continuation frames must decode", 22, decodedContinuations)
        assertEquals("Both interleaved 6-byte status frames must be recognized", 2, statusFrames)
        assertFalse("No dangling continuation buffer should remain after seq=1038", reassembler.hasPendingFragment())
        assertEquals("22 paired scans must emit exactly 22 atomic frames (0 split flicker)", 22, emittedScans.size)
        for ((idx, scan) in emittedScans.withIndex()) {
            assertEquals(
                "Atomic scan #$idx must continuously expose all 3 targets [250, 251, 10] with 0 spurious absences",
                listOf(250, 251, 10),
                scan.map { it.targetId }
            )
        }
        assertEquals(10.8f, emittedScans.first()[0].rangeMeters, 0.05f)
        assertEquals(-2.8f, emittedScans.last()[0].rangeMeters, 0.05f)
        assertEquals("Reassembled 3-target scan must report RADAR_THREAT_COUNT == 3", 3, maxThreatCountObserved)
        assertEquals("Zero spurious mid-overlap vehicle count increments", 0, aggregator.getVehicleCount())
    }
}
