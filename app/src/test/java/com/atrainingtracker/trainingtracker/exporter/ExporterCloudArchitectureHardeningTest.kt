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

package com.atrainingtracker.trainingtracker.exporter

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.helpers.HavePressureSensor
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesRepositoryDao
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.exporter.writer.CSVFileWriter
import com.atrainingtracker.trainingtracker.exporter.writer.FitRaceResultCodec
import com.atrainingtracker.trainingtracker.exporter.writer.GCFileWriter
import com.atrainingtracker.trainingtracker.exporter.writer.GPXFileWriter
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaActivity
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaActivityParser
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaSegmentEffort
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.toJson
import com.atrainingtracker.trainingtracker.repositories.AbortableSampleConsumer
import com.atrainingtracker.trainingtracker.repositories.ExportNotificationPort
import com.atrainingtracker.trainingtracker.repositories.ExportableWorkoutSnapshot
import com.atrainingtracker.trainingtracker.repositories.RaceResult
import com.atrainingtracker.trainingtracker.repositories.RawSampleRowIterator
import com.atrainingtracker.trainingtracker.repositories.RawSampleRowView
import com.atrainingtracker.trainingtracker.repositories.RawSampleTableConsumer
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.repositories.StravaUploadPersistencePort
import com.atrainingtracker.trainingtracker.repositories.TriathlonSplits
import com.atrainingtracker.trainingtracker.repositories.WorkoutExportHeader
import com.atrainingtracker.trainingtracker.repositories.WorkoutRepository
import com.atrainingtracker.trainingtracker.repositories.WorkoutSampleRecord
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.util.RadarTrafficSummaryFormatter
import com.garmin.fit.DeveloperDataIdMesg
import com.garmin.fit.DeveloperField
import com.garmin.fit.FileEncoder
import com.garmin.fit.Fit
import com.garmin.fit.SessionMesg
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.io.Writer
import java.nio.file.Files
import java.text.ParseException

/**
 * Pure-JVM unit and behavioral hardening tests for ATT-10197 (`REQ-ARC-015`, `TST-ARC-015`).
 */
class ExporterCloudArchitectureHardeningTest {

    @After
    fun tearDown() {
        ExportNotificationPort.register(null)
        StravaUploadPersistencePort.registerProvider(null)
        SportTypesRepository.resetForTesting(null)
        WorkoutRepository.resetForTesting(null)
        unmockkAll()
    }

    @Test
    @Tst("TST-ARC-015.1")
    fun testExportNotificationPort_dispatchesAndResets() {
        val mockContext = mockk<Context>(relaxed = true)
        val info = ExportInfo("2026-12-31_00-00-00", FileFormat.GPX, ExportType.FILE)
        val handler = mockk<(Context, ExportInfo, Boolean) -> Unit>(relaxed = true)

        ExportNotificationPort.register(handler)
        ExportNotificationPort.updateNotification(mockContext, info, false)

        verify(exactly = 1) { handler.invoke(mockContext, info, false) }

        ExportNotificationPort.register(null)
        ExportNotificationPort.updateNotification(mockContext, info, true)
        verify(exactly = 0) { handler.invoke(mockContext, info, true) }
    }

    @Test
    @Tst("TST-ARC-015.1")
    fun testStravaUploadPersistencePort_delegatesToProviderAndFallsBackToDirectSqlite() {
        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.applicationContext } returns mockContext

        // 1. Registered provider path
        val port = mockk<StravaUploadPersistencePort>(relaxed = true)
        StravaUploadPersistencePort.registerProvider { port }

        val resolved = StravaUploadPersistencePort.resolve(mockContext)
        resolved.updateStravaUploadId("workout_1", "up_99")
        resolved.updateStravaStatus("workout_1", "Uploaded")

        verify(exactly = 1) { port.updateStravaUploadId("workout_1", "up_99") }
        verify(exactly = 1) { port.updateStravaStatus("workout_1", "Uploaded") }

        // 2. Unbootstrapped fallback path (DirectSqliteStravaUploadPort -> StravaUploadDbHelper)
        StravaUploadPersistencePort.registerProvider(null)
        val mockDbHelper = mockk<StravaUploadDbHelper>(relaxed = true)
        every { mockDbHelper.getActivityId("workout_2") } returns "act_777"
        mockkStatic(StravaUploadDbHelper::class)
        every { StravaUploadDbHelper.getInstance(mockContext) } returns mockDbHelper

        val fallbackPort = StravaUploadPersistencePort.resolve(mockContext)
        assertEquals("act_777", fallbackPort.getStravaActivityId("workout_2"))
        fallbackPort.updateStravaUploadId("workout_2", "up_2")
        fallbackPort.updateStravaStatus("workout_2", "Processing")
        fallbackPort.updateStravaActivityId("workout_2", "act_777")
        fallbackPort.updateStravaActivityData("workout_2", "{\"id\":777}")

        verify(exactly = 1) { mockDbHelper.getActivityId("workout_2") }
        verify(exactly = 1) { mockDbHelper.updateUploadId("workout_2", "up_2") }
        verify(exactly = 1) { mockDbHelper.updateStatus("workout_2", "Processing") }
        verify(exactly = 1) { mockDbHelper.updateActivityId("workout_2", "act_777") }
        verify(exactly = 1) { mockDbHelper.updateStravaActivityData("workout_2", "{\"id\":777}") }
    }

    @Test
    @Tst("TST-ARC-015.1")
    fun testDomainRelocations_fitRaceCodecFormatterAndStravaActivityBehavior() {
        assertTrue(
            "WorkoutData must implement ExportableWorkoutSnapshot",
            ExportableWorkoutSnapshot::class.java.isAssignableFrom(WorkoutData::class.java)
        )

        // Behavioral FitRaceResultCodec round-trip with RaceResult.TRIATHLON_STORAGE_KEY
        val encoder = mockk<FileEncoder>(relaxed = true)
        val raceResult = RaceResult(
            bSport = RaceResult.TRIATHLON_STORAGE_KEY,
            officialDistanceM = 51500.0,
            officialTimeMs = 7_500_000L,
            placeOverall = 12,
            triathlonSplits = TriathlonSplits(
                swimTimeMs = 1_500_000L,
                swimDistanceM = 1500.0,
                t1TimeMs = 120_000L,
                bikeTimeMs = 3_900_000L,
                bikeDistanceM = 40000.0,
                t2TimeMs = 90_000L,
                runTimeMs = 1_890_000L,
                runDistanceM = 10000.0
            )
        )
        val prepared = FitRaceResultCodec.prepareFieldDescriptions(encoder, raceResult)!!
        val sessionMesg = SessionMesg()
        val devDataId = DeveloperDataIdMesg().apply { developerDataIndex = FitRaceResultCodec.DEV_DATA_INDEX }
        FitRaceResultCodec.attachToSession(sessionMesg, devDataId, prepared)
        val decoder = FitRaceResultCodec.Decoder()
        for (field: DeveloperField in sessionMesg.developerFields) {
            decoder.consume(field)
        }
        val decoded = decoder.buildOrNull()!!
        assertTrue("Decoded RaceResult must recognize triathlon sport", decoded.isTriathlon())
        assertEquals(RaceResult.TRIATHLON_STORAGE_KEY, decoded.bSport)
        assertEquals(51500.0, decoded.officialDistanceM!!, 1e-6)
        assertEquals(12, decoded.placeOverall)
        assertEquals(40000.0, decoded.triathlonSplits!!.bikeDistanceM!!, 1e-6)

        // Behavioral RadarTrafficSummaryFormatter verification
        val mockCtx = mockk<Context>(relaxed = true)
        every { mockCtx.getString(R.string.radar_summary_header, any(), any()) } answers {
            val args = secondArg<Array<Any>>()
            "Radar: ${args[0]} vehicles (${args[1]}/km)"
        }
        every { mockCtx.getString(R.string.radar_summary_close_passes_singular, any()) } answers {
            val args = secondArg<Array<Any>>()
            "1 close pass (${args[0]}m)"
        }
        every { mockCtx.getString(R.string.radar_summary_max_speed_simple, any()) } answers {
            val args = secondArg<Array<Any>>()
            "max ${args[0]} km/h"
        }
        assertNull(RadarTrafficSummaryFormatter.format(null, mockCtx))
        val formatted = RadarTrafficSummaryFormatter.format(
            com.atrainingtracker.trainingtracker.repositories.RadarTrafficSummary(
                totalVehicles = 4,
                vehiclesPerKm = 2.5,
                maxVehicleSpeedMps = 20.0,
                closePassCount = 1,
                minPassingDistanceM = 1.25
            ),
            mockCtx
        )
        assertTrue("Formatted summary must contain vehicle count", formatted!!.contains("4 vehicles"))
        assertTrue("Formatted summary must contain max speed", formatted.contains("72 km/h"))

        // Relocated StravaActivity JSON round-trip
        val stravaJson = StravaActivity(
            id = 123L,
            segmentEfforts = listOf(
                StravaSegmentEffort(name = "Hawk Hill", elapsedTimeSec = 310, prRank = 1, komRank = null)
            )
        ).toJson(version = 2)
        val parsed = StravaActivityParser.parse(stravaJson)!!
        assertEquals(123L, parsed.id)
        assertEquals("Hawk Hill", parsed.segmentEfforts.single().name)
    }

    @Test
    @Tst("TST-ARC-015.2")
    fun testWorkoutRepositoryAndSampleRecord_exposeCanonicalMetadataAndAbortableStreaming() {
        assertEquals("fileBaseName", WorkoutRepository.COLUMN_FILE_BASE_NAME)
        assertTrue(WorkoutRepository.isSampleMetadataColumn("_id"))
        assertTrue(WorkoutRepository.isSampleMetadataColumn("time"))
        assertFalse(WorkoutRepository.isSampleMetadataColumn("SPEED_mps"))

        val record = WorkoutSampleRecord(
            time = "2026-12-31 07:00:01",
            timeTotalS = 15,
            torque = 24.5
        )
        assertEquals(15, record.timeTotalS)
        assertEquals(24.5, record.torque!!, 1e-6)

        // Behavioral early-exit check in WorkoutSamplesRepositoryDao
        val mockCtx = mockk<Context>(relaxed = true)
        val mockSamplesMgr = mockk<WorkoutSamplesDatabaseManager>(relaxed = true)
        val mockDb = mockk<SQLiteDatabase>(relaxed = true)
        val mockCursor = mockk<Cursor>(relaxed = true)
        var moveCalls = 0
        every { mockCursor.columnNames } returns arrayOf("TIME_TOTAL", "HR")
        every { mockCursor.getColumnIndex(any()) } returns -1
        every { mockCursor.getColumnIndex("TIME_TOTAL") } returns 0
        every { mockCursor.getColumnIndex("HR") } returns 1
        every { mockCursor.isNull(any()) } returns false
        every { mockCursor.getInt(0) } answers { moveCalls }
        every { mockCursor.getInt(1) } returns 140
        every { mockCursor.moveToNext() } answers {
            moveCalls++
            moveCalls <= 5
        }
        every { mockSamplesMgr.database } returns mockDb
        every { mockDb.query(any(), any(), any(), any(), any(), any(), any()) } returns mockCursor
        mockkStatic(WorkoutSamplesDatabaseManager::class)
        every { WorkoutSamplesDatabaseManager.getInstance(mockCtx) } returns mockSamplesMgr
        every { WorkoutSamplesDatabaseManager.getTableName(any()) } returns "samples_test"

        val dao = WorkoutSamplesRepositoryDao { mockSamplesMgr }
        var rawVisited = 0
        dao.streamRawSampleTable("test", RawSampleTableConsumer { _, rows ->
            rows.forEach {
                rawVisited++
                false // abort after first row
            }
        })
        assertEquals("streamRawSampleTable must abort cursor scan after first false", 1, rawVisited)
        assertEquals("moveToNext must stop after first row", 1, moveCalls)

        moveCalls = 0
        var sampleVisited = 0
        dao.streamSampleRowsWhile("test") {
            sampleVisited++
            false // abort after first row
        }
        assertEquals("streamSampleRowsWhile must abort cursor scan after first false", 1, sampleVisited)
        assertEquals("moveToNext must stop after first row", 1, moveCalls)
    }

    @Test
    @Tst("TST-ARC-015.2")
    fun testCsvGcGpxWriters_abortScanOnFirstErrorAndPreserveWriteExceptionOverCloseException() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getDebug(any()) } returns false
        every { TrainingApplication.getAppName() } returns "aTrainingTracker"
        mockkStatic(HavePressureSensor::class)
        every { HavePressureSensor.havePressureSensor(any()) } returns false
        val mockSportRepo = mockk<SportTypesRepository>(relaxed = true)
        every { mockSportRepo.getBSportType(any()) } returns BSportType.BIKE
        every { mockSportRepo.getGcName(any()) } returns "Bike"
        SportTypesRepository.resetForTesting(mockSportRepo)

        val tempDir = Files.createTempDirectory("writer_abort_test").toFile()
        try {
            val mockCtx = mockk<Context>(relaxed = true)
            every { mockCtx.filesDir } returns tempDir
            every { mockCtx.applicationContext } returns mockCtx

            val mockRepo = mockk<WorkoutRepository>(relaxed = true)
            WorkoutRepository.resetForTesting(mockRepo)

            // 1. CSVFileWriter aborts on first write IOException and preserves it when close() also throws
            var csvRowsVisited = 0
            every { mockRepo.streamRawSampleTable(any(), any()) } answers {
                val consumer = secondArg<RawSampleTableConsumer>()
                val rowView = mockk<RawSampleRowView>(relaxed = true)
                every { rowView.isNull(any()) } returns false
                every { rowView.getInt(any()) } returns 1
                consumer.accept(listOf("TIME_TOTAL"), RawSampleRowIterator { cb ->
                    for (i in 0 until 3) {
                        csvRowsVisited++
                        if (!cb(rowView)) break
                    }
                })
            }

            val writeEx = IOException("disk full on row 1")
            val closeEx = IOException("close flush failed")
            val failingWriter = object : Writer() {
                private var threwWriteError = false
                override fun write(cbuf: CharArray, off: Int, len: Int) {
                    if (!threwWriteError && len > 0 && String(cbuf, off, len).contains("1")) {
                        threwWriteError = true
                        throw writeEx
                    }
                }
                override fun flush() {}
                override fun close() {
                    throw closeEx
                }
            }
            val csvWriter = object : CSVFileWriter(mockCtx) {
                override fun getBufferedWriter(shortPath: String): BufferedWriter {
                    return BufferedWriter(failingWriter, 1)
                }
            }
            try {
                csvWriter.doExport(ExportInfo("w_csv", FileFormat.CSV, ExportType.FILE))
                fail("Expected IOException")
            } catch (thrown: IOException) {
                assertSame("Primary row-write IOException must not be overwritten by close()", writeEx, thrown)
                assertEquals(1, thrown.suppressed.size)
                assertSame(closeEx, thrown.suppressed[0])
            }
            assertEquals("CSVFileWriter must stop scanning rows after first IOException", 1, csvRowsVisited)

            // 2. GPXFileWriter aborts streamSamplesWhile immediately on ParseException
            every { mockRepo.getWorkoutExportHeader(any()) } returns WorkoutExportHeader(
                workoutId = 1L,
                fileBaseName = "w_gpx",
                startTime = "2026-10-19 10:00:00",
                data = "-DSHCPNAG",
                workoutName = "Ride"
            )
            var gpxRowsVisited = 0
            every { mockRepo.streamSamplesWhile(any(), any()) } answers {
                val consumer = secondArg<AbortableSampleConsumer>()
                val samples = listOf(
                    WorkoutSampleRecord(time = "not-a-timestamp", lapNr = 1, latitude = 48.1, longitude = 11.5),
                    WorkoutSampleRecord(time = "2026-10-19 10:00:01", lapNr = 1, latitude = 48.2, longitude = 11.6)
                )
                for (s in samples) {
                    gpxRowsVisited++
                    if (!consumer.accept(s)) break
                }
            }
            val gpxResult = GPXFileWriter(mockCtx).export(ExportInfo("w_gpx", FileFormat.GPX, ExportType.FILE))
            assertFalse("GPX export must fail on ParseException", gpxResult.success())
            assertEquals("GPXFileWriter must stop scanning samples after first ParseException", 1, gpxRowsVisited)

            // 3. GCFileWriter aborts streamSamplesWhile immediately on IOException
            var gcRowsVisited = 0
            every { mockRepo.getLaps(any()) } returns emptyList()
            every { mockRepo.streamSamplesWhile(any(), any()) } answers {
                val consumer = secondArg<AbortableSampleConsumer>()
                val samples = listOf(
                    WorkoutSampleRecord(timeTotalS = 1),
                    WorkoutSampleRecord(timeTotalS = 2)
                )
                for (s in samples) {
                    gcRowsVisited++
                    if (!consumer.accept(s)) break
                }
            }
            val gcFailWriter = object : Writer() {
                private val written = StringBuilder()
                private var threw = false
                override fun write(cbuf: CharArray, off: Int, len: Int) {
                    written.append(cbuf, off, len)
                    if (!threw && written.contains("\"SECS\"")) {
                        threw = true
                        throw IOException("gc row write failed")
                    }
                }
                override fun flush() {}
                override fun close() {}
            }
            val gcWriter = object : GCFileWriter(mockCtx) {
                override fun getBufferedWriter(shortPath: String): BufferedWriter {
                    return BufferedWriter(gcFailWriter, 1)
                }
            }
            val gcResult = gcWriter.export(ExportInfo("w_gc", FileFormat.GC, ExportType.FILE))
            assertFalse("GC export must fail on IOException", gcResult.success())
            assertEquals("GCFileWriter must stop scanning samples after first IOException", 1, gcRowsVisited)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    @Tst("TST-ARC-015.3")
    fun testDeadStravaIslandsAndBaseExporterMethods_removedFromClasspath() {
        val removedClasses = listOf(
            "com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaDeauthorizationThread",
            "com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaAuthViewModel",
            "com.atrainingtracker.trainingtracker.onlinecommunities.strava.StreamType"
        )
        removedClasses.forEach { fqcn ->
            val exists = try {
                Class.forName(fqcn, false, javaClass.classLoader)
                true
            } catch (_: ClassNotFoundException) {
                false
            }
            assertFalse("Removed dead class must not exist on classpath: $fqcn", exists)
        }

        val baseExporterMethods = BaseExporter::class.java.declaredMethods.map { it.name }.toSet()
        assertFalse("BaseExporter.getContentValues must be removed", "getContentValues" in baseExporterMethods)
        assertFalse("BaseExporter.getRelativePath must be removed", "getRelativePath" in baseExporterMethods)
    }
}
