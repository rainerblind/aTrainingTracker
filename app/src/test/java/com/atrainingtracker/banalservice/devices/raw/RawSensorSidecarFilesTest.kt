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
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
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
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPOutputStream

/**
 * Unit tests for [RawSensorSidecarFiles] 3-sidecar export resolution, crash salvage, active guard,
 * cascade-delete 15-path inventory, and `.salvage`/`.recovered.tmp` pruning parity (`TST-EXP-056.3`).
 */
class RawSensorSidecarFilesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var filesDir: File
    private lateinit var rawDir: File
    private lateinit var mockContext: Context

    @Before
    fun setUp() {
        filesDir = tempFolder.newFolder("app_files")
        rawDir = File(filesDir, RadarRawTelemetryRecorder.RAW_SENSOR_DIR).apply { mkdirs() }
        mockContext = mockk(relaxed = true)
        every { mockContext.filesDir } returns filesDir
        RadarRawTelemetryRecorder.setActiveRecorderForTest(null)
    }

    @After
    fun tearDown() {
        RadarRawTelemetryRecorder.setActiveRecorderForTest(null)
    }

    private fun writeValidRadarTmp(tmpFile: File) {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos, true).use { gzip ->
            val w = OutputStreamWriter(gzip, StandardCharsets.UTF_8)
            w.write(RadarRawMetadata(appVersion = "5.0.0", sportId = 1L, sessionStartTimeMs = 1000L).toHeaderLine())
            w.write("\n")
            w.write(RadarRawTelemetryRow.CSV_HEADER)
            w.write("\n")
            w.write(RadarRawTelemetryRow.emptyFrame(100L, 1000L, 1L, RadarRawProtocol.BLE_V2, "AA:BB", "0200").toCsvLine())
            w.write("\n")
            w.flush()
        }
        tmpFile.writeBytes(baos.toByteArray())
    }

    @Test
    @Tst("TST-EXP-056.3")
    fun resolveExportableSidecars_returnsDeterministicThreeSidecarOrderAndSalvagesRadarTmp() {
        val base = "2026-12-14_130000"
        val polar = File(rawDir, "$base.polar_raw.csv.gz").apply { writeBytes(byteArrayOf(0x1F, 0x8B.toByte(), 0x08, 0x00)) }
        val phone = File(rawDir, "$base.phone_raw.csv.gz").apply { writeBytes(byteArrayOf(0x1F, 0x8B.toByte(), 0x08, 0x00)) }
        val radarTmp = File(rawDir, "$base.radar_raw.csv.gz.tmp")
        writeValidRadarTmp(radarTmp)

        val resolved = RawSensorSidecarFiles.resolveExportableSidecars(mockContext, base)
        assertEquals(3, resolved.size)
        assertEquals(polar.name, resolved[0].name)
        assertEquals(phone.name, resolved[1].name)
        assertEquals("$base.radar_raw.csv.gz", resolved[2].name)
        assertTrue(resolved[2].exists())
        assertFalse(radarTmp.exists())
        assertEquals("raw_sensor/$base.radar_raw.csv.gz", RawSensorSidecarFiles.shortPathFor(resolved[2]))
    }

    @Test
    @Tst("TST-EXP-056.3")
    fun resolveRadarRawSidecar_respectsActiveSessionGuard() {
        val base = "2026-12-14_130500"
        val target = File(rawDir, "$base.radar_raw.csv.gz")
        val tmp = File(rawDir, "$base.radar_raw.csv.gz.tmp")
        writeValidRadarTmp(tmp)

        RadarRawTelemetryRecorder.setActiveRecorderForTest(
            RadarRawTelemetryRecorder(targetFile = target, metadata = RadarRawMetadata(), fileBaseName = base)
        )
        assertNull("Active session .tmp must not be salvaged mid-ride", RawSensorSidecarFiles.resolveRadarRawSidecar(mockContext, base))
        assertTrue(tmp.exists())

        RadarRawTelemetryRecorder.setActiveRecorderForTest(null)
        val salvaged = RawSensorSidecarFiles.resolveRadarRawSidecar(mockContext, base)
        assertNotNull(salvaged)
        assertEquals(target.name, salvaged!!.name)
    }

    @Test
    @Tst("TST-EXP-056.3")
    fun hasAnySidecarAndCascadeDeleteAndManagedExtraction_coverRadarAndSalvageArtifacts() {
        val base = "2026-12-14_131000"
        assertFalse(RawSensorSidecarFiles.hasAnySidecar(mockContext, base))

        val radarFinal = File(rawDir, "$base.radar_raw.csv.gz").apply { writeText("radar") }
        assertTrue("hasAnySidecar must detect radar-only sidecar", RawSensorSidecarFiles.hasAnySidecar(mockContext, base))

        val allCandidates = RawSensorSidecarFiles.getAllSidecarAndTmpFiles(mockContext, base)
        assertEquals(15, allCandidates.size)
        val names = allCandidates.map { it.name }.toSet()
        assertTrue("$base.radar_raw.csv.gz" in names)
        assertTrue("$base.radar_raw.csv.gz.tmp" in names)
        assertTrue("$base.radar_raw.csv.gz.tmp.salvage" in names)
        assertTrue("$base.radar_raw.csv.gz.salvage" in names)
        assertTrue("$base.radar_raw.csv.gz.recovered.tmp" in names)
        assertTrue("$base.phone_raw.csv.gz.recovered.tmp" in names)
        assertTrue("$base.polar_raw.csv.gz.recovered.tmp" in names)

        val managedFiles = listOf(
            radarFinal,
            File(rawDir, "$base.radar_raw.csv.gz.tmp"),
            File(rawDir, "$base.radar_raw.csv.gz.salvage"),
            File(rawDir, "$base.radar_raw.csv.gz.tmp.salvage"),
            File(rawDir, "$base.radar_raw.csv.gz.recovered.tmp")
        )
        for (f in managedFiles) {
            assertTrue("Expected managed: ${f.name}", RawSensorSidecarFiles.isManagedSidecarFile(f))
            assertEquals("Expected baseName for ${f.name}", base, RawSensorSidecarFiles.extractFileBaseName(f))
        }
        assertFalse(RawSensorSidecarFiles.isManagedSidecarFile(File(rawDir, "notes.txt")))
    }
}
