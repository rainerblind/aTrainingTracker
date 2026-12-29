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

@file:Suppress("PackageNaming")

package com.atrainingtracker.banalservice.devices.bluetooth_le.polar

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedWriter
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPOutputStream

/**
 * Pure-JVM unit verification for Polar raw telemetry reader and parser
 * (TST-SET-119.2 / REQ-SET-117.2, TST-EXP-046.1 / REQ-EXP-046.1).
 */
class PolarRawTelemetryReaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // TST-SET-119.2
    @Test
    fun readFile_emptyOrMissingFile_returnsEmptySession() {
        val nonExistent = File(tempFolder.root, "does_not_exist.csv.gz")
        val session1 = PolarRawTelemetryReader.readFile(nonExistent)
        assertTrue(session1.rows.isEmpty())

        val emptyFile = tempFolder.newFile("empty.csv.gz")
        val session2 = PolarRawTelemetryReader.readFile(emptyFile)
        assertTrue(session2.rows.isEmpty())
    }

    // TST-SET-119.2
    @Test
    fun readFile_validGzipSidecar_parsesMetadataAndRowsCorrectly() {
        val file = tempFolder.newFile("test_workout.polar_raw.csv.gz")
        val metadata = PolarRawMetadata(
            schemaVersion = 1,
            appVersion = "5.0.0",
            sensorModel = "Polar Verity Sense 98765432",
            streamMode = "LIVE",
            accRateHz = 52,
            gyroRateHz = 52,
            sportId = 2,
            poolLengthM = 25.0f
        )

        FileOutputStream(file).use { fos ->
            GZIPOutputStream(fos).use { gzipOut ->
                BufferedWriter(OutputStreamWriter(gzipOut, StandardCharsets.UTF_8)).use { writer ->
                    writer.write("# metadata: ${metadata.toJsonString()}")
                    writer.newLine()
                    writer.write(RawTelemetryRow.CSV_HEADER)
                    writer.newLine()
                    writer.write("1000000000,0,ACC,10,-20,990,,,,,,")
                    writer.newLine()
                    writer.write("1020000000,20,GYRO,,,,0.50,-1.20,0.10,,")
                    writer.newLine()
                    writer.write("1040000000,40,HR,,,,,,,138,")
                    writer.newLine()
                    writer.write("1060000000,60,RR,,,,,,,,720.0")
                    writer.newLine()
                }
            }
        }

        val session = PolarRawTelemetryReader.readFile(file)
        assertEquals(1, session.metadata.schemaVersion)
        assertEquals("5.0.0", session.metadata.appVersion)
        assertEquals("Polar Verity Sense 98765432", session.metadata.sensorModel)
        assertEquals(52, session.metadata.accRateHz)
        assertEquals(52, session.metadata.gyroRateHz)
        assertEquals(2, session.metadata.sportId)
        assertEquals(25.0f, session.metadata.poolLengthM)

        assertEquals(4, session.rows.size)
        assertEquals(RawTelemetryChannel.ACC, session.rows[0].channel)
        assertEquals(10, session.rows[0].axMg)
        assertEquals(-20, session.rows[0].ayMg)
        assertEquals(990, session.rows[0].azMg)

        assertEquals(RawTelemetryChannel.GYRO, session.rows[1].channel)
        assertEquals(0.50f, session.rows[1].gxMdps)
        assertEquals(-1.20f, session.rows[1].gyMdps)
        assertEquals(0.10f, session.rows[1].gzMdps)

        assertEquals(RawTelemetryChannel.HR, session.rows[2].channel)
        assertEquals(138, session.rows[2].hrBpm)

        assertEquals(RawTelemetryChannel.RR, session.rows[3].channel)
        assertEquals(720.0, session.rows[3].rrMs!!, 0.01)
    }

    // TST-SET-119.2
    @Test
    fun readFile_corruptGzip_handledGracefullyWithoutException() {
        val file = tempFolder.newFile("corrupt.csv.gz")
        FileOutputStream(file).use { fos ->
            fos.write("Not a gzip file at all".toByteArray(StandardCharsets.UTF_8))
        }

        val session = PolarRawTelemetryReader.readFile(file)
        assertNotNull(session)
        assertTrue(session.rows.isEmpty())
    }

    // TST-EXP-046.1
    @Test
    fun metadata_roundTripWithEscapedCharactersAndUnicode_pureJvm() {
        val original = PolarRawMetadata(
            schemaVersion = 1,
            appVersion = "5.0.0-\"beta\"\\rc1",
            sensorModel = "Polar \"H10\" \\ Pro",
            firmwareVersion = "3.2.0\tbuild",
            streamMode = "OFFLINE",
            accRateHz = 200,
            gyroRateHz = 52,
            sportId = 1,
            poolLengthM = null
        )
        val json = original.toJsonString()
        val parsed = PolarRawMetadata.fromJsonString(json)
        assertEquals(original, parsed)
        assertNull(parsed.poolLengthM)

        // Verify \uXXXX unicode escape support matches org.json.JSONObject parity
        val unicodeParsed = PolarRawMetadata.fromJsonString(
            """{"schemaVersion":1,"sensorModel":"Polar H10 \u00B0C"}"""
        )
        assertEquals("Polar H10 °C", unicodeParsed.sensorModel)
    }

    // TST-EXP-046.1
    @Test
    fun metadata_malformedJson_fallsBackToDefaultsWithoutException() {
        val malformed1 = PolarRawMetadata.fromJsonString("{broken json without closing")
        assertEquals(PolarRawMetadata(), malformed1)

        val malformed2 = PolarRawMetadata.fromJsonString("not-even-json")
        assertEquals(PolarRawMetadata(), malformed2)
    }

    // TST-EXP-046.1
    @Test
    fun readFile_truncatedGzip_salvagesCompleteLinesAndDropsPartialTrailingRow() {
        val fullBytes = ByteArrayOutputStream().use { baos ->
            GZIPOutputStream(baos, true).use { gzipOut ->
                val writer = BufferedWriter(OutputStreamWriter(gzipOut, StandardCharsets.UTF_8))
                val metadata = PolarRawMetadata(sensorModel = "Polar H10 9999", accRateHz = 200)
                writer.write("# metadata: ${metadata.toJsonString()}\n")
                writer.write("${RawTelemetryRow.CSV_HEADER}\n")
                writer.write("1000000000,0,ACC,10,20,980,,,,,,\n")
                writer.write("1005000000,5,ACC,15,25,985,,,,,,\n")
                writer.flush() // syncFlush flushes complete block to stream
                // Write a trailing row WITHOUT newline to simulate crash-truncated partial line
                writer.write("1010000000,10,ACC,100,200,9")
                writer.flush()
            }
            baos.toByteArray()
        }

        // Chop off the final 8 bytes (GZIP CRC/ISIZE trailer) to simulate abrupt EOF
        val truncatedFile = tempFolder.newFile("truncated.polar_raw.csv.gz")
        FileOutputStream(truncatedFile).use { fos ->
            fos.write(fullBytes, 0, fullBytes.size - 8)
        }

        val session = PolarRawTelemetryReader.readFile(truncatedFile)
        assertEquals("Polar H10 9999", session.metadata.sensorModel)
        assertEquals(200, session.metadata.accRateHz)
        assertEquals("Only complete newline-terminated rows should be salvaged", 2, session.rows.size)
        assertEquals(0L, session.rows[0].elapsedMs)
        assertEquals(5L, session.rows[1].elapsedMs)
    }

    // REQ-EXP-053.2, REQ-EXP-053.3 / TST-EXP-053.2, TST-EXP-053.3: Schema v2 devices[] key isolation, corrupt inline metadata resilience & v1/v2 parsing
    @Test
    fun schemaV2_devicesKeyIsolationCorruptInlineMetadataIgnoredAndV1V2Rows_TST_EXP_053_2_3() {
        // 1. Nested devices[] keys must NEVER bleed into top-level fields when top-level keys are omitted or placed after devices[]
        val jsonNestedFirst = """{"schemaVersion":2,"devices":[{"deviceId":"250FA625","sensorModel":"Polar \"H10\" [Chest]","firmwareVersion":"3.2.0","accRateHz":200,"gyroRateHz":0},{"deviceId":"24825632","sensorModel":"Polar Verity Sense","firmwareVersion":"2.1.4","accRateHz":52,"gyroRateHz":52}],"sportId":2}"""
        val isolated = PolarRawMetadata.fromJsonStringOrNull(jsonNestedFirst)
        assertNotNull(isolated)
        assertEquals(2, isolated!!.schemaVersion)
        assertEquals("", isolated.sensorModel)
        assertEquals("", isolated.firmwareVersion)
        assertEquals(0, isolated.accRateHz)
        assertEquals(0, isolated.gyroRateHz)
        assertEquals(2, isolated.sportId)
        assertEquals(2, isolated.devices.size)
        assertEquals("250FA625", isolated.devices[0].deviceId)
        assertEquals("Polar \"H10\" [Chest]", isolated.devices[0].sensorModel)
        assertEquals(200, isolated.devices[0].accRateHz)
        assertEquals("24825632", isolated.devices[1].deviceId)
        assertEquals(52, isolated.devices[1].gyroRateHz)

        // 2. Round-trip with devices[] and omission when devices is empty
        val fullV2 = PolarRawMetadata(
            schemaVersion = 2,
            appVersion = "5.0.0",
            sensorModel = "Polar H10 + Polar Verity Sense",
            firmwareVersion = "Polar H10:3.2.0; Polar Verity Sense:2.1.4",
            streamMode = "LIVE",
            accRateHz = 200,
            gyroRateHz = 52,
            sportId = 1,
            devices = isolated.devices
        )
        assertEquals(fullV2, PolarRawMetadata.fromJsonStringOrNull(fullV2.toJsonString()))
        assertTrue(!PolarRawMetadata(schemaVersion = 1, sensorModel = "H10").toJsonString().contains("\"devices\""))

        // 3. Malformed / unbalanced JSON returns null from fromJsonStringOrNull
        assertNull(PolarRawMetadata.fromJsonStringOrNull("{broken"))
        assertNull(PolarRawMetadata.fromJsonStringOrNull("""{"schemaVersion":2,"devices":[{"deviceId":"A"}"""))
        assertNull(PolarRawMetadata.fromJsonStringOrNull("""{"unknownKey":"only"}"""))

        // 4. Reader applies latest VALID # metadata: update and ignores corrupt inline # metadata: lines; parses both 11-col v1 and 12-col v2 rows
        val file = tempFolder.newFile("v2_inline_meta.polar_raw.csv.gz")
        val initialMeta = PolarRawMetadata(
            schemaVersion = 2,
            sensorModel = "Polar H10",
            accRateHz = 100,
            devices = listOf(PolarRawDeviceMetadata("250FA625", "Polar H10", "3.2.0", 100, 0))
        )
        FileOutputStream(file).use { fos ->
            GZIPOutputStream(fos).use { gzipOut ->
                BufferedWriter(OutputStreamWriter(gzipOut, StandardCharsets.UTF_8)).use { writer ->
                    writer.write("# metadata: ${initialMeta.toJsonString()}\n")
                    writer.write("${RawTelemetryRow.CSV_HEADER_V2}\n")
                    writer.write("1000000000,0,ACC,10,-20,990,,,,,,250FA625\n")
                    writer.write("# metadata: ${fullV2.toJsonString()}\n")
                    writer.write("1020000000,20,GYRO,,,,0.50,-1.20,0.10,,,24825632\n")
                    // Corrupt inline metadata MUST NOT clobber fullV2!
                    writer.write("# metadata: {truncated_corrupt_json\n")
                    // Legacy 11-col row without deviceId also parses cleanly
                    writer.write("1040000000,40,HR,,,,,,,138,\n")
                }
            }
        }

        val session = PolarRawTelemetryReader.readFile(file)
        assertEquals(fullV2, session.metadata)
        assertEquals(3, session.rows.size)
        assertEquals("250FA625", session.rows[0].deviceId)
        assertEquals("24825632", session.rows[1].deviceId)
        assertEquals("", session.rows[2].deviceId)
        assertEquals("CLEANID", RawTelemetryRow.sanitizeDeviceId(" CLEAN,ID\"\n\r "))
        assertEquals("CLEAN_ID", RawTelemetryRow.sanitizeDeviceId(" CLEAN_ID,\"\n\r "))
    }

    @Tst("TST-SET-143.1")
    @Test
    fun probeFile_classifiesLiveOfflineTruncatedMissingMetadataAndDegenerateFiles_TST_SET_143_1() {
        fun writeGzipLines(name: String, lines: List<String>, lineEnding: String = "\n"): File {
            val file = tempFolder.newFile(name)
            FileOutputStream(file).use { fos ->
                GZIPOutputStream(fos, true).use { gzipOut ->
                    BufferedWriter(OutputStreamWriter(gzipOut, StandardCharsets.UTF_8)).use { w ->
                        for (line in lines) {
                            w.write(line)
                            w.write(lineEnding)
                        }
                    }
                }
            }
            return file
        }

        // 1. Valid v1 & v2 LIVE files (including CRLF line endings)
        val liveV1 = writeGzipLines(
            "live_v1.polar_raw.csv.gz",
            listOf(
                "# metadata: ${PolarRawMetadata(schemaVersion = 1, streamMode = "LIVE").toJsonString()}",
                RawTelemetryRow.CSV_HEADER,
                "1000000000,0,ACC,10,-20,990,,,,,,"
            ),
            lineEnding = "\r\n"
        )
        val probeV1 = PolarRawTelemetryReader.probeFile(liveV1)
        assertTrue(probeV1.hasValidDataRow)
        assertEquals("LIVE", probeV1.streamMode)
        assertTrue(probeV1.isNonEmptyLiveSidecar)

        val liveV2 = writeGzipLines(
            "live_v2.polar_raw.csv.gz",
            listOf(
                "# metadata: ${PolarRawMetadata(schemaVersion = 2, streamMode = "LIVE").toJsonString()}",
                RawTelemetryRow.CSV_HEADER_V2,
                "1000000000,0,ACC,10,-20,990,,,,,,250FA637"
            )
        )
        assertTrue(PolarRawTelemetryReader.probeFile(liveV2).isNonEmptyLiveSidecar)

        // 2. Crash-truncated live .tmp stream (missing 8-byte RFC-1952 trailer + partial trailing row)
        val fullLiveBytes = ByteArrayOutputStream().use { baos ->
            GZIPOutputStream(baos, true).use { gzipOut ->
                BufferedWriter(OutputStreamWriter(gzipOut, StandardCharsets.UTF_8)).use { w ->
                    w.write("# metadata: ${PolarRawMetadata(schemaVersion = 2, streamMode = "LIVE").toJsonString()}\n")
                    w.write("${RawTelemetryRow.CSV_HEADER_V2}\n")
                    w.write("1000000000,0,ACC,10,-20,990,,,,,,250FA637\n")
                    w.flush()
                    w.write("1005000000,5,ACC,15,")
                    w.flush()
                }
            }
            baos.toByteArray()
        }
        val truncatedTmp = tempFolder.newFile("truncated.polar_raw.csv.gz.tmp")
        FileOutputStream(truncatedTmp).use { it.write(fullLiveBytes, 0, fullLiveBytes.size - 8) }
        val probeTmp = PolarRawTelemetryReader.probeFile(truncatedTmp)
        assertTrue(probeTmp.hasValidDataRow)
        assertEquals("LIVE", probeTmp.streamMode)
        assertTrue(probeTmp.isNonEmptyLiveSidecar)

        // 3. Missing / corrupt metadata with valid row -> fail-safe treated as live
        val noMeta = writeGzipLines(
            "no_meta.polar_raw.csv.gz",
            listOf(
                "# metadata: {corrupt",
                RawTelemetryRow.CSV_HEADER_V2,
                "1000000000,0,HR,,,,,,,142,,250FA637"
            )
        )
        val probeNoMeta = PolarRawTelemetryReader.probeFile(noMeta)
        assertTrue(probeNoMeta.hasValidDataRow)
        assertNull(probeNoMeta.streamMode)
        assertTrue(probeNoMeta.isNonEmptyLiveSidecar)

        // 4. Explicit OFFLINE sidecar -> hasValidDataRow = true, isNonEmptyLiveSidecar = false
        val offlineFile = writeGzipLines(
            "offline.polar_raw.csv.gz",
            listOf(
                "# metadata: ${PolarRawMetadata(schemaVersion = 2, streamMode = "OFFLINE").toJsonString()}",
                RawTelemetryRow.CSV_HEADER_V2,
                "1700000000800000000,800,RR,,,,,,,75,800.0,250FA637"
            )
        )
        val probeOffline = PolarRawTelemetryReader.probeFile(offlineFile)
        assertTrue(probeOffline.hasValidDataRow)
        assertEquals("OFFLINE", probeOffline.streamMode)
        assertFalse(probeOffline.isNonEmptyLiveSidecar)

        // 5. Missing, 0-byte, corrupt non-GZIP, and header-only (0 valid rows) files
        assertFalse(PolarRawTelemetryReader.probeFile(File(tempFolder.root, "absent.polar_raw.csv.gz")).isNonEmptyLiveSidecar)
        val emptyFile = tempFolder.newFile("empty_probe.polar_raw.csv.gz")
        assertFalse(PolarRawTelemetryReader.probeFile(emptyFile).isNonEmptyLiveSidecar)
        val corruptFile = tempFolder.newFile("corrupt_probe.polar_raw.csv.gz")
        corruptFile.writeBytes("not a gzip archive".toByteArray(StandardCharsets.UTF_8))
        assertFalse(PolarRawTelemetryReader.probeFile(corruptFile).isNonEmptyLiveSidecar)
        val headerOnly = writeGzipLines(
            "header_only.polar_raw.csv.gz",
            listOf(
                "# metadata: ${PolarRawMetadata(schemaVersion = 2, streamMode = "LIVE").toJsonString()}",
                RawTelemetryRow.CSV_HEADER_V2
            )
        )
        val probeHeaderOnly = PolarRawTelemetryReader.probeFile(headerOnly)
        assertFalse(probeHeaderOnly.hasValidDataRow)
        assertEquals("LIVE", probeHeaderOnly.streamMode)
        assertFalse(probeHeaderOnly.isNonEmptyLiveSidecar)
    }

    @Tst("TST-SET-143.1")
    @Test
    fun probeStream_shortCircuitsOnFirstValidRowWithoutReadingFullLargeArchive_TST_SET_143_1() {
        val largeGzipBytes = ByteArrayOutputStream().use { baos ->
            GZIPOutputStream(baos).use { gzipOut ->
                BufferedWriter(OutputStreamWriter(gzipOut, StandardCharsets.UTF_8)).use { w ->
                    w.write("# metadata: ${PolarRawMetadata(schemaVersion = 2, streamMode = "LIVE", accRateHz = 200).toJsonString()}\n")
                    w.write("${RawTelemetryRow.CSV_HEADER_V2}\n")
                    for (i in 0 until 15_000) {
                        w.write("${1_000_000_000L + i * 5_000_000L},${i * 5},ACC,${(i * 37) % 1000},${-(i * 19) % 1000},${980 + (i % 41)},,,,,,250FA637\n")
                    }
                }
            }
            baos.toByteArray()
        }

        var bytesConsumed = 0
        val countingStream = object : FilterInputStream(ByteArrayInputStream(largeGzipBytes)) {
            override fun read(): Int {
                val r = super.read()
                if (r >= 0) bytesConsumed++
                return r
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val n = super.read(b, off, len)
                if (n > 0) bytesConsumed += n
                return n
            }
        }

        val probe = PolarRawTelemetryReader.probeStream(countingStream)
        assertTrue(probe.hasValidDataRow)
        assertEquals("LIVE", probe.streamMode)
        assertTrue(probe.isNonEmptyLiveSidecar)
        assertTrue(
            "probeStream must short-circuit on first valid row (consumed $bytesConsumed of ${largeGzipBytes.size} bytes)",
            bytesConsumed < largeGzipBytes.size / 4
        )
    }

    @Tst("TST-EXP-059.3", "TST-EXP-059.4")
    @Test
    fun metadata_roundTripsSportFieldsAndReadsLegacyMultiHeaderWithoutBSportOrSportDbId_TST_EXP_059_3_4() {
        // 1. New format preserves sportId and serializes bSportType + sportDbId
        val modern = PolarRawMetadata(
            schemaVersion = 2,
            appVersion = "5.0.0",
            sensorModel = "Polar H10",
            accRateHz = 200,
            gyroRateHz = 52,
            sportId = 1,
            bSportType = "RUN",
            sportDbId = 6L
        )
        val json = modern.toJsonString()
        assertTrue(json.contains("\"sportId\":1"))
        assertTrue(json.contains("\"bSportType\":\"RUN\""))
        assertTrue(json.contains("\"sportDbId\":6"))
        assertEquals(modern, PolarRawMetadata.fromJsonStringOrNull(json))

        // 2. Legacy multi-header file lacking bSportType / sportDbId parses cleanly without error
        val legacyFile = tempFolder.newFile("legacy_multi_header.polar_raw.csv.gz")
        FileOutputStream(legacyFile).use { fos ->
            GZIPOutputStream(fos).use { gzipOut ->
                BufferedWriter(OutputStreamWriter(gzipOut, StandardCharsets.UTF_8)).use { w ->
                    w.write("# metadata: {\"schemaVersion\":2,\"appVersion\":\"5.0.0\",\"accRateHz\":0,\"gyroRateHz\":0,\"sportId\":1}\n")
                    w.write("${RawTelemetryRow.CSV_HEADER_V2}\n")
                    w.write("1000000000,0,HR,,,,,,,138,,250FA637\n")
                    w.write("# metadata: {\"schemaVersion\":2,\"appVersion\":\"5.0.0\",\"accRateHz\":200,\"gyroRateHz\":52,\"sportId\":1}\n")
                    w.write("1005000000,5,ACC,10,20,980,,,,,,250FA637\n")
                }
            }
        }
        val parsed = PolarRawTelemetryReader.readFile(legacyFile)
        assertEquals(1, parsed.metadata.sportId)
        assertEquals("", parsed.metadata.bSportType)
        assertNull(parsed.metadata.sportDbId)
        assertEquals(200, parsed.metadata.accRateHz)
        assertEquals(52, parsed.metadata.gyroRateHz)
        assertEquals(2, parsed.rows.size)
    }
}
