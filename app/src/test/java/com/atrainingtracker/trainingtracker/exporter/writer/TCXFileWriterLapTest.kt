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

package com.atrainingtracker.trainingtracker.exporter.writer

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.helpers.HavePressureSensor
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.exporter.ExportInfo
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.xml.sax.InputSource
import java.io.File
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Unit tests verifying TCX export serialization of lap names and descriptions,
 * schema placement after </Track> and before </Lap>, activity notes placement,
 * and XML special character escaping (REQ-DAT-012, TST-DAT-006, ATT-892).
 */
class TCXFileWriterLapTest {

    private lateinit var mockContext: Context
    private lateinit var mockSummariesDb: WorkoutSummariesDatabaseManager
    private lateinit var mockSamplesDb: WorkoutSamplesDatabaseManager
    private lateinit var mockLapsDb: LapsDatabaseManager
    private lateinit var mockSportTypeDb: SportTypeDatabaseManager
    private lateinit var mockSqlDb: SQLiteDatabase
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getDebug(any()) } returns false
        every { TrainingApplication.getAppName() } returns "aTrainingTracker"

        mockkStatic(HavePressureSensor::class)
        every { HavePressureSensor.havePressureSensor(any()) } returns false

        tempDir = java.nio.file.Files.createTempDirectory("tcx_export_test").toFile()
        mockContext = mockk(relaxed = true)
        every { mockContext.filesDir } returns tempDir

        mockSqlDb = mockk(relaxed = true)

        mockSummariesDb = mockk(relaxed = true)
        every { mockSummariesDb.database } returns mockSqlDb
        mockkStatic(WorkoutSummariesDatabaseManager::class)
        every { WorkoutSummariesDatabaseManager.getInstance(any()) } returns mockSummariesDb

        mockSamplesDb = mockk(relaxed = true)
        every { mockSamplesDb.database } returns mockSqlDb
        mockkStatic(WorkoutSamplesDatabaseManager::class)
        every { WorkoutSamplesDatabaseManager.getInstance(any()) } returns mockSamplesDb
        every { WorkoutSamplesDatabaseManager.getTableName(any()) } answers { "samples_" + firstArg<String>() }

        mockLapsDb = mockk(relaxed = true)
        every { mockLapsDb.database } returns mockSqlDb
        mockkStatic(LapsDatabaseManager::class)
        every { LapsDatabaseManager.getInstance(any()) } returns mockLapsDb

        mockSportTypeDb = mockk(relaxed = true)
        every { mockSportTypeDb.getTcxName(any()) } returns "Running"
        every { mockSportTypeDb.getBSportType(any()) } returns BSportType.RUN
        mockkStatic(SportTypeDatabaseManager::class)
        every { SportTypeDatabaseManager.getInstance(any()) } returns mockSportTypeDb
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
        unmockkAll()
    }

    @Test
    fun testEscapeXml() {
        assertEquals("A &amp; B", TCXFileWriter.escapeXml("A & B"))
        assertEquals("&lt;tag&gt;", TCXFileWriter.escapeXml("<tag>"))
        assertEquals("&quot;hello&quot; &apos;world&apos;", TCXFileWriter.escapeXml("\"hello\" 'world'"))
        assertEquals("", TCXFileWriter.escapeXml(null))
        assertEquals("Plain text", TCXFileWriter.escapeXml("Plain text"))
    }

    @Test
    fun testTcxExportSerializesLapNotesExtensionsAndActivityNotes() {
        val workoutId = 1001L
        val fileBaseName = "test_workout_20260912"

        // Setup mock summary cursor
        val summaryCursor = mockk<Cursor>(relaxed = true)
        every { summaryCursor.moveToFirst() } returns true
        val summaryColumns = mapOf(
            WorkoutSummaries.C_ID to "1001",
            WorkoutSummaries.SPORT_ID to "1",
            WorkoutSummaries.TRAINER to "0",
            WorkoutSummaries.TIME_START to "2026-09-12 10:00:00",
            WorkoutSummaries.TIME_TOTAL_s to "900",
            WorkoutSummaries.GC_DATA to "-DSHCPNAG",
            WorkoutSummaries.GOAL to "",
            WorkoutSummaries.METHOD to "",
            WorkoutSummaries.DISTANCE_TOTAL_m to "3500",
            WorkoutSummaries.DESCRIPTION to "Morning progression ride & run",
            WorkoutSummaries.WORKOUT_NAME to ""
        )
        val columnIndices = summaryColumns.keys.toList()
        columnIndices.forEachIndexed { index, col ->
            every { summaryCursor.getColumnIndex(col) } returns index
            every { summaryCursor.getColumnIndexOrThrow(col) } returns index
            every { summaryCursor.getString(index) } returns summaryColumns[col]!!
            every { summaryCursor.getLong(index) } returns (summaryColumns[col]!!.toLongOrNull() ?: 0L)
            every { summaryCursor.getInt(index) } returns (summaryColumns[col]!!.toIntOrNull() ?: 0)
        }

        every { mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any()) } returns summaryCursor

        // Setup mock samples cursor (2 trackpoints in lap 1, 2 trackpoints in lap 2)
        val sampleCursor = mockk<Cursor>(relaxed = true)
        every { sampleCursor.count } returns 4
        var sampleRow = -1
        every { sampleCursor.moveToNext() } answers {
            sampleRow++
            sampleRow < 4
        }
        every { sampleCursor.getColumnIndexOrThrow(SensorType.LAP_NR.name) } returns 0
        every { sampleCursor.getInt(0) } answers {
            if (sampleRow < 2) 1 else 2
        }
        every { sampleCursor.getColumnIndexOrThrow(WorkoutSamplesDbHelper.TIME) } returns 1
        every { sampleCursor.getString(1) } answers {
            when (sampleRow) {
                0 -> "2026-09-12 10:00:00"
                1 -> "2026-09-12 10:04:00"
                2 -> "2026-09-12 10:05:00"
                else -> "2026-09-12 10:15:00"
            }
        }
        every { sampleCursor.getColumnIndexOrThrow(SensorType.LATITUDE.name) } returns 2
        every { sampleCursor.getDouble(2) } returns 48.0
        every { sampleCursor.getColumnIndexOrThrow(SensorType.LONGITUDE.name) } returns 3
        every { sampleCursor.getDouble(3) } returns 11.0
        every { sampleCursor.getColumnIndexOrThrow(SensorType.DISTANCE_m.name) } returns 4
        every { sampleCursor.getDouble(4) } answers {
            (sampleRow * 1000).toDouble()
        }
        every { mockSqlDb.query(match { it != WorkoutSummaries.TABLE }, any(), any(), any(), any(), any(), any()) } returns sampleCursor

        // Setup LapsDatabaseManager.getLaps
        val lapsList = listOf(
            LapData(
                id = 1L,
                workoutId = workoutId,
                lapNr = 1L,
                timeStart = "2026-09-12 10:00:00",
                timeTotalS = 300,
                distanceTotalM = 1000.0,
                speedAverageMps = 3.33,
                name = "Warm-up",
                description = "10m easy Zone 1"
            ),
            LapData(
                id = 2L,
                workoutId = workoutId,
                lapNr = 2L,
                timeStart = "2026-09-12 10:05:00",
                timeTotalS = 600,
                distanceTotalM = 2500.0,
                speedAverageMps = 4.16,
                name = "Hill & Climb",
                description = "Zone 4 <hard> \"tempo\" 'efforts'"
            )
        )
        every { mockLapsDb.getLaps(workoutId) } returns lapsList

        val exportInfo = ExportInfo(fileBaseName, FileFormat.TCX, ExportType.FILE)
        val writer = TCXFileWriter(mockContext)

        val result = writer.export(exportInfo)
        assertTrue("Export must succeed: ${result.answer()}", result.success())

        val exportedFile = File(tempDir, exportInfo.shortPath)
        assertTrue("Exported file must exist", exportedFile.exists())

        val xml = exportedFile.readText()
        println("GENERATED XML:\n$xml")

        // 1. Verify schema sequence for Lap 0: </Track> followed by <Notes>, then <Extensions>, then </Lap>
        val trackClose0 = xml.indexOf("</Track>")
        val lapNotes0 = xml.indexOf("<Notes>[Warm-up] 10m easy Zone 1</Notes>")
        val lapExt0 = xml.indexOf("<att:LapExtension xmlns:att=\"http://atrainingtracker.com/xmlschemas/TrainingCenterDatabaseExtensions/v1\">")
        val lapClose0 = xml.indexOf("</Lap>")

        assertTrue("</Track> must appear before lap <Notes>", trackClose0 < lapNotes0)
        assertTrue("Lap <Notes> must appear before <Extensions>", lapNotes0 < lapExt0)
        assertTrue("<Extensions> must appear before </Lap>", lapExt0 < lapClose0)

        // 2. Verify structured extension tags in Lap 0
        assertTrue("Must contain <att:Name>Warm-up</att:Name>", xml.contains("<att:Name>Warm-up</att:Name>"))
        assertTrue("Must contain <att:Description>10m easy Zone 1</att:Description>", xml.contains("<att:Description>10m easy Zone 1</att:Description>"))

        // 3. Verify XML escaping in Lap 1
        assertTrue(
            "Must contain XML-escaped notes for Lap 1",
            xml.contains("<Notes>[Hill &amp; Climb] Zone 4 &lt;hard&gt; &quot;tempo&quot; &apos;efforts&apos;</Notes>")
        )
        assertTrue(
            "Must contain XML-escaped structured Name for Lap 1",
            xml.contains("<att:Name>Hill &amp; Climb</att:Name>")
        )
        assertTrue(
            "Must contain XML-escaped structured Description for Lap 1",
            xml.contains("<att:Description>Zone 4 &lt;hard&gt; &quot;tempo&quot; &apos;efforts&apos;</att:Description>")
        )

        // 4. Verify activity-level notes placed before </Activity>
        val actNotes = xml.indexOf("<Notes>Morning progression ride &amp; run</Notes>")
        val actClose = xml.indexOf("</Activity>")
        val lastLapClose = xml.lastIndexOf("</Lap>")

        assertTrue("Activity <Notes> must appear after last </Lap>", lastLapClose < actNotes)
        assertTrue("Activity <Notes> must appear before </Activity>", actNotes < actClose)
    }

    @Test
    fun testTcxExportWithLapNameOnly() {
        val workoutId = 1002L
        val fileBaseName = "test_workout_name_only"

        val summaryCursor = mockk<Cursor>(relaxed = true)
        every { summaryCursor.moveToFirst() } returns true
        val summaryColumns = mapOf(
            WorkoutSummaries.C_ID to "1002",
            WorkoutSummaries.SPORT_ID to "1",
            WorkoutSummaries.TRAINER to "0",
            WorkoutSummaries.TIME_START to "2026-09-12 10:00:00",
            WorkoutSummaries.TIME_TOTAL_s to "300",
            WorkoutSummaries.GC_DATA to "-DSHCPNAG",
            WorkoutSummaries.GOAL to "",
            WorkoutSummaries.METHOD to "",
            WorkoutSummaries.DISTANCE_TOTAL_m to "1000",
            WorkoutSummaries.DESCRIPTION to "",
            WorkoutSummaries.WORKOUT_NAME to ""
        )
        val columnIndices = summaryColumns.keys.toList()
        columnIndices.forEachIndexed { index, col ->
            every { summaryCursor.getColumnIndex(col) } returns index
            every { summaryCursor.getColumnIndexOrThrow(col) } returns index
            every { summaryCursor.getString(index) } returns summaryColumns[col]!!
            every { summaryCursor.getLong(index) } returns (summaryColumns[col]!!.toLongOrNull() ?: 0L)
            every { summaryCursor.getInt(index) } returns (summaryColumns[col]!!.toIntOrNull() ?: 0)
        }

        every { mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any()) } returns summaryCursor

        val sampleCursor = mockk<Cursor>(relaxed = true)
        every { sampleCursor.count } returns 2
        var sampleRow = -1
        every { sampleCursor.moveToNext() } answers {
            sampleRow++
            sampleRow < 2
        }
        every { sampleCursor.getColumnIndexOrThrow(SensorType.LAP_NR.name) } returns 0
        every { sampleCursor.getInt(0) } returns 1
        every { sampleCursor.getColumnIndexOrThrow(WorkoutSamplesDbHelper.TIME) } returns 1
        every { sampleCursor.getString(1) } returns "2026-09-12 10:00:00"
        every { sampleCursor.isNull(any()) } returns true

        every { mockSqlDb.query(match { it != WorkoutSummaries.TABLE }, any(), any(), any(), any(), any(), any()) } returns sampleCursor

        val lapsList = listOf(
            LapData(
                id = 1L,
                workoutId = workoutId,
                lapNr = 1L,
                timeStart = "2026-09-12 10:00:00",
                timeTotalS = 300,
                distanceTotalM = 1000.0,
                speedAverageMps = 3.33,
                name = "Recovery Spin",
                description = null
            )
        )
        every { mockLapsDb.getLaps(workoutId) } returns lapsList

        val exportInfo = ExportInfo(fileBaseName, FileFormat.TCX, ExportType.FILE)
        val writer = TCXFileWriter(mockContext)

        val result = writer.export(exportInfo)
        assertTrue("Export must succeed: ${result.answer()}", result.success())

        val xml = File(tempDir, exportInfo.shortPath).readText()

        assertTrue("Must contain [Recovery Spin] in <Notes>", xml.contains("<Notes>[Recovery Spin]</Notes>"))
        assertTrue("Must contain <att:Name>Recovery Spin</att:Name>", xml.contains("<att:Name>Recovery Spin</att:Name>"))
        assertTrue("Must NOT contain <att:Description>", !xml.contains("<att:Description>"))
    }

    @Test
    @Tst("TST-EXP-054.4")
    fun testTcxExportZeroBasedSingleLapFitImportedWorkout_emitsValidLapAndTrackWrapper() {
        val workoutId = 1003L
        val fileBaseName = "test_fit_imported_single_lap_0"
        stubSummaryAndSamples(
            workoutId = workoutId,
            lapNumbers = listOf(0, 0),
            times = listOf("2026-12-01 08:00:00", "2026-12-01 08:05:00"),
            laps = listOf(
                LapData(
                    id = 10L,
                    workoutId = workoutId,
                    lapNr = 0L,
                    timeStart = "2026-12-01 08:00:00",
                    timeTotalS = 300,
                    distanceTotalM = 1000.0,
                    speedAverageMps = 3.33,
                    name = "FIT Lap 0",
                    description = null
                )
            )
        )

        val exportInfo = ExportInfo(fileBaseName, FileFormat.TCX, ExportType.FILE)
        val result = TCXFileWriter(mockContext).export(exportInfo)
        assertTrue("Export must succeed: ${result.answer()}", result.success())

        val xml = File(tempDir, exportInfo.shortPath).readText()
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(InputSource(StringReader(xml)))
        val lapNodes = doc.getElementsByTagName("Lap")
        val trackNodes = doc.getElementsByTagName("Track")
        val trackpointNodes = doc.getElementsByTagName("Trackpoint")

        assertEquals("0-based single-lap FIT workout must emit 1 <Lap>", 1, lapNodes.length)
        assertEquals("0-based single-lap FIT workout must emit 1 <Track>", 1, trackNodes.length)
        assertEquals("Must emit 2 <Trackpoint> entries", 2, trackpointNodes.length)
        for (i in 0 until trackpointNodes.length) {
            assertEquals(
                "Every <Trackpoint> must be nested inside <Track>",
                "Track",
                trackpointNodes.item(i).parentNode.nodeName
            )
        }
        assertTrue("Must emit Lap 0 name extension", xml.contains("<att:Name>FIT Lap 0</att:Name>"))
    }

    @Test
    @Tst("TST-EXP-054.4")
    fun testTcxExportZeroBasedMultiLapFitImportedWorkout_emitsDistinctLap0AndLap1Wrappers() {
        val workoutId = 1004L
        val fileBaseName = "test_fit_imported_multi_lap_0_1"
        stubSummaryAndSamples(
            workoutId = workoutId,
            lapNumbers = listOf(0, 0, 1, 1),
            times = listOf(
                "2026-12-01 09:00:00",
                "2026-12-01 09:04:00",
                "2026-12-01 09:05:00",
                "2026-12-01 09:10:00"
            ),
            laps = listOf(
                LapData(
                    id = 20L,
                    workoutId = workoutId,
                    lapNr = 0L,
                    timeStart = "2026-12-01 09:00:00",
                    timeTotalS = 300,
                    distanceTotalM = 1000.0,
                    speedAverageMps = 3.33,
                    name = "Warmup 0",
                    description = null
                ),
                LapData(
                    id = 21L,
                    workoutId = workoutId,
                    lapNr = 1L,
                    timeStart = "2026-12-01 09:05:00",
                    timeTotalS = 300,
                    distanceTotalM = 1200.0,
                    speedAverageMps = 4.0,
                    name = "Tempo 1",
                    description = null
                )
            )
        )

        val exportInfo = ExportInfo(fileBaseName, FileFormat.TCX, ExportType.FILE)
        val result = TCXFileWriter(mockContext).export(exportInfo)
        assertTrue("Export must succeed: ${result.answer()}", result.success())

        val xml = File(tempDir, exportInfo.shortPath).readText()
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(InputSource(StringReader(xml)))
        val lapNodes = doc.getElementsByTagName("Lap")
        val trackNodes = doc.getElementsByTagName("Track")
        val trackpointNodes = doc.getElementsByTagName("Trackpoint")

        assertEquals("0-based multi-lap FIT workout must emit 2 <Lap> elements", 2, lapNodes.length)
        assertEquals("0-based multi-lap FIT workout must emit 2 <Track> elements", 2, trackNodes.length)
        assertEquals("Must emit 4 <Trackpoint> entries", 4, trackpointNodes.length)
        for (i in 0 until trackpointNodes.length) {
            assertEquals(
                "Every <Trackpoint> must be nested inside <Track>",
                "Track",
                trackpointNodes.item(i).parentNode.nodeName
            )
        }
        assertTrue("Must emit Lap 0 name", xml.contains("<att:Name>Warmup 0</att:Name>"))
        assertTrue("Must emit Lap 1 name", xml.contains("<att:Name>Tempo 1</att:Name>"))
    }

    @Test
    @Tst("TST-MIG-068.4")
    fun testTcxExport_singleLapZero_emitsOpeningLapAndTrackBeforeTrackpoint_TST_MIG_068_4() {
        val workoutId = 10640L
        val fileBaseName = "test_single_lap_zero"
        stubSummaryAndSamples(
            workoutId = workoutId,
            lapNumbers = listOf(0, 0),
            times = listOf("2026-12-18 06:00:00", "2026-12-18 06:01:00"),
            laps = listOf(
                LapData(
                    id = 1L,
                    workoutId = workoutId,
                    lapNr = 0L,
                    timeStart = "2026-12-18 06:00:00",
                    timeTotalS = 60,
                    distanceTotalM = 500.0,
                    speedAverageMps = 8.33,
                    name = null,
                    description = null
                )
            )
        )

        val exportInfo = ExportInfo(fileBaseName, FileFormat.TCX, ExportType.FILE)
        val result = TCXFileWriter(mockContext).export(exportInfo)
        assertTrue("Export must succeed: ${result.answer()}", result.success())

        val xml = File(tempDir, exportInfo.shortPath).readText()
        val lapOpenIdx = xml.indexOf("<Lap StartTime=")
        val trackOpenIdx = xml.indexOf("<Track>")
        val tpOpenIdx = xml.indexOf("<Trackpoint>")
        val trackCloseIdx = xml.indexOf("</Track>")
        val lapCloseIdx = xml.indexOf("</Lap>")

        assertTrue("Lap 0 export must emit <Lap StartTime=...>", lapOpenIdx >= 0)
        assertTrue("Lap 0 export must emit <Track> after <Lap>", trackOpenIdx > lapOpenIdx)
        assertTrue("<Track> must precede first <Trackpoint>", tpOpenIdx > trackOpenIdx)
        assertTrue("</Track> must follow <Trackpoint>", trackCloseIdx > tpOpenIdx)
        assertTrue("</Lap> must follow </Track>", lapCloseIdx > trackCloseIdx)

        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(InputSource(StringReader(xml)))
        assertEquals(1, doc.getElementsByTagName("Lap").length)
        assertEquals(1, doc.getElementsByTagName("Track").length)
        assertEquals(2, doc.getElementsByTagName("Trackpoint").length)
    }

    private fun stubSummaryAndSamples(
        workoutId: Long,
        lapNumbers: List<Int>,
        times: List<String>,
        laps: List<LapData>
    ) {
        val summaryCursor = mockk<Cursor>(relaxed = true)
        every { summaryCursor.moveToFirst() } returns true
        val summaryColumns = mapOf(
            WorkoutSummaries.C_ID to workoutId.toString(),
            WorkoutSummaries.SPORT_ID to "1",
            WorkoutSummaries.TRAINER to "0",
            WorkoutSummaries.TIME_START to times.first(),
            WorkoutSummaries.TIME_TOTAL_s to "600",
            WorkoutSummaries.GC_DATA to "-DSHCPNAG",
            WorkoutSummaries.GOAL to "",
            WorkoutSummaries.METHOD to "",
            WorkoutSummaries.DISTANCE_TOTAL_m to "2200",
            WorkoutSummaries.DESCRIPTION to "",
            WorkoutSummaries.WORKOUT_NAME to ""
        )
        summaryColumns.keys.toList().forEachIndexed { index, col ->
            every { summaryCursor.getColumnIndex(col) } returns index
            every { summaryCursor.getColumnIndexOrThrow(col) } returns index
            every { summaryCursor.getString(index) } returns summaryColumns[col]!!
            every { summaryCursor.getLong(index) } returns (summaryColumns[col]!!.toLongOrNull() ?: 0L)
            every { summaryCursor.getInt(index) } returns (summaryColumns[col]!!.toIntOrNull() ?: 0)
        }
        every { mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any()) } returns summaryCursor

        val sampleCursor = mockk<Cursor>(relaxed = true)
        every { sampleCursor.count } returns lapNumbers.size
        var sampleRow = -1
        every { sampleCursor.moveToNext() } answers {
            sampleRow++
            sampleRow < lapNumbers.size
        }
        every { sampleCursor.getColumnIndexOrThrow(any()) } returns -1
        every { sampleCursor.getColumnIndex(any()) } returns -1
        every { sampleCursor.getColumnIndexOrThrow(SensorType.LAP_NR.name) } returns 0
        every { sampleCursor.getColumnIndex(SensorType.LAP_NR.name) } returns 0
        every { sampleCursor.isNull(0) } returns false
        every { sampleCursor.getInt(0) } answers { lapNumbers[sampleRow] }
        every { sampleCursor.getColumnIndexOrThrow(WorkoutSamplesDbHelper.TIME) } returns 1
        every { sampleCursor.getColumnIndex(WorkoutSamplesDbHelper.TIME) } returns 1
        every { sampleCursor.isNull(1) } returns false
        every { sampleCursor.getString(1) } answers { times[sampleRow] }
        every { sampleCursor.getColumnIndexOrThrow(SensorType.DISTANCE_m.name) } returns 2
        every { sampleCursor.getColumnIndex(SensorType.DISTANCE_m.name) } returns 2
        every { sampleCursor.isNull(2) } returns false
        every { sampleCursor.getDouble(2) } answers { (sampleRow * 500).toDouble() }

        every { mockSqlDb.query(match { it != WorkoutSummaries.TABLE }, any(), any(), any(), any(), any(), any()) } returns sampleCursor
        every { mockLapsDb.getLaps(workoutId) } returns laps
    }
}
