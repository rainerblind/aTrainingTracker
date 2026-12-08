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
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrDatabaseManager
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrInterval
import com.atrainingtracker.trainingtracker.exporter.ExportInfo
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.garmin.fit.Activity
import com.garmin.fit.ActivityMesg
import com.garmin.fit.ActivityMesgListener
import com.garmin.fit.Decode
import com.garmin.fit.DeviceIndex
import com.garmin.fit.DeviceInfoMesg
import com.garmin.fit.DeviceInfoMesgListener
import com.garmin.fit.FileIdMesg
import com.garmin.fit.FileIdMesgListener
import com.garmin.fit.Fit
import com.garmin.fit.HrvMesg
import com.garmin.fit.HrvMesgListener
import com.garmin.fit.LapMesg
import com.garmin.fit.LapMesgListener
import com.garmin.fit.LeftRightBalance
import com.garmin.fit.LeftRightBalance100
import com.garmin.fit.Manufacturer
import com.garmin.fit.MesgBroadcaster
import com.garmin.fit.RecordMesg
import com.garmin.fit.RecordMesgListener
import com.garmin.fit.SessionMesg
import com.garmin.fit.SessionMesgListener
import com.garmin.fit.Sport
import com.garmin.fit.SubSport
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.FileInputStream
import java.nio.file.Files

/**
 * Unit and round-trip verification tests for FitFileWriter (REQ-DAT-018, TST-DAT-013).
 */
// Linked test specs: TST-DAT-023
class FitFileWriterTest {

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
        every { Log.e(any<String>(), any<String>(), any()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getDebug(any()) } returns false
        every { TrainingApplication.getAppName() } returns "aTrainingTracker"

        tempDir = Files.createTempDirectory("fit_export_test").toFile()
        mockContext = mockk(relaxed = true)
        every { mockContext.applicationContext } returns mockContext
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
        mockkStatic(SportTypeDatabaseManager::class)
        every { SportTypeDatabaseManager.getInstance(any()) } returns mockSportTypeDb
        com.atrainingtracker.trainingtracker.repositories.SportTypesRepository.resetForTesting(null)
    }

    @After
    fun tearDown() {
        com.atrainingtracker.trainingtracker.repositories.SportTypesRepository.resetForTesting(null)
        unmockkAll()
        tempDir.deleteRecursively()
    }

    private fun createMockSummaryCursor(
        timeStart: String = "2026-10-03 10:00:00",
        totalTime: String = "120",
        distanceTotal: String = "1500.0",
        isTrainer: Int = 0,
        calories: Int = 180,
        ascent: Int = 50,
        descent: Int = 45,
        avgSpeed: Double = 12.5
    ): Cursor {
        val cursor = mockk<Cursor>(relaxed = true)
        val columnNames = arrayOf(
            WorkoutSummaries.TIME_START,
            WorkoutSummaries.TIME_TOTAL_s,
            WorkoutSummaries.GC_DATA,
            WorkoutSummaries.GOAL,
            WorkoutSummaries.METHOD,
            WorkoutSummaries.DISTANCE_TOTAL_m,
            WorkoutSummaries.DESCRIPTION,
            WorkoutSummaries.WORKOUT_NAME,
            WorkoutSummaries.C_ID,
            WorkoutSummaries.SPORT_ID,
            WorkoutSummaries.TRAINER,
            WorkoutSummaries.CALORIES,
            WorkoutSummaries.ASCENDING,
            WorkoutSummaries.DESCENDING,
            WorkoutSummaries.SPEED_AVERAGE_mps
        )

        every { cursor.getColumnIndex(any()) } answers {
            columnNames.indexOf(firstArg<String>())
        }
        every { cursor.getColumnIndexOrThrow(any()) } answers {
            val idx = columnNames.indexOf(firstArg<String>())
            if (idx == -1) throw IllegalArgumentException("Column not found: " + firstArg<String>())
            idx
        }
        every { cursor.isNull(any()) } returns false
        every { cursor.moveToFirst() } returns true

        every { cursor.getString(columnNames.indexOf(WorkoutSummaries.TIME_START)) } returns timeStart
        every { cursor.getString(columnNames.indexOf(WorkoutSummaries.TIME_TOTAL_s)) } returns totalTime
        every { cursor.getString(columnNames.indexOf(WorkoutSummaries.GC_DATA)) } returns "DSHCPAG"
        every { cursor.getString(columnNames.indexOf(WorkoutSummaries.GOAL)) } returns "Test Goal"
        every { cursor.getString(columnNames.indexOf(WorkoutSummaries.METHOD)) } returns "Test Method"
        every { cursor.getString(columnNames.indexOf(WorkoutSummaries.DISTANCE_TOTAL_m)) } returns distanceTotal
        every { cursor.getString(columnNames.indexOf(WorkoutSummaries.DESCRIPTION)) } returns "Test Ride"
        every { cursor.getString(columnNames.indexOf(WorkoutSummaries.WORKOUT_NAME)) } returns "Morning Spin"
        every { cursor.getLong(columnNames.indexOf(WorkoutSummaries.C_ID)) } returns 101L
        every { cursor.getLong(columnNames.indexOf(WorkoutSummaries.SPORT_ID)) } returns 1L
        every { cursor.getInt(columnNames.indexOf(WorkoutSummaries.TRAINER)) } returns isTrainer
        every { cursor.getInt(columnNames.indexOf(WorkoutSummaries.CALORIES)) } returns calories
        every { cursor.getInt(columnNames.indexOf(WorkoutSummaries.ASCENDING)) } returns ascent
        every { cursor.getInt(columnNames.indexOf(WorkoutSummaries.DESCENDING)) } returns descent
        every { cursor.getDouble(columnNames.indexOf(WorkoutSummaries.SPEED_AVERAGE_mps)) } returns avgSpeed

        return cursor
    }

    private fun createMockSamplesCursor(samples: List<Map<String, Any?>>): Cursor {
        val cursor = mockk<Cursor>(relaxed = true)
        val allColumns = listOf(
            WorkoutSamplesDbHelper.TIME,
            SensorType.LATITUDE.name,
            SensorType.LONGITUDE.name,
            SensorType.ALTITUDE.name,
            SensorType.DISTANCE_m.name,
            SensorType.SPEED_mps.name,
            SensorType.HR.name,
            SensorType.CADENCE.name,
            SensorType.POWER.name,
            SensorType.TEMPERATURE.name,
            SensorType.PEDAL_POWER_BALANCE.name,
            SensorType.TORQUE_EFFECTIVENESS_L.name,
            SensorType.TORQUE_EFFECTIVENESS_R.name,
            SensorType.PEDAL_SMOOTHNESS_L.name,
            SensorType.PEDAL_SMOOTHNESS_R.name,
            SensorType.PEDAL_SMOOTHNESS.name,
            SensorType.LAP_NR.name,
            SensorType.VERTICAL_OSCILLATION.name,
            SensorType.GROUND_CONTACT_TIME.name
        )

        every { cursor.count } returns samples.size
        every { cursor.getColumnIndex(any()) } answers {
            allColumns.indexOf(firstArg<String>())
        }
        every { cursor.getColumnIndexOrThrow(any()) } answers {
            val idx = allColumns.indexOf(firstArg<String>())
            if (idx == -1) throw IllegalArgumentException("Column not found: " + firstArg<String>())
            idx
        }

        var currentIndex = -1
        every { cursor.moveToNext() } answers {
            currentIndex++
            currentIndex < samples.size
        }

        every { cursor.isNull(any()) } answers {
            val colIdx = firstArg<Int>()
            if (colIdx < 0 || colIdx >= allColumns.size) true
            else {
                val colName = allColumns[colIdx]
                samples[currentIndex][colName] == null
            }
        }

        every { cursor.getString(any()) } answers {
            val colIdx = firstArg<Int>()
            val colName = allColumns[colIdx]
            samples[currentIndex][colName]?.toString() ?: ""
        }

        every { cursor.getDouble(any()) } answers {
            val colIdx = firstArg<Int>()
            val colName = allColumns[colIdx]
            (samples[currentIndex][colName] as? Number)?.toDouble() ?: 0.0
        }

        every { cursor.getInt(any()) } answers {
            val colIdx = firstArg<Int>()
            val colName = allColumns[colIdx]
            (samples[currentIndex][colName] as? Number)?.toInt() ?: 0
        }

        return cursor
    }

    @Test
    fun testFitFileWriter_generatesValidBinaryFitFile_andDecodesCleanly() {
        // TST-ARC-010: Binary FIT Protocol Serialization & Golden Master Parity (REQ-ARC-010.1, REQ-ARC-010.3)
        val summaryCursor = createMockSummaryCursor()
        every {
            mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any())
        } returns summaryCursor

        val sampleList = listOf(
            mapOf(
                WorkoutSamplesDbHelper.TIME to "2026-10-03 10:00:00",
                SensorType.LATITUDE.name to 52.5200,
                SensorType.LONGITUDE.name to 13.4050,
                SensorType.ALTITUDE.name to 45.0,
                SensorType.DISTANCE_m.name to 10.0,
                SensorType.SPEED_mps.name to 5.0,
                SensorType.HR.name to 140,
                SensorType.CADENCE.name to 85.0,
                SensorType.POWER.name to 200.0,
                SensorType.TEMPERATURE.name to 21.0
            ),
            mapOf(
                WorkoutSamplesDbHelper.TIME to "2026-10-03 10:00:01",
                SensorType.LATITUDE.name to 52.5201,
                SensorType.LONGITUDE.name to 13.4052,
                SensorType.ALTITUDE.name to 46.0,
                SensorType.DISTANCE_m.name to 20.0,
                SensorType.SPEED_mps.name to 5.2,
                SensorType.HR.name to 142,
                SensorType.CADENCE.name to 86.0,
                SensorType.POWER.name to 210.0,
                SensorType.TEMPERATURE.name to 21.0
            )
        )
        val samplesCursor = createMockSamplesCursor(sampleList)
        every {
            mockSqlDb.query(match { it.startsWith("samples_") }, any(), any(), any(), any(), any(), any())
        } returns samplesCursor

        every { mockSportTypeDb.getBSportType(1L) } returns BSportType.BIKE
        every { mockSportTypeDb.getTcxName(1L) } returns "Biking"

        val laps = listOf(
            LapData(
                id = 1L,
                workoutId = 101L,
                lapNr = 1L,
                timeStart = "2026-10-03 10:00:00",
                timeTotalS = 120,
                distanceTotalM = 1500.0,
                speedAverageMps = 12.5,
                name = "Lap 1",
                description = "Warmup"
            )
        )
        every { mockLapsDb.getLaps(101L) } returns laps

        val exportInfo = ExportInfo("workout_20261003_100000", FileFormat.FIT, ExportType.FILE)
        val writer = FitFileWriter(mockContext)
        val result = writer.doExport(exportInfo)

        assertTrue(result.success())

        val exportedFile = File(tempDir, exportInfo.shortPath)
        assertTrue("FIT file must exist", exportedFile.exists())
        assertTrue("FIT file size must be > 14 bytes", exportedFile.length() > 14)

        // Verify with Garmin FIT SDK Decode
        val fileIds = mutableListOf<FileIdMesg>()
        val records = mutableListOf<RecordMesg>()
        val lapMesgs = mutableListOf<LapMesg>()
        val sessions = mutableListOf<SessionMesg>()
        val activities = mutableListOf<ActivityMesg>()

        val decode = Decode()
        val broadcaster = MesgBroadcaster(decode)
        broadcaster.addListener(FileIdMesgListener { fileIds.add(it) })
        broadcaster.addListener(RecordMesgListener { records.add(it) })
        broadcaster.addListener(LapMesgListener { lapMesgs.add(it) })
        broadcaster.addListener(SessionMesgListener { sessions.add(it) })
        broadcaster.addListener(ActivityMesgListener { activities.add(it) })

        FileInputStream(exportedFile).use { fis ->
            val decodeResult = decode.read(fis, broadcaster)
            assertTrue("Decode must return true", decodeResult)
        }

        assertEquals(1, fileIds.size)
        assertEquals(com.garmin.fit.File.ACTIVITY, fileIds[0].type)
        assertEquals(2, records.size)
        assertEquals(1, lapMesgs.size)
        assertEquals(1, sessions.size)
        assertEquals(1, activities.size)

        // Semicircles precision check
        val expectedLat = Math.round(52.5200 * (2147483648.0 / 180.0)).toInt()
        val expectedLng = Math.round(13.4050 * (2147483648.0 / 180.0)).toInt()
        assertEquals(expectedLat, records[0].positionLat)
        assertEquals(expectedLng, records[0].positionLong)
        assertEquals(140.toShort(), records[0].heartRate)
        assertEquals(85.toShort(), records[0].cadence)
        assertEquals(200, records[0].power)

        // Session check
        assertEquals(Sport.CYCLING, sessions[0].sport)
        assertEquals(120f, sessions[0].totalTimerTime)
        assertEquals(1500f, sessions[0].totalDistance)
    }

    @Test
    fun testFitFileWriter_indoorWorkoutOmitsCoordinates() {
        val summaryCursor = createMockSummaryCursor(isTrainer = 1)
        every {
            mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any())
        } returns summaryCursor

        val sampleList = listOf(
            mapOf(
                WorkoutSamplesDbHelper.TIME to "2026-10-03 10:00:00",
                SensorType.LATITUDE.name to Double.NaN,
                SensorType.LONGITUDE.name to Double.NaN,
                SensorType.ALTITUDE.name to null,
                SensorType.DISTANCE_m.name to 15.0,
                SensorType.SPEED_mps.name to 7.5,
                SensorType.HR.name to 155,
                SensorType.CADENCE.name to 92.0,
                SensorType.POWER.name to 240.0,
                SensorType.TEMPERATURE.name to 20.0
            )
        )
        val samplesCursor = createMockSamplesCursor(sampleList)
        every {
            mockSqlDb.query(match { it.startsWith("samples_") }, any(), any(), any(), any(), any(), any())
        } returns samplesCursor

        every { mockSportTypeDb.getBSportType(1L) } returns BSportType.BIKE
        every { mockSportTypeDb.getTcxName(1L) } returns "Biking"
        every { mockLapsDb.getLaps(101L) } returns emptyList()

        val exportInfo = ExportInfo("workout_indoor_100000", FileFormat.FIT, ExportType.FILE)
        val writer = FitFileWriter(mockContext)
        val result = writer.doExport(exportInfo)

        assertTrue(result.success())

        val exportedFile = File(tempDir, exportInfo.shortPath)
        val records = mutableListOf<RecordMesg>()
        val decode = Decode()
        val broadcaster = MesgBroadcaster(decode)
        broadcaster.addListener(RecordMesgListener { records.add(it) })

        FileInputStream(exportedFile).use { fis ->
            decode.read(fis, broadcaster)
        }

        assertEquals(1, records.size)
        assertNull("Indoor session must omit positionLat", records[0].positionLat)
        assertNull("Indoor session must omit positionLong", records[0].positionLong)
        assertEquals(155.toShort(), records[0].heartRate)
        assertEquals(92.toShort(), records[0].cadence)
        assertEquals(240, records[0].power)
    }

    @Test
    fun testFitFileWriter_utcTimestampPreservationUnderDifferentTimezones() {
        val originalTz = java.util.TimeZone.getDefault()
        try {
            val testZones = listOf("GMT+2", "GMT+9", "GMT-5")
            for (zoneId in testZones) {
                java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(zoneId))

                val summaryCursor = createMockSummaryCursor(timeStart = "2026-10-03 10:00:00", totalTime = "120")
                every {
                    mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any())
                } returns summaryCursor

                val sampleList = listOf(
                    mapOf(
                        WorkoutSamplesDbHelper.TIME to "2026-10-03 10:00:00",
                        SensorType.LATITUDE.name to 52.5200,
                        SensorType.LONGITUDE.name to 13.4050
                    )
                )
                val samplesCursor = createMockSamplesCursor(sampleList)
                every {
                    mockSqlDb.query(match { it.startsWith("samples_") }, any(), any(), any(), any(), any(), any())
                } returns samplesCursor

                every { mockSportTypeDb.getBSportType(1L) } returns BSportType.BIKE
                every { mockSportTypeDb.getTcxName(1L) } returns "Biking"
                every { mockLapsDb.getLaps(101L) } returns emptyList()

                val exportInfo = ExportInfo("workout_tz_$zoneId", FileFormat.FIT, ExportType.FILE)
                val writer = FitFileWriter(mockContext)
                val result = writer.doExport(exportInfo)

                assertTrue("Export must succeed under $zoneId", result.success())

                val exportedFile = File(tempDir, exportInfo.shortPath)
                val fileIds = mutableListOf<FileIdMesg>()
                val records = mutableListOf<RecordMesg>()
                val decode = Decode()
                val broadcaster = MesgBroadcaster(decode)
                broadcaster.addListener(FileIdMesgListener { fileIds.add(it) })
                broadcaster.addListener(RecordMesgListener { records.add(it) })

                FileInputStream(exportedFile).use { fis ->
                    decode.read(fis, broadcaster)
                }

                // Expected timestamp in UTC: "2026-10-03 10:00:00" UTC
                // 2026-10-03 10:00:00 UTC epoch seconds
                val expectedUtcDate = java.time.LocalDateTime.parse("2026-10-03T10:00:00")
                    .toInstant(java.time.ZoneOffset.UTC)

                val fileIdTimestamp = fileIds[0].timeCreated.date.toInstant()
                assertEquals("FileId timeCreated must match UTC ground truth under $zoneId",
                    expectedUtcDate.epochSecond, fileIdTimestamp.epochSecond)

                val recordTimestamp = records[0].timestamp.date.toInstant()
                assertEquals("Record timestamp must match UTC ground truth under $zoneId",
                    expectedUtcDate.epochSecond, recordTimestamp.epochSecond)
            }
        } finally {
            java.util.TimeZone.setDefault(originalTz)
        }
    }

    @Test
    fun testFitFileWriter_synthesizesTransientLapWhenNoLapsInDatabase() {
        val summaryCursor = createMockSummaryCursor(totalTime = "180", distanceTotal = "2000.0")
        every {
            mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any())
        } returns summaryCursor

        val sampleList = listOf(
            mapOf(
                WorkoutSamplesDbHelper.TIME to "2026-10-03 10:00:00",
                SensorType.DISTANCE_m.name to 0.0
            ),
            mapOf(
                WorkoutSamplesDbHelper.TIME to "2026-10-03 10:03:00",
                SensorType.DISTANCE_m.name to 2000.0
            )
        )
        val samplesCursor = createMockSamplesCursor(sampleList)
        every {
            mockSqlDb.query(match { it.startsWith("samples_") }, any(), any(), any(), any(), any(), any())
        } returns samplesCursor

        every { mockSportTypeDb.getBSportType(1L) } returns BSportType.BIKE
        every { mockSportTypeDb.getTcxName(1L) } returns "Biking"
        // 0 laps in Laps.db
        every { mockLapsDb.getLaps(101L) } returns emptyList()

        val exportInfo = ExportInfo("workout_synth_lap", FileFormat.FIT, ExportType.FILE)
        val writer = FitFileWriter(mockContext)
        val result = writer.doExport(exportInfo)

        assertTrue(result.success())

        val exportedFile = File(tempDir, exportInfo.shortPath)
        val lapMesgs = mutableListOf<LapMesg>()
        val sessions = mutableListOf<SessionMesg>()
        val decode = Decode()
        val broadcaster = MesgBroadcaster(decode)
        broadcaster.addListener(LapMesgListener { lapMesgs.add(it) })
        broadcaster.addListener(SessionMesgListener { sessions.add(it) })

        FileInputStream(exportedFile).use { fis ->
            decode.read(fis, broadcaster)
        }

        assertEquals("Exactly 1 synthesized lap must be encoded", 1, lapMesgs.size)
        assertEquals(180f, lapMesgs[0].totalTimerTime)
        assertEquals(180f, lapMesgs[0].totalElapsedTime)
        assertEquals(2000f, lapMesgs[0].totalDistance)
        assertEquals(1, sessions[0].numLaps)
        assertEquals(180f, sessions[0].totalTimerTime)
        assertEquals(180f, sessions[0].totalElapsedTime)
    }

    @Test
    fun testFitFileWriter_failsFastOnMissingOrCorruptStartTime() {
        val corruptedStarts = listOf("", "   ", "invalid-date", "2026/10/03 10:00:00")
        for (badStart in corruptedStarts) {
            val summaryCursor = createMockSummaryCursor(timeStart = badStart)
            every {
                mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any())
            } returns summaryCursor

            val exportInfo = ExportInfo("workout_bad_start", FileFormat.FIT, ExportType.FILE)
            val writer = FitFileWriter(mockContext)
            val result = writer.doExport(exportInfo)

            org.junit.Assert.assertFalse("Export must fail on bad start time: $badStart", result.success())
        }
    }

    @Test
    fun testFitFileWriter_failsFastOnSampleCursorException() {
        val summaryCursor = createMockSummaryCursor()
        every {
            mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any())
        } returns summaryCursor

        val badSamplesCursor = mockk<Cursor>(relaxed = true)
        every { badSamplesCursor.moveToNext() } throws android.database.sqlite.SQLiteException("Simulated I/O corruption")
        every {
            mockSqlDb.query(match { it.startsWith("samples_") }, any(), any(), any(), any(), any(), any())
        } returns badSamplesCursor

        val exportInfo = ExportInfo("workout_cursor_error", FileFormat.FIT, ExportType.FILE)
        val writer = FitFileWriter(mockContext)
        val result = writer.doExport(exportInfo)

        org.junit.Assert.assertFalse("Export must fail on cursor exception", result.success())
    }

    @Test
    fun testFitFileWriter_reExportHistoricalWorkoutPreservesGroundTruth() {
        val summaryCursor = createMockSummaryCursor(timeStart = "2024-05-15 08:30:00", totalTime = "60")
        every {
            mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any())
        } returns summaryCursor

        val sampleList = listOf(
            mapOf(WorkoutSamplesDbHelper.TIME to "2024-05-15 08:30:00")
        )
        val samplesCursor = createMockSamplesCursor(sampleList)
        every {
            mockSqlDb.query(match { it.startsWith("samples_") }, any(), any(), any(), any(), any(), any())
        } returns samplesCursor

        every { mockSportTypeDb.getBSportType(1L) } returns BSportType.RUN
        every { mockSportTypeDb.getTcxName(1L) } returns "Running"
        every { mockLapsDb.getLaps(101L) } returns emptyList()

        val exportInfo = ExportInfo("workout_historical", FileFormat.FIT, ExportType.FILE)
        val writer = FitFileWriter(mockContext)
        val result = writer.doExport(exportInfo)

        assertTrue(result.success())

        val exportedFile = File(tempDir, exportInfo.shortPath)
        val fileIds = mutableListOf<FileIdMesg>()
        val decode = Decode()
        val broadcaster = MesgBroadcaster(decode)
        broadcaster.addListener(FileIdMesgListener { fileIds.add(it) })
        FileInputStream(exportedFile).use { decode.read(it, broadcaster) }

        val expectedUtc = java.time.LocalDateTime.parse("2024-05-15T08:30:00").toInstant(java.time.ZoneOffset.UTC)
        assertEquals(expectedUtc.epochSecond, fileIds[0].timeCreated.date.toInstant().epochSecond)
    }

    @Test
    fun testFitFileWriter_deletesPartialFileOnExportFailure() {
        val summaryCursor = createMockSummaryCursor()
        every {
            mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any())
        } returns summaryCursor

        val badSamplesCursor = mockk<Cursor>(relaxed = true)
        every { badSamplesCursor.moveToNext() } throws java.lang.RuntimeException("Stream serialization error")
        every {
            mockSqlDb.query(match { it.startsWith("samples_") }, any(), any(), any(), any(), any(), any())
        } returns badSamplesCursor

        val exportInfo = ExportInfo("workout_partial_delete", FileFormat.FIT, ExportType.FILE)
        val writer = FitFileWriter(mockContext)
        val result = writer.doExport(exportInfo)

        org.junit.Assert.assertFalse(result.success())

        val exportedFile = File(tempDir, exportInfo.shortPath)
        org.junit.Assert.assertFalse("Partial FIT file must be deleted upon export failure", exportedFile.exists())
    }

    @Test
    fun testFitFileWriter_abortsOnNegativeTotalTimeInconsistency() {
        val summaryCursor = createMockSummaryCursor(totalTime = "-120.0")
        every {
            mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any())
        } returns summaryCursor

        val exportInfo = ExportInfo("workout_negative_time", FileFormat.FIT, ExportType.FILE)
        val writer = FitFileWriter(mockContext)
        val result = writer.doExport(exportInfo)

        org.junit.Assert.assertFalse("Export must fail on negative totalTime", result.success())
        assertTrue("Error answer must mention negative totalTime", result.answer().contains("negative totalTime"))
    }

    @Test
    fun testFitFileWriter_allowsWorkoutWithLongPauses() {
        // Workout active timer time is 300s (5 min), but elapsed time between first and last sample is 900s (15 min)
        val summaryCursor = createMockSummaryCursor(timeStart = "2026-10-03 10:00:00", totalTime = "300")
        every {
            mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any())
        } returns summaryCursor

        val sampleList = listOf(
            mapOf(WorkoutSamplesDbHelper.TIME to "2026-10-03 10:00:00"),
            mapOf(WorkoutSamplesDbHelper.TIME to "2026-10-03 10:15:00") // 900 seconds later (10 minute pause)
        )
        val samplesCursor = createMockSamplesCursor(sampleList)
        every {
            mockSqlDb.query(match { it.startsWith("samples_") }, any(), any(), any(), any(), any(), any())
        } returns samplesCursor

        every { mockSportTypeDb.getBSportType(1L) } returns BSportType.RUN
        every { mockSportTypeDb.getTcxName(1L) } returns "Running"
        every { mockLapsDb.getLaps(101L) } returns emptyList()

        val exportInfo = ExportInfo("workout_with_pause", FileFormat.FIT, ExportType.FILE)
        val writer = FitFileWriter(mockContext)
        val result = writer.doExport(exportInfo)

        assertTrue("Export must succeed for workout with pauses", result.success())

        val exportedFile = File(tempDir, exportInfo.shortPath)
        val sessions = mutableListOf<SessionMesg>()
        val lapMesgs = mutableListOf<LapMesg>()
        val decode = Decode()
        val broadcaster = MesgBroadcaster(decode)
        broadcaster.addListener(SessionMesgListener { sessions.add(it) })
        broadcaster.addListener(LapMesgListener { lapMesgs.add(it) })

        FileInputStream(exportedFile).use { decode.read(it, broadcaster) }

        assertEquals(1, sessions.size)
        assertEquals(300f, sessions[0].totalTimerTime)
        assertEquals(900f, sessions[0].totalElapsedTime)
        assertEquals(1, lapMesgs.size)
        assertEquals(300f, lapMesgs[0].totalTimerTime)
        assertEquals(900f, lapMesgs[0].totalElapsedTime)
    }

    @Test
    fun testFitFileWriter_swimStravaNameAndMetricPoolLength_exportsSwimmingLapSession() {
        val summaryCursor = createMockSummaryCursor(timeStart = "2026-10-03 10:00:00", totalTime = "1800", distanceTotal = "1500.0")
        every {
            mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any())
        } returns summaryCursor

        val samplesCursor = createMockSamplesCursor(listOf(
            mapOf(WorkoutSamplesDbHelper.TIME to "2026-10-03 10:00:00"),
            mapOf(WorkoutSamplesDbHelper.TIME to "2026-10-03 10:30:00")
        ))
        every {
            mockSqlDb.query(match { it.startsWith("samples_") }, any(), any(), any(), any(), any(), any())
        } returns samplesCursor

        every { mockSportTypeDb.getBSportType(1L) } returns BSportType.UNKNOWN
        every { mockSportTypeDb.getTcxName(1L) } returns "Other"
        every { mockSportTypeDb.getStravaName(1L) } returns "Swim"
        every { mockSportTypeDb.getGcName(1L) } returns "swim"
        every { mockLapsDb.getLaps(101L) } returns emptyList()

        val exportInfo = ExportInfo("workout_swim_metric", FileFormat.FIT, ExportType.FILE)
        val result = FitFileWriter(mockContext).doExport(exportInfo)
        assertTrue("Swim FIT export must succeed", result.success())

        val sessions = mutableListOf<SessionMesg>()
        val decode = Decode()
        val broadcaster = MesgBroadcaster(decode)
        broadcaster.addListener(SessionMesgListener { sessions.add(it) })
        FileInputStream(File(tempDir, exportInfo.shortPath)).use { decode.read(it, broadcaster) }

        assertEquals(1, sessions.size)
        assertEquals(Sport.SWIMMING, sessions[0].sport)
        assertEquals(com.garmin.fit.SubSport.LAP_SWIMMING, sessions[0].subSport)
        assertEquals(25.0f, sessions[0].poolLength!!, 0.01f)
        assertEquals(com.garmin.fit.DisplayMeasure.METRIC, sessions[0].poolLengthUnit)
    }

    @Test
    fun testFitFileWriter_swimGcNameAndYardsPoolLength_exportsStatutePoolSession() {
        val mockTuningStore = mockk<com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore>(relaxed = true)
        every { mockTuningStore.getTuningConfig() } returns com.atrainingtracker.trainingtracker.settings.TuningConfig(
            defaultPoolLengthMeters = 22.86f,
            defaultPoolLengthUnit = com.atrainingtracker.trainingtracker.settings.PoolLengthUnit.YARDS
        )
        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.setInstanceForTesting(mockTuningStore)
        try {
            val summaryCursor = createMockSummaryCursor(timeStart = "2026-10-03 10:00:00", totalTime = "1200", distanceTotal = "914.4")
            every {
                mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any())
            } returns summaryCursor

            val samplesCursor = createMockSamplesCursor(listOf(
                mapOf(WorkoutSamplesDbHelper.TIME to "2026-10-03 10:00:00"),
                mapOf(WorkoutSamplesDbHelper.TIME to "2026-10-03 10:20:00")
            ))
            every {
                mockSqlDb.query(match { it.startsWith("samples_") }, any(), any(), any(), any(), any(), any())
            } returns samplesCursor

            every { mockSportTypeDb.getBSportType(1L) } returns BSportType.UNKNOWN
            every { mockSportTypeDb.getTcxName(1L) } returns "Other"
            every { mockSportTypeDb.getStravaName(1L) } returns ""
            every { mockSportTypeDb.getGcName(1L) } returns "swim"
            every { mockLapsDb.getLaps(101L) } returns emptyList()

            val exportInfo = ExportInfo("workout_swim_yards", FileFormat.FIT, ExportType.FILE)
            val result = FitFileWriter(mockContext).doExport(exportInfo)
            assertTrue("Swim yards FIT export must succeed", result.success())

            val sessions = mutableListOf<SessionMesg>()
            val decode = Decode()
            val broadcaster = MesgBroadcaster(decode)
            broadcaster.addListener(SessionMesgListener { sessions.add(it) })
            FileInputStream(File(tempDir, exportInfo.shortPath)).use { decode.read(it, broadcaster) }

            assertEquals(1, sessions.size)
            assertEquals(Sport.SWIMMING, sessions[0].sport)
            assertEquals(com.garmin.fit.SubSport.LAP_SWIMMING, sessions[0].subSport)
            assertEquals(22.86f, sessions[0].poolLength!!, 0.01f)
            assertEquals(com.garmin.fit.DisplayMeasure.STATUTE, sessions[0].poolLengthUnit)
        } finally {
            com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.setInstanceForTesting(null)
        }
    }

    /**
     * TST-EXP-043.1: Verify FIT encoding of Left/Right Balance, Torque Effectiveness, and Pedal Smoothness
     * on RecordMesg, LapMesg, and SessionMesg.
     */
    @Test
    fun testFitFileWriter_encodesPedalDynamicsOnRecordLapSession() {
        val summaryCursor = createMockSummaryCursor(timeStart = "2026-10-03 10:00:00", totalTime = "120", distanceTotal = "1000.0")
        every {
            mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any())
        } returns summaryCursor

        val sampleList = listOf(
            mapOf(
                WorkoutSamplesDbHelper.TIME to "2026-10-03 10:00:00",
                SensorType.POWER.name to 250.0,
                SensorType.PEDAL_POWER_BALANCE.name to 52.0,
                SensorType.TORQUE_EFFECTIVENESS_L.name to 78.5,
                SensorType.TORQUE_EFFECTIVENESS_R.name to 81.0,
                SensorType.PEDAL_SMOOTHNESS_L.name to 24.0,
                SensorType.PEDAL_SMOOTHNESS_R.name to 25.5,
                SensorType.PEDAL_SMOOTHNESS.name to 24.5
            ),
            mapOf(
                WorkoutSamplesDbHelper.TIME to "2026-10-03 10:00:01",
                SensorType.POWER.name to 260.0,
                SensorType.PEDAL_POWER_BALANCE.name to 54.0,
                SensorType.TORQUE_EFFECTIVENESS_L.name to 79.5,
                SensorType.TORQUE_EFFECTIVENESS_R.name to 82.0,
                SensorType.PEDAL_SMOOTHNESS_L.name to 25.0,
                SensorType.PEDAL_SMOOTHNESS_R.name to 26.5,
                SensorType.PEDAL_SMOOTHNESS.name to 25.5
            )
        )
        val samplesCursor = createMockSamplesCursor(sampleList)
        every {
            mockSqlDb.query(match { it.startsWith("samples_") }, any(), any(), any(), any(), any(), any())
        } returns samplesCursor

        every { mockSportTypeDb.getBSportType(1L) } returns BSportType.BIKE
        every { mockSportTypeDb.getTcxName(1L) } returns "Biking"
        every { mockLapsDb.getLaps(101L) } returns emptyList()

        val exportInfo = ExportInfo("workout_pedal_dynamics", FileFormat.FIT, ExportType.FILE)
        val result = FitFileWriter(mockContext).doExport(exportInfo)
        assertTrue("FIT export with pedal dynamics must succeed", result.success())

        val records = mutableListOf<RecordMesg>()
        val laps = mutableListOf<LapMesg>()
        val sessions = mutableListOf<SessionMesg>()

        val decode = Decode()
        val broadcaster = MesgBroadcaster(decode)
        broadcaster.addListener(RecordMesgListener { records.add(it) })
        broadcaster.addListener(LapMesgListener { laps.add(it) })
        broadcaster.addListener(SessionMesgListener { sessions.add(it) })
        FileInputStream(File(tempDir, exportInfo.shortPath)).use { decode.read(it, broadcaster) }

        assertEquals(2, records.size)
        // Record 0 assertions
        val r0 = records[0]
        val expectedR0Bal = ((52 and LeftRightBalance.MASK.toInt()) or LeftRightBalance.RIGHT.toInt()).toShort()
        assertEquals(expectedR0Bal, r0.leftRightBalance)
        assertEquals(78.5f, r0.leftTorqueEffectiveness!!, 0.01f)
        assertEquals(81.0f, r0.rightTorqueEffectiveness!!, 0.01f)
        assertEquals(24.0f, r0.leftPedalSmoothness!!, 0.01f)
        assertEquals(25.5f, r0.rightPedalSmoothness!!, 0.01f)
        assertEquals(24.5f, r0.combinedPedalSmoothness!!, 0.01f)

        // Record 1 assertions
        val r1 = records[1]
        val expectedR1Bal = ((54 and LeftRightBalance.MASK.toInt()) or LeftRightBalance.RIGHT.toInt()).toShort()
        assertEquals(expectedR1Bal, r1.leftRightBalance)
        assertEquals(79.5f, r1.leftTorqueEffectiveness!!, 0.01f)
        assertEquals(82.0f, r1.rightTorqueEffectiveness!!, 0.01f)
        assertEquals(25.0f, r1.leftPedalSmoothness!!, 0.01f)
        assertEquals(26.5f, r1.rightPedalSmoothness!!, 0.01f)
        assertEquals(25.5f, r1.combinedPedalSmoothness!!, 0.01f)

        // Session & Lap summary assertions (avg balance = 53.0 -> 5300 | 0x8000 = 38068)
        val expectedSessionBal = ((5300 and LeftRightBalance100.MASK) or LeftRightBalance100.RIGHT)
        assertEquals(1, sessions.size)
        val s = sessions[0]
        assertEquals(expectedSessionBal, s.leftRightBalance)
        assertEquals(79.0f, s.avgLeftTorqueEffectiveness!!, 0.01f)
        assertEquals(81.5f, s.avgRightTorqueEffectiveness!!, 0.01f)
        assertEquals(24.5f, s.avgLeftPedalSmoothness!!, 0.01f)
        assertEquals(26.0f, s.avgRightPedalSmoothness!!, 0.01f)
        assertEquals(25.0f, s.avgCombinedPedalSmoothness!!, 0.01f)

        assertEquals(1, laps.size)
        val l = laps[0]
        assertEquals(expectedSessionBal, l.leftRightBalance)
        assertEquals(79.0f, l.avgLeftTorqueEffectiveness!!, 0.01f)
        assertEquals(81.5f, l.avgRightTorqueEffectiveness!!, 0.01f)
        assertEquals(24.5f, l.avgLeftPedalSmoothness!!, 0.01f)
        assertEquals(26.0f, l.avgRightPedalSmoothness!!, 0.01f)
        assertEquals(25.0f, l.avgCombinedPedalSmoothness!!, 0.01f)
    }

    /**
     * TST-EXP-043.1: Verify workouts without pedal dynamics omit all balance/TE/PS fields cleanly (no 0% defaults).
     */
    @Test
    fun testFitFileWriter_withoutPedalDynamics_omitsFieldsCleanly() {
        val summaryCursor = createMockSummaryCursor(timeStart = "2026-10-03 10:00:00", totalTime = "120", distanceTotal = "1000.0")
        every {
            mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any())
        } returns summaryCursor

        val sampleList = listOf(
            mapOf(
                WorkoutSamplesDbHelper.TIME to "2026-10-03 10:00:00",
                SensorType.POWER.name to 200.0
            )
        )
        val samplesCursor = createMockSamplesCursor(sampleList)
        every {
            mockSqlDb.query(match { it.startsWith("samples_") }, any(), any(), any(), any(), any(), any())
        } returns samplesCursor

        every { mockSportTypeDb.getBSportType(1L) } returns BSportType.RUN
        every { mockSportTypeDb.getTcxName(1L) } returns "Running"
        every { mockLapsDb.getLaps(101L) } returns emptyList()

        val exportInfo = ExportInfo("workout_no_pedal_dynamics", FileFormat.FIT, ExportType.FILE)
        val result = FitFileWriter(mockContext).doExport(exportInfo)
        assertTrue("FIT export must succeed", result.success())

        val records = mutableListOf<RecordMesg>()
        val laps = mutableListOf<LapMesg>()
        val sessions = mutableListOf<SessionMesg>()

        val decode = Decode()
        val broadcaster = MesgBroadcaster(decode)
        broadcaster.addListener(RecordMesgListener { records.add(it) })
        broadcaster.addListener(LapMesgListener { laps.add(it) })
        broadcaster.addListener(SessionMesgListener { sessions.add(it) })
        FileInputStream(File(tempDir, exportInfo.shortPath)).use { decode.read(it, broadcaster) }

        assertEquals(1, records.size)
        assertNull("Record leftRightBalance must be null", records[0].leftRightBalance)
        assertNull("Record leftTorqueEffectiveness must be null", records[0].leftTorqueEffectiveness)
        assertNull("Record rightTorqueEffectiveness must be null", records[0].rightTorqueEffectiveness)
        assertNull("Record leftPedalSmoothness must be null", records[0].leftPedalSmoothness)
        assertNull("Record rightPedalSmoothness must be null", records[0].rightPedalSmoothness)
        assertNull("Record combinedPedalSmoothness must be null", records[0].combinedPedalSmoothness)

        assertEquals(1, sessions.size)
        assertNull("Session leftRightBalance must be null", sessions[0].leftRightBalance)
        assertNull("Session avgLeftTorqueEffectiveness must be null", sessions[0].avgLeftTorqueEffectiveness)
        assertNull("Session avgRightTorqueEffectiveness must be null", sessions[0].avgRightTorqueEffectiveness)
        assertNull("Session avgLeftPedalSmoothness must be null", sessions[0].avgLeftPedalSmoothness)
        assertNull("Session avgRightPedalSmoothness must be null", sessions[0].avgRightPedalSmoothness)
        assertNull("Session avgCombinedPedalSmoothness must be null", sessions[0].avgCombinedPedalSmoothness)

        assertEquals(1, laps.size)
        assertNull("Lap leftRightBalance must be null", laps[0].leftRightBalance)
        assertNull("Lap avgLeftTorqueEffectiveness must be null", laps[0].avgLeftTorqueEffectiveness)
        assertNull("Lap avgRightTorqueEffectiveness must be null", laps[0].avgRightTorqueEffectiveness)
        assertNull("Lap avgLeftPedalSmoothness must be null", laps[0].avgLeftPedalSmoothness)
        assertNull("Lap avgRightPedalSmoothness must be null", laps[0].avgRightPedalSmoothness)
        assertNull("Lap avgCombinedPedalSmoothness must be null", laps[0].avgCombinedPedalSmoothness)
    }

    @Test
    fun testFitFileWriter_runningDynamics_encodesMillimetersAndMillisecondsAcrossRecordLapSession() {
        // TST-SET-118.5
        val summaryCursor = createMockSummaryCursor(timeStart = "2026-10-03 10:00:00", totalTime = "120", distanceTotal = "1000.0")
        every {
            mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any())
        } returns summaryCursor

        val sampleList = listOf(
            mapOf(
                WorkoutSamplesDbHelper.TIME to "2026-10-03 10:00:00",
                SensorType.LAP_NR.name to 1,
                SensorType.CADENCE.name to 86.0,
                SensorType.VERTICAL_OSCILLATION.name to 8.4,
                SensorType.GROUND_CONTACT_TIME.name to 245.0
            ),
            mapOf(
                WorkoutSamplesDbHelper.TIME to "2026-10-03 10:00:01",
                SensorType.LAP_NR.name to 1,
                SensorType.CADENCE.name to 88.0,
                SensorType.VERTICAL_OSCILLATION.name to 9.2,
                SensorType.GROUND_CONTACT_TIME.name to 235.0
            )
        )
        val samplesCursor = createMockSamplesCursor(sampleList)
        every {
            mockSqlDb.query(match { it.startsWith("samples_") }, any(), any(), any(), any(), any(), any())
        } returns samplesCursor

        every { mockSportTypeDb.getBSportType(1L) } returns BSportType.RUN
        every { mockSportTypeDb.getTcxName(1L) } returns "Running"
        every { mockLapsDb.getLaps(101L) } returns emptyList()

        val exportInfo = ExportInfo("workout_running_dynamics", FileFormat.FIT, ExportType.FILE)
        val result = FitFileWriter(mockContext).doExport(exportInfo)
        assertTrue("FIT export with Running Dynamics must succeed", result.success())

        val records = mutableListOf<RecordMesg>()
        val laps = mutableListOf<LapMesg>()
        val sessions = mutableListOf<SessionMesg>()

        val decode = Decode()
        val broadcaster = MesgBroadcaster(decode)
        broadcaster.addListener(RecordMesgListener { records.add(it) })
        broadcaster.addListener(LapMesgListener { laps.add(it) })
        broadcaster.addListener(SessionMesgListener { sessions.add(it) })
        FileInputStream(File(tempDir, exportInfo.shortPath)).use { decode.read(it, broadcaster) }

        assertEquals(2, records.size)
        // Record 0: 8.4 cm * 10 = 84.0 mm, 245.0 ms
        assertEquals(84.0f, records[0].verticalOscillation!!, 0.2f)
        assertEquals(245.0f, records[0].stanceTime!!, 1.0f)
        // Record 1: 9.2 cm * 10 = 92.0 mm, 235.0 ms
        assertEquals(92.0f, records[1].verticalOscillation!!, 0.2f)
        assertEquals(235.0f, records[1].stanceTime!!, 1.0f)

        // Lap & Session averages: avg(8.4, 9.2) cm = 8.8 cm = 88.0 mm; avg(245, 235) ms = 240.0 ms
        assertEquals(1, laps.size)
        assertEquals(88.0f, laps[0].avgVerticalOscillation!!, 0.3f)
        assertEquals(240.0f, laps[0].avgStanceTime!!, 1.0f)

        assertEquals(1, sessions.size)
        assertEquals(88.0f, sessions[0].avgVerticalOscillation!!, 0.3f)
        assertEquals(240.0f, sessions[0].avgStanceTime!!, 1.0f)
    }

    @Test
    fun testFitFileWriter_withoutRunningDynamics_omitsDynamicsFieldsCleanly() {
        // TST-SET-118.5
        val summaryCursor = createMockSummaryCursor(timeStart = "2026-10-03 10:00:00", totalTime = "120", distanceTotal = "1000.0")
        every {
            mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any())
        } returns summaryCursor

        val sampleList = listOf(
            mapOf(
                WorkoutSamplesDbHelper.TIME to "2026-10-03 10:00:00",
                SensorType.CADENCE.name to 86.0
            )
        )
        val samplesCursor = createMockSamplesCursor(sampleList)
        every {
            mockSqlDb.query(match { it.startsWith("samples_") }, any(), any(), any(), any(), any(), any())
        } returns samplesCursor

        every { mockSportTypeDb.getBSportType(1L) } returns BSportType.RUN
        every { mockSportTypeDb.getTcxName(1L) } returns "Running"
        every { mockLapsDb.getLaps(101L) } returns emptyList()

        val exportInfo = ExportInfo("workout_no_running_dynamics", FileFormat.FIT, ExportType.FILE)
        val result = FitFileWriter(mockContext).doExport(exportInfo)
        assertTrue(result.success())

        val records = mutableListOf<RecordMesg>()
        val laps = mutableListOf<LapMesg>()
        val sessions = mutableListOf<SessionMesg>()

        val decode = Decode()
        val broadcaster = MesgBroadcaster(decode)
        broadcaster.addListener(RecordMesgListener { records.add(it) })
        broadcaster.addListener(LapMesgListener { laps.add(it) })
        broadcaster.addListener(SessionMesgListener { sessions.add(it) })
        FileInputStream(File(tempDir, exportInfo.shortPath)).use { decode.read(it, broadcaster) }

        assertNull(records[0].verticalOscillation)
        assertNull(records[0].stanceTime)
        assertNull(laps[0].avgVerticalOscillation)
        assertNull(laps[0].avgStanceTime)
        assertNull(sessions[0].avgVerticalOscillation)
        assertNull(sessions[0].avgStanceTime)
    }

    @Test
    fun testFitFileWriter_parseSoftwareVersion_handlesSemverAndBounds_TST_EXP_051_2() {
        assertEquals(5.0f, FitFileWriter.parseSoftwareVersion("5.0.0-dev"), 0.001f)
        assertEquals(5.12f, FitFileWriter.parseSoftwareVersion("5.12.3"), 0.001f)
        assertEquals(4.9f, FitFileWriter.parseSoftwareVersion("4.9.41"), 0.001f)
        assertEquals(5.0f, FitFileWriter.parseSoftwareVersion("5"), 0.001f)
        assertEquals(FitFileWriter.MAX_FIT_SOFTWARE_VERSION, FitFileWriter.parseSoftwareVersion("999.99"), 0.001f)
        assertEquals(0.0f, FitFileWriter.parseSoftwareVersion(""), 0.001f)
        assertEquals(0.0f, FitFileWriter.parseSoftwareVersion(null), 0.001f)
        assertEquals(0.0f, FitFileWriter.parseSoftwareVersion("invalid"), 0.001f)
        assertEquals(0.0f, FitFileWriter.parseSoftwareVersion("-1.2"), 0.001f)
    }

    @Test
    fun testFitFileWriter_encodesCreatorFileIdAndDeviceInfoMesg_TST_EXP_051_2() {
        val summaryCursor = createMockSummaryCursor()
        every {
            mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any())
        } returns summaryCursor

        val sampleList = listOf(
            mapOf(
                WorkoutSamplesDbHelper.TIME to "2026-10-03 10:00:00",
                SensorType.LATITUDE.name to 52.5200,
                SensorType.LONGITUDE.name to 13.4050,
                SensorType.ALTITUDE.name to 412.4,
                SensorType.HR.name to 145,
                SensorType.POWER.name to 230.0,
                SensorType.TEMPERATURE.name to 19.0
            )
        )
        val samplesCursor = createMockSamplesCursor(sampleList)
        every {
            mockSqlDb.query(match { it.startsWith("samples_") }, any(), any(), any(), any(), any(), any())
        } returns samplesCursor

        every { mockSportTypeDb.getBSportType(1L) } returns BSportType.BIKE
        every { mockSportTypeDb.getTcxName(1L) } returns "Biking"
        every { mockLapsDb.getLaps(101L) } returns emptyList()

        // Stub all 5 Strava selective-upload getters (Gate 3 Watchpoint 4)
        every { TrainingApplication.uploadStravaGPS() } returns true
        every { TrainingApplication.uploadStravaAltitude() } returns true
        every { TrainingApplication.uploadStravaHR() } returns true
        every { TrainingApplication.uploadStravaPower() } returns true
        every { TrainingApplication.uploadStravaCadence() } returns true

        val exportInfo = ExportInfo("workout_strava_creator", FileFormat.STRAVA, ExportType.FILE)
        val result = FitFileWriter(mockContext).doExport(exportInfo)
        assertTrue("Strava FIT export must succeed: ${result.answer()}", result.success())

        val exportedFile = File(tempDir, exportInfo.shortPath)
        assertTrue("Strava export file must end with .fit", exportedFile.name.endsWith(".fit"))
        assertTrue("Strava export file must exist in Strava/ dir", exportedFile.exists())

        val fileIds = mutableListOf<FileIdMesg>()
        val deviceInfos = mutableListOf<DeviceInfoMesg>()
        val records = mutableListOf<RecordMesg>()

        val decode = Decode()
        val broadcaster = MesgBroadcaster(decode)
        broadcaster.addListener(FileIdMesgListener { fileIds.add(it) })
        broadcaster.addListener(DeviceInfoMesgListener { deviceInfos.add(it) })
        broadcaster.addListener(RecordMesgListener { records.add(it) })
        FileInputStream(exportedFile).use { assertTrue(decode.read(it, broadcaster)) }

        assertEquals(1, fileIds.size)
        assertEquals(FitFileWriter.CREATOR_PRODUCT_NAME, fileIds[0].productName)
        assertEquals(Manufacturer.DEVELOPMENT, fileIds[0].manufacturer)

        assertEquals("Exactly one creator DeviceInfoMesg must be emitted", 1, deviceInfos.size)
        val creator = deviceInfos[0]
        assertEquals(DeviceIndex.CREATOR, creator.deviceIndex)
        assertEquals(Manufacturer.DEVELOPMENT, creator.manufacturer)
        assertEquals(1, creator.product)
        assertEquals(1L, creator.serialNumber)
        assertEquals(FitFileWriter.CREATOR_PRODUCT_NAME, creator.productName)
        val expectedSwVersion = FitFileWriter.parseSoftwareVersion(BuildConfig.VERSION_NAME)
        if (expectedSwVersion > 0.0f) {
            assertNotNull("Creator softwareVersion must be populated", creator.softwareVersion)
            assertEquals(expectedSwVersion, creator.softwareVersion!!, 0.01f)
        }

        // Verify barometric/EKF altitude stream is preserved in RecordMesg
        assertEquals(1, records.size)
        assertNotNull(records[0].altitude)
        assertEquals(412.4f, records[0].altitude!!, 0.25f)
        assertEquals(19.toByte(), records[0].temperature)
    }

    @Test
    fun testFitFileWriter_stravaSelectiveUploadOptOutsOmitGatedMetrics_TST_EXP_051_2() {
        val mockRrDb = mockk<WorkoutRrDatabaseManager>(relaxed = true)
        WorkoutRrDatabaseManager.resetForTesting(mockRrDb)
        WorkoutRepository.resetForTesting(null)
        try {
            val summaryCursor = createMockSummaryCursor(ascent = 120, descent = 115)
            every {
                mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any())
            } returns summaryCursor

            val sampleList = listOf(
                mapOf(
                    WorkoutSamplesDbHelper.TIME to "2026-10-03 10:00:00",
                    SensorType.LAP_NR.name to 1,
                    SensorType.LATITUDE.name to 52.5200,
                    SensorType.LONGITUDE.name to 13.4050,
                    SensorType.ALTITUDE.name to 350.0,
                    SensorType.HR.name to 155,
                    SensorType.CADENCE.name to 90.0,
                    SensorType.POWER.name to 250.0,
                    SensorType.PEDAL_POWER_BALANCE.name to 52.0,
                    SensorType.TORQUE_EFFECTIVENESS_L.name to 74.0,
                    SensorType.TORQUE_EFFECTIVENESS_R.name to 76.0,
                    SensorType.PEDAL_SMOOTHNESS_L.name to 22.0,
                    SensorType.PEDAL_SMOOTHNESS_R.name to 24.0,
                    SensorType.PEDAL_SMOOTHNESS.name to 23.0,
                    SensorType.TEMPERATURE.name to 20.0
                )
            )
            val samplesCursor = createMockSamplesCursor(sampleList)
            every {
                mockSqlDb.query(match { it.startsWith("samples_") }, any(), any(), any(), any(), any(), any())
            } returns samplesCursor

            every { mockSportTypeDb.getBSportType(1L) } returns BSportType.BIKE
            every { mockSportTypeDb.getTcxName(1L) } returns "Biking"
            every { mockLapsDb.getLaps(101L) } returns emptyList()
            every { mockSummariesDb.getExtremaValue(101L, SensorType.HR, ExtremaType.MAX) } returns 175.0
            every { mockSummariesDb.getExtremaValue(101L, SensorType.HR, ExtremaType.AVG) } returns 155.0
            every { mockSummariesDb.getExtremaValue(101L, SensorType.POWER, ExtremaType.MAX) } returns 410.0
            every { mockSummariesDb.getExtremaValue(101L, SensorType.POWER, ExtremaType.AVG) } returns 250.0
            every { mockSummariesDb.getExtremaValue(101L, SensorType.NORMALIZED_POWER, any()) } returns 265.0
            every { mockSummariesDb.getExtremaValue(101L, SensorType.INTENSITY_FACTOR, any()) } returns 0.88
            every { mockSummariesDb.getExtremaValue(101L, SensorType.TSS, any()) } returns 75.0
            every { mockSummariesDb.getExtremaValue(101L, SensorType.WORK_KJ, any()) } returns 900.0
            every { mockSummariesDb.getExtremaValue(101L, SensorType.CADENCE, ExtremaType.MAX) } returns 105.0
            every { mockSummariesDb.getExtremaValue(101L, SensorType.CADENCE, ExtremaType.AVG) } returns 90.0

            // Seed both in-window and trailing RR intervals (Gate 3 Watchpoint 2)
            every { mockRrDb.getIntervalsForWorkout(101L) } returns listOf(
                WorkoutRrInterval(workoutId = 101L, beatIndex = 0, beatTimestampMs = 1791021600000L, rrMs = 780f),
                WorkoutRrInterval(workoutId = 101L, beatIndex = 1, beatTimestampMs = 1791021699000L, rrMs = 790f)
            )

            // Stub all 5 Strava selective-upload getters: keep GPS, opt out of Altitude/HR/Power/Cadence (Watchpoint 4)
            every { TrainingApplication.uploadStravaGPS() } returns true
            every { TrainingApplication.uploadStravaAltitude() } returns false
            every { TrainingApplication.uploadStravaHR() } returns false
            every { TrainingApplication.uploadStravaPower() } returns false
            every { TrainingApplication.uploadStravaCadence() } returns false

            val exportInfo = ExportInfo("workout_strava_privacy", FileFormat.STRAVA, ExportType.FILE)
            val result = FitFileWriter(mockContext).doExport(exportInfo)
            assertTrue("Strava privacy FIT export must succeed: ${result.answer()}", result.success())

            val records = mutableListOf<RecordMesg>()
            val laps = mutableListOf<LapMesg>()
            val sessions = mutableListOf<SessionMesg>()
            val hrvs = mutableListOf<HrvMesg>()

            val decode = Decode()
            val broadcaster = MesgBroadcaster(decode)
            broadcaster.addListener(RecordMesgListener { records.add(it) })
            broadcaster.addListener(LapMesgListener { laps.add(it) })
            broadcaster.addListener(SessionMesgListener { sessions.add(it) })
            broadcaster.addListener(HrvMesgListener { hrvs.add(it) })
            FileInputStream(File(tempDir, exportInfo.shortPath)).use { assertTrue(decode.read(it, broadcaster)) }

            assertEquals("HR opt-out must omit all interleaved and trailing HrvMesg (Watchpoint 2)", 0, hrvs.size)
            assertEquals(1, records.size)
            assertNotNull("GPS enabled -> positionLat preserved", records[0].positionLat)
            assertNull("Altitude opted out -> omitted", records[0].altitude)
            assertNull("HR opted out -> omitted", records[0].heartRate)
            assertNull("Cadence opted out -> omitted", records[0].cadence)
            assertNull("Power opted out -> omitted", records[0].power)
            assertNull("Power opted out -> Record leftRightBalance omitted", records[0].leftRightBalance)
            assertNull("Power opted out -> Record torqueEffectivenessL omitted", records[0].leftTorqueEffectiveness)
            assertNull("Power opted out -> Record pedalSmoothnessCombined omitted", records[0].combinedPedalSmoothness)

            // Watchpoint 1: LapMesg & SessionMesg pedal dynamics omitted when power opted out
            assertEquals(1, laps.size)
            assertNull("Power opted out -> Lap leftRightBalance omitted", laps[0].leftRightBalance)
            assertNull("Power opted out -> Lap avgLeftTorqueEffectiveness omitted", laps[0].avgLeftTorqueEffectiveness)
            assertNull("Power opted out -> Lap avgCombinedPedalSmoothness omitted", laps[0].avgCombinedPedalSmoothness)

            assertEquals(1, sessions.size)
            assertNull("Altitude opted out -> Session totalAscent omitted", sessions[0].totalAscent)
            assertNull("Altitude opted out -> Session totalDescent omitted", sessions[0].totalDescent)
            assertNull("HR opted out -> Session avgHeartRate omitted", sessions[0].avgHeartRate)
            assertNull("HR opted out -> Session maxHeartRate omitted", sessions[0].maxHeartRate)
            assertNull("Power opted out -> Session avgPower omitted", sessions[0].avgPower)
            assertNull("Power opted out -> Session maxPower omitted", sessions[0].maxPower)
            assertNull("Power opted out -> Session leftRightBalance omitted", sessions[0].leftRightBalance)
            assertNull("Power opted out -> Session normalizedPower omitted", sessions[0].normalizedPower)
            assertNull("Power opted out -> Session intensityFactor omitted", sessions[0].intensityFactor)
            assertNull("Power opted out -> Session trainingStressScore omitted", sessions[0].trainingStressScore)
            assertNull("Power opted out -> Session totalWork omitted", sessions[0].totalWork)
            assertNull("Cadence opted out -> Session avgCadence omitted", sessions[0].avgCadence)
            assertNull("Cadence opted out -> Session maxCadence omitted", sessions[0].maxCadence)
        } finally {
            WorkoutRepository.resetForTesting(null)
            WorkoutRrDatabaseManager.resetForTesting(null)
        }
    }

    @Test
    fun testFileEncoderUse_propagatesCloseExceptionOnNonLocalReturnAndSuppressesOnPrimaryError() {
        val encoderNonLocal = mockk<com.garmin.fit.FileEncoder>()
        every { encoderNonLocal.close() } throws IllegalStateException("close failed on non-local return")

        fun invokeWithNonLocalReturn(): String {
            encoderNonLocal.use {
                return "early"
            }
        }

        val thrownOnNonLocal = try {
            invokeWithNonLocalReturn()
            null
        } catch (e: IllegalStateException) {
            e
        }
        assertNotNull("FileEncoder.use must propagate close() exception even on non-local return", thrownOnNonLocal)
        assertEquals("close failed on non-local return", thrownOnNonLocal?.message)

        val encoderPrimary = mockk<com.garmin.fit.FileEncoder>()
        every { encoderPrimary.close() } throws IllegalStateException("secondary close error")
        val thrownPrimary = try {
            encoderPrimary.use {
                throw IllegalArgumentException("primary block error")
            }
            null
        } catch (e: IllegalArgumentException) {
            e
        }
        assertNotNull("Primary block exception must propagate", thrownPrimary)
        assertEquals("primary block error", thrownPrimary?.message)
        assertEquals(1, thrownPrimary?.suppressed?.size)
        assertEquals("secondary close error", thrownPrimary?.suppressed?.firstOrNull()?.message)
    }

    @Test
    fun testFitFileWriter_gravelMtbHikeWalkAndIndoorSubSports_decodeCleanlyInSessionAndLap() {
        data class FitSportCase(
            val label: String,
            val bSport: BSportType,
            val gcName: String,
            val stravaName: String,
            val tcxName: String,
            val uiName: String,
            val isTrainer: Int,
            val expectedSport: Sport,
            val expectedSubSport: SubSport
        )

        val cases = listOf(
            FitSportCase("gravel", BSportType.BIKE, "gravel", "GravelRide", "Biking", "Gravel", 0, Sport.CYCLING, SubSport.GRAVEL_CYCLING),
            FitSportCase("mtb", BSportType.BIKE, "mtb", "MountainBikeRide", "Biking", "MTB", 0, Sport.CYCLING, SubSport.MOUNTAIN),
            FitSportCase("gravel_indoor", BSportType.BIKE, "gravel", "GravelRide", "Biking", "Gravel", 1, Sport.CYCLING, SubSport.INDOOR_CYCLING),
            FitSportCase("bike_outdoor", BSportType.BIKE, "bike", "Ride", "Biking", "Bike", 0, Sport.CYCLING, SubSport.GENERIC),
            FitSportCase("hike", BSportType.RUN, "hike", "Hike", "Walking", "Hike", 0, Sport.HIKING, SubSport.GENERIC),
            FitSportCase("walk", BSportType.RUN, "walk", "Walk", "Walking", "Walk", 0, Sport.WALKING, SubSport.GENERIC),
            FitSportCase("walk_indoor", BSportType.RUN, "walk", "Walk", "Walking", "Walk", 1, Sport.WALKING, SubSport.INDOOR_WALKING)
        )

        cases.forEach { tc ->
            val summaryCursor = createMockSummaryCursor(isTrainer = tc.isTrainer)
            every {
                mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any())
            } returns summaryCursor

            val samplesCursor = createMockSamplesCursor(
                listOf(
                    mapOf(
                        WorkoutSamplesDbHelper.TIME to "2026-10-03 10:00:00",
                        SensorType.HR.name to 135
                    )
                )
            )
            every {
                mockSqlDb.query(match { it.startsWith("samples_") }, any(), any(), any(), any(), any(), any())
            } returns samplesCursor

            every { mockSportTypeDb.getBSportType(1L) } returns tc.bSport
            every { mockSportTypeDb.getGcName(1L) } returns tc.gcName
            every { mockSportTypeDb.getStravaName(1L) } returns tc.stravaName
            every { mockSportTypeDb.getTcxName(1L) } returns tc.tcxName
            every { mockSportTypeDb.getUIName(1L) } returns tc.uiName
            every { mockLapsDb.getLaps(101L) } returns emptyList()

            val exportInfo = ExportInfo("workout_fit_${tc.label}", FileFormat.FIT, ExportType.FILE)
            val result = FitFileWriter(mockContext).doExport(exportInfo)
            assertTrue("${tc.label}: FIT export must succeed", result.success())

            val sessions = mutableListOf<SessionMesg>()
            val laps = mutableListOf<LapMesg>()
            val decode = Decode()
            val broadcaster = MesgBroadcaster(decode)
            broadcaster.addListener(SessionMesgListener { sessions.add(it) })
            broadcaster.addListener(LapMesgListener { laps.add(it) })
            FileInputStream(File(tempDir, exportInfo.shortPath)).use {
                assertTrue("${tc.label}: FIT file must decode", decode.read(it, broadcaster))
            }

            assertEquals("${tc.label}: expected 1 SessionMesg", 1, sessions.size)
            assertEquals("${tc.label}: Session Sport mismatch", tc.expectedSport, sessions[0].sport)
            assertEquals("${tc.label}: Session SubSport mismatch", tc.expectedSubSport, sessions[0].subSport)
            assertEquals("${tc.label}: expected 1 LapMesg", 1, laps.size)
            assertEquals("${tc.label}: Lap Sport mismatch", tc.expectedSport, laps[0].sport)
            assertEquals("${tc.label}: Lap SubSport mismatch", tc.expectedSubSport, laps[0].subSport)
        }
    }
}

