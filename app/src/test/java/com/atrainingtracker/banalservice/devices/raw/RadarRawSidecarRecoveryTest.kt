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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Unit tests for [RadarRawSidecarRecovery] truncated `.tmp` salvage, concurrent mid-salvage
 * `frameSeq` monotonicity, and active/draining session race guards (`REQ-EXP-056.3`, `REQ-EXP-056.4`).
 */
class RadarRawSidecarRecoveryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var filesDir: File
    private lateinit var rawDir: File
    private lateinit var mockContext: Context

    @Before
    fun setUp() {
        filesDir = tempFolder.newFolder("files")
        rawDir = File(filesDir, RadarRawTelemetryRecorder.RAW_SENSOR_DIR).apply { mkdirs() }
        mockContext = mockk(relaxed = true)
        every { mockContext.filesDir } returns filesDir
        RadarRawTelemetryRecorder.stopActiveSession()
        RadarRawTelemetryRecorder.setActiveRecorderForTest(null)
        RadarRawTelemetryRecorder.setEnabledOverrideForTest(null)
    }

    @After
    fun tearDown() {
        RadarRawTelemetryRecorder.stopActiveSession()
        RadarRawTelemetryRecorder.setActiveRecorderForTest(null)
        RadarRawTelemetryRecorder.setEnabledOverrideForTest(null)
        RadarRawTelemetryRecorder.registerDrainingLatchForTest("draining_session", null)
    }

    private fun writeTruncatedTmpArchive(tmpFile: File, rowCount: Int, sportId: Long = 3L) {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos, true).use { gzip ->
            val w = OutputStreamWriter(gzip, StandardCharsets.UTF_8)
            w.write(RadarRawMetadata(appVersion = "5.0.0", deviceModel = "Pixel", sportId = sportId, sessionStartTimeMs = 1000L).toHeaderLine())
            w.write("\n")
            w.write(RadarRawTelemetryRow.CSV_HEADER)
            w.write("\n")
            for (i in 1..rowCount) {
                val row = RadarRawTelemetryRow.fromTarget(
                    frame = RadarRawFrameHeader(
                        elapsedRealtimeNs = i * 100_000_000L,
                        epochMs = 1_760_000_000_000L + i * 100L,
                        frameSeq = i.toLong(),
                        protocol = RadarRawProtocol.BLE_V2,
                        sourceId = "AA:BB:CC:DD:EE:FF",
                        payloadHex = "0200"
                    ),
                    targetCount = 1,
                    targetIndex = 0,
                    target = RadarTarget(
                        targetId = 1,
                        rangeMeters = 100f - i,
                        approachSpeedMps = 12.0f,
                        threatLevel = ThreatLevel.APPROACHING,
                        lateralOffsetMeters = -1.5f,
                        vehicleSizeCategory = VehicleSizeCategory.CAR,
                        laneState = LaneState.PASSING_LANE
                    )
                )
                w.write(row.toCsvLine())
                w.write("\n")
            }
            w.flush()
            // Simulate crash-truncated trailing row without newline
            w.write("999000000,1760000009999,99,BLE_V2,AA:BB,0200,1,0,1,12.")
            w.flush()
        }
        val bytes = baos.toByteArray()
        tmpFile.writeBytes(bytes.copyOfRange(0, bytes.size - 10))
    }

    private fun readDecompressedLines(gzipFile: File): List<String> =
        FileInputStream(gzipFile).use { fis ->
            GZIPInputStream(fis).bufferedReader(StandardCharsets.UTF_8).readLines()
        }

    @Test
    @Tst("TST-EXP-056.3")
    fun recoverAbandonedTmpToFinal_salvagesIntactRowsAndDropsPartialTail() {
        val base = "2026-12-14_120000"
        val target = File(rawDir, "$base.radar_raw.csv.gz")
        val tmp = File(rawDir, "$base.radar_raw.csv.gz.tmp")
        writeTruncatedTmpArchive(tmp, rowCount = 20)

        val recovered = RadarRawSidecarRecovery.recoverAbandonedTmpToFinal(mockContext, base)
        assertTrue("Truncated .tmp must recover into valid .radar_raw.csv.gz", recovered)
        assertTrue(target.exists())
        assertFalse(tmp.exists())

        val lines = readDecompressedLines(target)
        val parsedMeta = RadarRawMetadata.parseHeaderLine(lines[0])
        assertEquals(3L, parsedMeta?.sportId)
        assertEquals(RadarRawTelemetryRow.CSV_HEADER, lines[1])
        val rows = lines.drop(2).mapNotNull { RadarRawTelemetryRow.fromCsvLine(it) }
        assertTrue("Expected >= 18 salvaged rows, got ${rows.size}", rows.size >= 18)
        assertFalse("Crash-truncated row 99 must never be salvaged", rows.any { it.frameSeq == 99L })
    }

    @Test
    @Tst("TST-EXP-056.3")
    fun resumeExistingWithConcurrentEarlyFrames_appliesSalvagedFrameSeqOffsetMonotonically() {
        val base = "2026-12-14_120500"
        val target = File(rawDir, "$base.radar_raw.csv.gz")
        val tmp = File(rawDir, "$base.radar_raw.csv.gz.tmp")
        writeTruncatedTmpArchive(tmp, rowCount = 15)

        val recorder = RadarRawTelemetryRecorder(
            targetFile = target,
            metadata = RadarRawMetadata(appVersion = "5.0.0", deviceModel = "Pixel", sportId = 1L, sessionStartTimeMs = 2000L),
            resumeExisting = true,
            ioDispatcher = Dispatchers.IO,
            fileBaseName = base
        )
        // Enqueue early frames IMMEDIATELY before/during salvage runs on Dispatchers.IO
        recorder.start()
        recorder.recordFrame(20_000_000_000L, 1_760_000_020_000L, RadarRawProtocol.BLE_V1, "AA:BB", byteArrayOf(0x02), emptyList())
        recorder.recordFrame(21_000_000_000L, 1_760_000_021_000L, RadarRawProtocol.ANT_PLUS, "ANT:77", ByteArray(8) { 0x30 }, emptyList())
        assertTrue(recorder.stopBlocking(5_000L))

        val lines = readDecompressedLines(target)
        val rows = lines.drop(2).mapNotNull { RadarRawTelemetryRow.fromCsvLine(it) }
        assertTrue("Expected salvaged + 2 resumed rows", rows.size >= 17)
        val seqs = rows.map { it.frameSeq }
        assertEquals("frameSeq values must be strictly unique", seqs.size, seqs.toSet().size)
        for (i in 1 until seqs.size) {
            assertTrue("frameSeq must be strictly increasing (${seqs[i - 1]} -> ${seqs[i]})", seqs[i] > seqs[i - 1])
        }
        assertEquals(RadarRawProtocol.BLE_V1, rows[rows.size - 2].protocol)
        assertEquals(RadarRawProtocol.ANT_PLUS, rows.last().protocol)
    }

    @Test
    @Tst("TST-EXP-056.3")
    fun recoverAbandonedTmpToFinal_refusesToTouchTmpWhileSessionActiveOrDraining() {
        val activeBase = "active_session"
        val activeTarget = File(rawDir, "$activeBase.radar_raw.csv.gz")
        val activeTmp = File(rawDir, "$activeBase.radar_raw.csv.gz.tmp")
        writeTruncatedTmpArchive(activeTmp, rowCount = 5)

        val dummyRecorder = RadarRawTelemetryRecorder(
            targetFile = activeTarget,
            metadata = RadarRawMetadata(),
            fileBaseName = activeBase
        )
        RadarRawTelemetryRecorder.setActiveRecorderForTest(dummyRecorder)
        assertTrue(RadarRawTelemetryRecorder.isSessionActiveOrDraining(activeBase))
        assertFalse(RadarRawSidecarRecovery.recoverAbandonedTmpToFinal(mockContext, activeBase))
        assertTrue("Active .tmp must remain untouched", activeTmp.exists())
        assertFalse("Active target must not be prematurely created", activeTarget.exists())

        RadarRawTelemetryRecorder.setActiveRecorderForTest(null)
        val drainingBase = "draining_session"
        val drainingTarget = File(rawDir, "$drainingBase.radar_raw.csv.gz")
        val drainingTmp = File(rawDir, "$drainingBase.radar_raw.csv.gz.tmp")
        writeTruncatedTmpArchive(drainingTmp, rowCount = 5)
        RadarRawTelemetryRecorder.registerDrainingLatchForTest(drainingBase, CountDownLatch(1))
        assertTrue(RadarRawTelemetryRecorder.isSessionActiveOrDraining(drainingBase))
        assertFalse(RadarRawSidecarRecovery.recoverAbandonedTmpToFinal(mockContext, drainingBase))
        assertTrue("Draining .tmp must remain untouched", drainingTmp.exists())
        assertFalse(drainingTarget.exists())
    }
}
