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

package com.atrainingtracker.banalservice.devices.raw

import android.content.Context
import com.atrainingtracker.banalservice.devices.radar.LaneState
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.devices.radar.VehicleSizeCategory
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Pure-JVM unit tests for [RadarRawTelemetryRecorder], [RadarRawTelemetryRow], and
 * [RadarRawMetadata] (`REQ-EXP-056.1`, `REQ-EXP-056.2`, `REQ-EXP-056.4`, `ATT-10547`).
 */
class RadarRawTelemetryRecorderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var filesDir: File
    private lateinit var mockContext: Context

    @Before
    fun setUp() {
        filesDir = tempFolder.newFolder("app_files")
        mockContext = mockk(relaxed = true)
        every { mockContext.filesDir } returns filesDir
        RadarRawTelemetryRecorder.stopActiveSession()
        RadarRawTelemetryRecorder.setEnabledOverrideForTest(null)
        RadarRawTelemetryRecorder.elapsedRealtimeNanosProvider = { 123_456_789_000L }
        RadarRawTelemetryRecorder.wallClockMsProvider = { 1_760_000_000_000L }
    }

    @After
    fun tearDown() {
        RadarRawTelemetryRecorder.stopActiveSession()
        RadarRawTelemetryRecorder.setActiveRecorderForTest(null)
        RadarRawTelemetryRecorder.setEnabledOverrideForTest(null)
        RadarRawTelemetryRecorder.registerDrainingLatchForTest("race_session", null)
        RadarRawTelemetryRecorder.registerDrainingLatchForTest("race_other", null)
        RadarRawTelemetryRecorder.resetClockProvidersForTest()
    }

    private fun readDecompressedLines(gzipFile: File): List<String> {
        return FileInputStream(gzipFile).use { fis ->
            GZIPInputStream(fis).bufferedReader(StandardCharsets.UTF_8).readLines()
        }
    }

    @Test
    @Tst("TST-EXP-056.1")
    fun disabledPreference_createsZeroFilesAndZeroSessions() {
        RadarRawTelemetryRecorder.setEnabledOverrideForTest(false)

        val started = RadarRawTelemetryRecorder.startActiveSession(mockContext, "2026-12-14_100000", 1L)
        val resumed = RadarRawTelemetryRecorder.resumeOrStartActiveSession(mockContext, "2026-12-14_100000", 1L)

        assertNull(started)
        assertNull(resumed)
        assertFalse(RadarRawTelemetryRecorder.isRecordingActive())

        val nsProviderCalls = AtomicInteger(0)
        RadarRawTelemetryRecorder.elapsedRealtimeNanosProvider = {
            nsProviderCalls.incrementAndGet()
            999L
        }
        RadarRawTelemetryRecorder.recordBleV2Frame("AA:BB:CC:DD:EE:FF", byteArrayOf(0x02, 0x00), emptyList())
        RadarRawTelemetryRecorder.recordBleV1Frame("AA:BB:CC:DD:EE:FF", byteArrayOf(0x02), emptyList())
        RadarRawTelemetryRecorder.recordAntPlusFrame(12345, ByteArray(8), emptyList())

        assertEquals("Inactive recorder must never invoke timestamp provider", 0, nsProviderCalls.get())
        val rawDir = File(filesDir, RadarRawTelemetryRecorder.RAW_SENSOR_DIR)
        assertFalse("raw_sensor directory must not be created when disabled", rawDir.exists())
    }

    @Test
    @Tst("TST-EXP-056.1")
    fun enabledSessionWithZeroFrames_discardsCleanlyWithoutCreatingFiles() {
        RadarRawTelemetryRecorder.setEnabledOverrideForTest(true)
        val rec = RadarRawTelemetryRecorder.startActiveSession(mockContext, "2026-12-14_100500", 2L)
        assertNotNull(rec)
        assertTrue(RadarRawTelemetryRecorder.isRecordingActive())

        RadarRawTelemetryRecorder.stopActiveSession()

        assertFalse(RadarRawTelemetryRecorder.isRecordingActive())
        assertFalse(rec!!.getTargetFile().exists())
        assertFalse(rec.getTempFile().exists())
        assertEquals(0L, rec.getWrittenRowCount())
    }

    @Test
    @Tst("TST-EXP-056.1")
    fun boundedChannelBackpressure_dropsOldestWithoutBlockingAndCountsDroppedFrames() = runBlocking {
        val gate = CountDownLatch(1)
        val enteredFirstRow = CountDownLatch(1)
        val target = File(tempFolder.newFolder("bp"), "burst.radar_raw.csv.gz")
        val recorder = RadarRawTelemetryRecorder(
            targetFile = target,
            metadata = RadarRawMetadata(appVersion = "5.0.0", deviceModel = "Pixel", sportId = 1L, sessionStartTimeMs = 1000L),
            ioDispatcher = Dispatchers.IO,
            channelCapacity = 4,
            onBeforeDrainRow = {
                enteredFirstRow.countDown()
                gate.await(2, TimeUnit.SECONDS)
            }
        )
        recorder.start()
        try {
            recorder.recordFrame(1L, 1000L, RadarRawProtocol.BLE_V2, "AA:BB", byteArrayOf(0x02, 0x00), emptyList())
            assertTrue(enteredFirstRow.await(2, TimeUnit.SECONDS))

            for (i in 2..20) {
                recorder.recordFrame(i.toLong(), 1000L + i, RadarRawProtocol.BLE_V2, "AA:BB", byteArrayOf(0x02, 0x00), emptyList())
            }
        } finally {
            gate.countDown()
        }

        assertTrue(recorder.stopBlocking(5_000L))
        assertTrue(recorder.isStopped())
        assertTrue("Overflow must drop oldest rows (dropped=${recorder.getDroppedFrameCount()})", recorder.getDroppedFrameCount() > 0L)
        assertTrue(target.exists())
        assertFalse(recorder.getTempFile().exists())
        val lines = readDecompressedLines(target)
        assertTrue(lines.first().startsWith(RadarRawMetadata.METADATA_PREFIX))
        assertEquals(RadarRawTelemetryRow.CSV_HEADER, lines[1])
        assertEquals(20L, recorder.getWrittenRowCount() + recorder.getDroppedFrameCount())
    }

    @Test
    @Tst("TST-EXP-056.1")
    fun relaxedMockContextWithBlankFilesDir_returnsNullSafely() {
        val blankFile = mockk<File>(relaxed = true)
        every { blankFile.path } returns ""
        val blankContext = mockk<Context>(relaxed = true)
        every { blankContext.filesDir } returns blankFile
        RadarRawTelemetryRecorder.setEnabledOverrideForTest(true)

        assertNull(RadarRawTelemetryRecorder.getRawSensorDir(blankContext))
        assertNull(RadarRawTelemetryRecorder.startActiveSession(blankContext, "2026-12-14_101000", 1L))
    }

    @Test
    @Tst("TST-EXP-056.2")
    fun schemaMetadataHexAndRowCsvRoundTrip_validatesAndRejectsMalformedRows() {
        val meta = RadarRawMetadata(
            schemaVersion = 1,
            appVersion = "5.0.0-dev",
            deviceModel = "Google \"Pixel\" 10",
            sportId = 7L,
            sessionStartTimeMs = 1_760_000_123_456L
        )
        val parsedMeta = RadarRawMetadata.parseHeaderLine(meta.toHeaderLine())
        assertEquals(meta, parsedMeta)
        assertNull(RadarRawMetadata.parseHeaderLine("not metadata"))

        assertEquals("000A7FFF", RadarRawTelemetryRow.bytesToHex(byteArrayOf(0x00, 0x0A, 0x7F, 0xFF.toByte())))
        assertEquals("AA:BBCC", RadarRawTelemetryRow.sanitizeSourceId("AA:BB,CC\r\n"))
        assertEquals("AA:BB:CC", RadarRawTelemetryRow.sanitizeSourceId("AA:BB,:CC\u0007\r\n"))

        val target = RadarTarget(
            targetId = 3,
            rangeMeters = 42.5f,
            approachSpeedMps = 16.5f,
            threatLevel = ThreatLevel.FAST_APPROACHING,
            lateralOffsetMeters = -1.4f,
            longitudinalSpeedMps = 16.5f,
            lateralSpeedMps = 0.5f,
            vehicleWidthMeters = 2.25f,
            vehicleLengthMeters = 8.5f,
            vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS,
            laneState = LaneState.CHANGING_LANE
        )
        val row = RadarRawTelemetryRow.fromTarget(
            frame = RadarRawFrameHeader(
                elapsedRealtimeNs = 555_000_000L,
                epochMs = 1_760_000_000_555L,
                frameSeq = 9L,
                protocol = RadarRawProtocol.BLE_V2,
                sourceId = "11:22:33:44:55:66",
                payloadHex = "02000324"
            ),
            targetCount = 2,
            targetIndex = 0,
            target = target
        )
        val csv = row.toCsvLine()
        assertEquals(row, RadarRawTelemetryRow.fromCsvLine(csv))

        val overriddenCsv = row.toCsvLine(frameSeqOverride = 19L)
        assertEquals(19L, RadarRawTelemetryRow.fromCsvLine(overriddenCsv)?.frameSeq)

        val empty = RadarRawTelemetryRow.emptyFrame(
            elapsedRealtimeNs = 600_000_000L,
            epochMs = 1_760_000_000_600L,
            frameSeq = 10L,
            protocol = RadarRawProtocol.BLE_V1,
            sourceId = "11:22:33:44:55:66",
            payloadHex = "02"
        )
        assertEquals(empty, RadarRawTelemetryRow.fromCsvLine(empty.toCsvLine()))

        // Strict validation rejections
        assertNull(RadarRawTelemetryRow.fromCsvLine(""))
        assertNull(RadarRawTelemetryRow.fromCsvLine("1,2,3,BLE_V2"))
        assertNull(RadarRawTelemetryRow.fromCsvLine(csv.replace(",BLE_V2,", ",UNKNOWN_PROTO,")))
        assertNull(RadarRawTelemetryRow.fromCsvLine(csv.replace(",02000324,", ",ZZZ,")))
        assertNull(RadarRawTelemetryRow.fromCsvLine(csv.replace(",9,", ",0,")))
        assertNull(RadarRawTelemetryRow.fromCsvLine(csv.replace(",42.5,", ",NaN,")))
    }

    @Test
    @Tst("TST-EXP-056.4")
    fun multiTransportAndTransportSwitchWithinSingleSession_writesValidMonotonicArchive() {
        RadarRawTelemetryRecorder.setEnabledOverrideForTest(true)
        val rec = RadarRawTelemetryRecorder.startActiveSession(mockContext, "2026-12-14_110000", 1L)!!

        RadarRawTelemetryRecorder.elapsedRealtimeNanosProvider = { 10_000_000_000L }
        RadarRawTelemetryRecorder.wallClockMsProvider = { 1_760_000_010_000L }
        RadarRawTelemetryRecorder.recordBleV2Frame(
            "AA:BB:CC:DD:EE:01",
            byteArrayOf(0x00, 0x00, 0x01, 0x17, 0x10, 0x20, 0x30, 0x10, 0x08, (-20).toByte(), 0x02),
            listOf(
                RadarTarget(
                    targetId = 1,
                    rangeMeters = 35.0f,
                    approachSpeedMps = 10.0f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = -1.2f,
                    lateralSpeedMps = 1.0f,
                    vehicleWidthMeters = 2.0f,
                    vehicleLengthMeters = 4.0f,
                    vehicleSizeCategory = VehicleSizeCategory.CAR,
                    laneState = LaneState.CHANGING_LANE
                )
            )
        )

        // Simulate mid-workout switch from BLE V2 -> BLE V1 -> ANT+
        RadarRawTelemetryRecorder.elapsedRealtimeNanosProvider = { 10_500_000_000L }
        RadarRawTelemetryRecorder.wallClockMsProvider = { 1_760_000_010_500L }
        RadarRawTelemetryRecorder.recordBleV1Frame("AA:BB:CC:DD:EE:01", byteArrayOf(0x02), emptyList())

        RadarRawTelemetryRecorder.recordAntPlusFrame(
            antDeviceNumber = 54321,
            payload = byteArrayOf(0x30, 0x01, 0x02, 0x0A, 0x00, 0x00, 0x04, 0x00),
            targets = listOf(
                RadarTarget(
                    targetId = 1,
                    rangeMeters = 31.25f,
                    approachSpeedMps = 12.16f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = -1.5f,
                    vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT,
                    laneState = LaneState.PASSING_LANE
                )
            ),
            elapsedRealtimeNs = 11_000_000_000L,
            epochMs = 1_760_000_011_000L
        )

        RadarRawTelemetryRecorder.stopActiveSession()

        val finalFile = rec.getTargetFile()
        assertTrue(finalFile.exists())
        assertFalse(rec.getTempFile().exists())

        val lines = readDecompressedLines(finalFile)
        assertEquals(5, lines.size) // metadata + header + 3 rows
        val rows = lines.drop(2).mapNotNull { RadarRawTelemetryRow.fromCsvLine(it) }
        assertEquals(3, rows.size)
        assertEquals(listOf(1L, 2L, 3L), rows.map { it.frameSeq })
        assertEquals(listOf(RadarRawProtocol.BLE_V2, RadarRawProtocol.BLE_V1, RadarRawProtocol.ANT_PLUS), rows.map { it.protocol })
        assertEquals("AA:BB:CC:DD:EE:01", rows[0].sourceId)
        assertEquals("ANT:54321", rows[2].sourceId)
        assertEquals(11_000_000_000L, rows[2].elapsedRealtimeNs)
    }

    @Test
    @Tst("TST-CON-030.3")
    fun recordBleV2Frame_preservesDimensionDecodedSizeAndVerbatimHexForPhantomPayloads() {
        RadarRawTelemetryRecorder.setEnabledOverrideForTest(true)
        val rec = RadarRawTelemetryRecorder.startActiveSession(mockContext, "2026-12-19_060455", 1L)!!
        RadarRawTelemetryRecorder.elapsedRealtimeNanosProvider = { 20_000_000_000L }
        RadarRawTelemetryRecorder.wallClockMsProvider = { 1_760_000_020_000L }

        val payload = byteArrayOf(
            0x02, 0x9C.toByte(),
            0x60, 0x24, 0x05, 0xFF.toByte(), 0x2B, 0x00, 0x00, 0xAF.toByte(), 0x80.toByte()
        )
        val decoded = com.atrainingtracker.banalservice.devices.radar.RadarV2PacketDecoder.parseV2ThreatPacket(payload)!!
        RadarRawTelemetryRecorder.recordBleV2Frame("AA:BB:CC:DD:EE:01", payload, decoded)
        RadarRawTelemetryRecorder.stopActiveSession()

        val rows = readDecompressedLines(rec.getTargetFile()).drop(2).mapNotNull { RadarRawTelemetryRow.fromCsvLine(it) }
        assertEquals(1, rows.size)
        assertEquals("029C602405FF2B0000AF80", rows[0].payloadHex)
        assertEquals(VehicleSizeCategory.UNKNOWN_OR_LIGHT, rows[0].vehicleSizeCategory)
        assertEquals(ThreatLevel.NONE, rows[0].threatLevel)
    }

    @Test
    @Tst("TST-EXP-056.1", "TST-EXP-056.3")
    fun resumeOrStartActiveSession_reusesActiveSessionAndSalvagesCrashTruncatedTmp() {
        RadarRawTelemetryRecorder.setEnabledOverrideForTest(true)
        val base = "2026-12-14_113000"

        // 1. Idempotent same-session reuse when already active
        val first = RadarRawTelemetryRecorder.startActiveSession(mockContext, base, 1L)
        assertNotNull(first)
        val reused = RadarRawTelemetryRecorder.resumeOrStartActiveSession(mockContext, base, 1L)
        assertTrue("Active session for same fileBaseName must be reused", first === reused)
        RadarRawTelemetryRecorder.stopActiveSession()

        // 2. Enabled crash-resume salvages truncated .tmp and appends monotonic frameSeq
        val tmpFile = RadarRawTelemetryRecorder.getTempSidecarFile(mockContext, base)!!
        tmpFile.parentFile?.mkdirs()
        writeTruncatedTmpWithTwoRows(tmpFile)

        val resumed = RadarRawTelemetryRecorder.resumeOrStartActiveSession(mockContext, base, 1L)
        assertNotNull(resumed)
        RadarRawTelemetryRecorder.elapsedRealtimeNanosProvider = { 30_000_000_000L }
        RadarRawTelemetryRecorder.wallClockMsProvider = { 1_760_000_030_000L }
        RadarRawTelemetryRecorder.recordBleV2Frame("AA:BB:CC:DD:EE:02", byteArrayOf(0x02, 0x00), emptyList())
        RadarRawTelemetryRecorder.stopActiveSession()

        val finalFile = RadarRawTelemetryRecorder.getSidecarFile(mockContext, base)!!
        assertTrue("Finalized resumed sidecar must exist", finalFile.exists())
        assertFalse(tmpFile.exists())
        val rows = readDecompressedLines(finalFile).drop(2).mapNotNull { RadarRawTelemetryRow.fromCsvLine(it) }
        assertEquals(3, rows.size)
        assertEquals(listOf(1L, 2L, 3L), rows.map { it.frameSeq })
        assertEquals(30_000_000_000L, rows[2].elapsedRealtimeNs)
    }

    @Test
    @Tst("TST-EXP-056.1")
    fun concurrentStopStart_awaitsSameFileDrainLatchAndFencesStaleGeneration() {
        RadarRawTelemetryRecorder.setEnabledOverrideForTest(true)
        val base = "race_session"
        val otherBase = "race_other"

        // 1. startActiveSession on same fileBaseName blocks until draining latch completes
        val drainLatch = CountDownLatch(1)
        RadarRawTelemetryRecorder.registerDrainingLatchForTest(base, drainLatch)
        val started1 = AtomicReference<RadarRawTelemetryRecorder?>(null)
        val done1 = CountDownLatch(1)
        val worker1 = Thread {
            started1.set(RadarRawTelemetryRecorder.startActiveSession(mockContext, base, 1L))
            done1.countDown()
        }
        worker1.start()
        assertFalse("Same-file start must await active drain latch", done1.await(150, TimeUnit.MILLISECONDS))
        assertTrue(RadarRawTelemetryRecorder.isSessionActiveOrDraining(base))

        RadarRawTelemetryRecorder.registerDrainingLatchForTest(base, null)
        drainLatch.countDown()
        assertTrue(done1.await(2, TimeUnit.SECONDS))
        assertNotNull("Start must succeed once drain latch releases", started1.get())
        RadarRawTelemetryRecorder.stopActiveSession()

        // 2. Generation fencing: stale start waking after newer session must not clobber active session
        val fenceLatch = CountDownLatch(1)
        RadarRawTelemetryRecorder.registerDrainingLatchForTest(base, fenceLatch)
        val staleResult = AtomicReference<RadarRawTelemetryRecorder?>(null)
        val staleDone = CountDownLatch(1)
        val staleWorker = Thread {
            staleResult.set(RadarRawTelemetryRecorder.startActiveSession(mockContext, base, 1L))
            staleDone.countDown()
        }
        staleWorker.start()
        assertFalse("Stale start must block on same-file drain latch", staleDone.await(150, TimeUnit.MILLISECONDS))

        val newer = RadarRawTelemetryRecorder.startActiveSession(mockContext, otherBase, 2L)
        assertNotNull("Newer start on distinct fileBaseName must activate immediately", newer)
        assertTrue(RadarRawTelemetryRecorder.isSessionActiveOrDraining(otherBase))

        RadarRawTelemetryRecorder.registerDrainingLatchForTest(base, null)
        fenceLatch.countDown()
        assertTrue(staleDone.await(2, TimeUnit.SECONDS))
        assertNull("Stale generation start must be fenced and return null", staleResult.get())
        assertTrue("Newer session must remain active", RadarRawTelemetryRecorder.isSessionActiveOrDraining(otherBase))
        assertFalse("Stale session must not replace newer session", RadarRawTelemetryRecorder.isSessionActiveOrDraining(base))
        RadarRawTelemetryRecorder.stopActiveSession()
    }

    private fun writeTruncatedTmpWithTwoRows(
        tmpFile: File,
        metadata: RadarRawMetadata = RadarRawMetadata(appVersion = "5.0.0", sportId = 1L, sessionStartTimeMs = 1000L)
    ) {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos, true).use { gzip ->
            val w = OutputStreamWriter(gzip, StandardCharsets.UTF_8)
            w.write(metadata.toHeaderLine())
            w.write("\n")
            w.write(RadarRawTelemetryRow.CSV_HEADER)
            w.write("\n")
            w.write(RadarRawTelemetryRow.emptyFrame(10_000_000_000L, 1_760_000_010_000L, 1L, RadarRawProtocol.BLE_V2, "AA:BB", "0200").toCsvLine())
            w.write("\n")
            w.write(RadarRawTelemetryRow.emptyFrame(20_000_000_000L, 1_760_000_020_000L, 2L, RadarRawProtocol.BLE_V2, "AA:BB", "0200").toCsvLine())
            w.write("\n")
            w.flush()
            w.write("25000000000,1760000025000,3,BLE_V2,partial_row_without_newline")
            w.flush()
        }
        val bytes = baos.toByteArray()
        tmpFile.writeBytes(bytes.copyOf(bytes.size - 10))
    }

    @Test
    @Tst("TST-EXP-059.2", "TST-EXP-059.3", "TST-EXP-059.5")
    fun lateSportResolution_rewritesSingleRadarHeaderAndIgnoresInvalidOrTeardownUpdates() {
        RadarRawTelemetryRecorder.setEnabledOverrideForTest(true)
        val baseName = "2026-12-21_081305"
        val rec = RadarRawTelemetryRecorder.startActiveSession(mockContext, baseName, 1L)!!

        // Flush >256 rows so line-1 # metadata header is already written with initial sportId=1
        for (i in 1..300) {
            RadarRawTelemetryRecorder.elapsedRealtimeNanosProvider = { i * 100_000_000L }
            RadarRawTelemetryRecorder.wallClockMsProvider = { 1_760_000_000_000L + i * 100L }
            RadarRawTelemetryRecorder.recordBleV2Frame("AA:BB:CC:DD:EE:01", byteArrayOf(0x02, 0x00), emptyList())
        }

        // Mid-workout sport resolution (1 -> 9) and invalid <= 0 guard
        RadarRawTelemetryRecorder.updateActiveSessionSportMetadata(9L)
        RadarRawTelemetryRecorder.updateActiveSessionSportMetadata(0L)
        RadarRawTelemetryRecorder.updateActiveSessionSportMetadata(-1L)
        RadarRawTelemetryRecorder.recordBleV2Frame("AA:BB:CC:DD:EE:01", byteArrayOf(0x02, 0x00), emptyList())

        RadarRawTelemetryRecorder.stopActiveSession()
        // Post-stop call must be a strict no-op
        RadarRawTelemetryRecorder.updateActiveSessionSportMetadata(1L)

        val finalFile = rec.getTargetFile()
        assertTrue(finalFile.exists())
        assertFalse(rec.getTempFile().exists())
        assertFalse(File(finalFile.parentFile, "${finalFile.name}${RadarRawSidecarRecovery.RECOVERED_TMP_SUFFIX}").exists())

        val lines = readDecompressedLines(finalFile)
        assertEquals(1, lines.count { it.trimStart().startsWith(RadarRawMetadata.METADATA_PREFIX) })
        assertTrue("Expected sportId=9 in line 1 header: ${lines[0]}", lines[0].contains("\"sportId\":9"))
        assertEquals(RadarRawTelemetryRow.CSV_HEADER, lines[1])
        val parsedMeta = RadarRawMetadata.parseHeaderLine(lines[0])
        assertEquals(9L, parsedMeta?.sportId)
        val rows = lines.drop(2).mapNotNull { RadarRawTelemetryRow.fromCsvLine(it) }
        assertEquals(301, rows.size)
    }

    @Test
    @Tst("TST-EXP-059.3")
    fun resumeOrStartActiveSession_updatesReusedSessionAndSalvagedHeaderSportId() {
        RadarRawTelemetryRecorder.setEnabledOverrideForTest(true)
        val reuseBase = "2026-12-21_082000"
        RadarRawTelemetryRecorder.startActiveSession(mockContext, reuseBase, 1L)
        val reused = RadarRawTelemetryRecorder.resumeOrStartActiveSession(mockContext, reuseBase, 9L)!!
        RadarRawTelemetryRecorder.recordBleV2Frame("AA:BB:CC:DD:EE:01", byteArrayOf(0x02, 0x00), emptyList())
        RadarRawTelemetryRecorder.stopActiveSession()

        val reusedMeta = RadarRawMetadata.parseHeaderLine(readDecompressedLines(reused.getTargetFile())[0])
        assertEquals(9L, reusedMeta?.sportId)

        // Crash salvage whose .tmp had sportId=1, resumed with sportId=9
        val salvageBase = "2026-12-21_083000"
        val tmpFile = RadarRawTelemetryRecorder.getTempSidecarFile(mockContext, salvageBase)!!
        tmpFile.parentFile?.mkdirs()
        writeTruncatedTmpWithTwoRows(tmpFile)
        RadarRawTelemetryRecorder.resumeOrStartActiveSession(mockContext, salvageBase, 9L)
        RadarRawTelemetryRecorder.recordBleV2Frame("AA:BB:CC:DD:EE:01", byteArrayOf(0x02, 0x00), emptyList())
        RadarRawTelemetryRecorder.stopActiveSession()

        val salvagedFile = RadarRawTelemetryRecorder.getSidecarFile(mockContext, salvageBase)!!
        val salvagedMeta = RadarRawMetadata.parseHeaderLine(readDecompressedLines(salvagedFile)[0])
        assertEquals(9L, salvagedMeta?.sportId)
    }

    @Test
    @Tst("TST-EXP-059.3")
    fun crashSalvageColdResume_preservesOriginalMetadataAndPreventsSportDowngradeTo1() {
        RadarRawTelemetryRecorder.setEnabledOverrideForTest(true)
        val salvageBase = "2026-12-21_090500"
        val tmpFile = RadarRawTelemetryRecorder.getTempSidecarFile(mockContext, salvageBase)!!
        tmpFile.parentFile?.mkdirs()
        val origMeta = RadarRawMetadata(
            schemaVersion = 1,
            appVersion = "5.0.0-orig",
            deviceModel = "Pixel 10 Orig",
            sessionStartTimeMs = 1_700_000_000_000L,
            sportId = 9L
        )
        writeTruncatedTmpWithTwoRows(tmpFile, origMeta)

        // Cold-start resume before sensor reconnect supplies unresolved sportId=1L and new clock
        RadarRawTelemetryRecorder.wallClockMsProvider = { 1_765_000_999_000L }
        RadarRawTelemetryRecorder.resumeOrStartActiveSession(mockContext, salvageBase, 1L)
        RadarRawTelemetryRecorder.updateActiveSessionSportMetadata(1L)
        RadarRawTelemetryRecorder.stopActiveSession()

        val finalFile = RadarRawTelemetryRecorder.getSidecarFile(mockContext, salvageBase)!!
        assertTrue(finalFile.exists())
        val lines = readDecompressedLines(finalFile)
        val parsed = RadarRawMetadata.parseHeaderLine(lines[0])!!
        assertEquals(9L, parsed.sportId)
        assertEquals("5.0.0-orig", parsed.appVersion)
        assertEquals("Pixel 10 Orig", parsed.deviceModel)
        assertEquals(1_700_000_000_000L, parsed.sessionStartTimeMs)
        assertEquals(2, lines.drop(2).mapNotNull { RadarRawTelemetryRow.fromCsvLine(it) }.size)

        // Valid sport transition (> 1L -> > 1L) still updates while preserving salvaged fields
        val runningUpdateBase = "2026-12-21_090600"
        val tmpFile2 = RadarRawTelemetryRecorder.getTempSidecarFile(mockContext, runningUpdateBase)!!
        writeTruncatedTmpWithTwoRows(tmpFile2, origMeta)
        RadarRawTelemetryRecorder.resumeOrStartActiveSession(mockContext, runningUpdateBase, 1L)
        RadarRawTelemetryRecorder.updateActiveSessionSportMetadata(6L)
        RadarRawTelemetryRecorder.updateActiveSessionSportMetadata(1L)
        RadarRawTelemetryRecorder.stopActiveSession()

        val updatedMeta = RadarRawMetadata.parseHeaderLine(
            readDecompressedLines(RadarRawTelemetryRecorder.getSidecarFile(mockContext, runningUpdateBase)!!)[0]
        )!!
        assertEquals(6L, updatedMeta.sportId)
        assertEquals("5.0.0-orig", updatedMeta.appVersion)
        assertEquals("Pixel 10 Orig", updatedMeta.deviceModel)
        assertEquals(1_700_000_000_000L, updatedMeta.sessionStartTimeMs)
    }
}
