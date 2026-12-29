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

import android.app.Application
import android.content.ContentValues
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.LapRunningDynamics
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.exporter.BaseExporter
import com.atrainingtracker.trainingtracker.exporter.ExportInfo
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.migration.LegacyImportEngine
import com.atrainingtracker.trainingtracker.migration.parsers.FitWorkoutParser
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSampleRecord
import com.garmin.fit.Activity
import com.garmin.fit.ActivityMesg
import com.garmin.fit.DateTime
import com.garmin.fit.Decode
import com.garmin.fit.FileEncoder
import com.garmin.fit.FileIdMesg
import com.garmin.fit.Fit
import com.garmin.fit.LapMesg
import com.garmin.fit.LapMesgListener
import com.garmin.fit.Manufacturer
import com.garmin.fit.MesgBroadcaster
import com.garmin.fit.RecordMesg
import com.garmin.fit.RecordMesgListener
import com.garmin.fit.SessionMesg
import com.garmin.fit.SessionMesgListener
import com.garmin.fit.Sport
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * End-to-end Robolectric SQLite & binary Garmin FIT SDK round-trip verification suite for
 * Running Dynamics across `FitFileWriter`, `FitRunningDynamicsCodec`, `FitWorkoutParser`,
 * `LegacyImportEngine`, `WorkoutSamples.db`, `Laps.db` v4, and `WorkoutSummaries.db`
 * (`REQ-EXP-054.2`, `REQ-EXP-054.4`, `TST-EXP-054.2`, `TST-EXP-054.4`, `ATT-8191`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FitRunningDynamicsRoundTripTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        setStaticField(TrainingApplication::class.java, "cAppContext", app)
        setStaticField(
            TrainingApplication::class.java,
            "cSharedPreferences",
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(app)
        )
        resetDatabases()
    }

    @After
    fun tearDown() {
        resetDatabases()
        setStaticField(TrainingApplication::class.java, "cAppContext", null)
        setStaticField(TrainingApplication::class.java, "cSharedPreferences", null)
    }

    private fun resetDatabases() {
        WorkoutRepository.resetForTesting()
        LapsDatabaseManager.resetForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        app.deleteDatabase(LapsDatabaseManager.LapsDbHelper.DB_NAME)
        app.deleteDatabase(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.DB_NAME)
        app.deleteDatabase(WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.DB_NAME)
    }

    private fun setStaticField(clazz: Class<*>, fieldName: String, value: Any?) {
        val field = clazz.getDeclaredField(fieldName)
        field.isAccessible = true
        field.set(null, value)
    }

    private fun utcDate(iso: String): Date =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.parse(iso)!!

    private data class DecodedFit(
        val records: List<RecordMesg>,
        val laps: List<LapMesg>,
        val sessions: List<SessionMesg>
    )

    private fun decodeFit(file: File): DecodedFit {
        val records = mutableListOf<RecordMesg>()
        val laps = mutableListOf<LapMesg>()
        val sessions = mutableListOf<SessionMesg>()
        val decode = Decode()
        val broadcaster = MesgBroadcaster(decode)
        broadcaster.addListener(RecordMesgListener { records.add(it) })
        broadcaster.addListener(LapMesgListener { laps.add(it) })
        broadcaster.addListener(SessionMesgListener { sessions.add(it) })
        file.inputStream().use { assertTrue(decode.read(it, broadcaster)) }
        return DecodedFit(records, laps, sessions)
    }

    @Test
    @Tst("TST-EXP-054.4")
    fun testMultiLapZeroBasedFitRoundTrip_preservesDistinctLap0AndLap1RunningDynamics() = runBlocking {
        // 1. Author a realistic 2-lap running FIT file (0-based lap indices 0 & 1 on import)
        //    with distinct Running Dynamics values on Lap 0 vs Lap 1 and NO explicit VR on Lap 1
        //    so automatic VR derivation is verified alongside explicit VR.
        val sourceFit = File(app.cacheDir, "rd_multilap_source.fit")
        val t0 = utcDate("2026-12-01 07:00:00")
        val t1 = utcDate("2026-12-01 07:00:10")
        val t2 = utcDate("2026-12-01 07:00:20")
        val t3 = utcDate("2026-12-01 07:00:30")
        val t4 = utcDate("2026-12-01 07:00:40")

        val enc = FileEncoder(sourceFit, Fit.ProtocolVersion.V2_0)
        enc.write(FileIdMesg().apply {
            type = com.garmin.fit.File.ACTIVITY
            manufacturer = Manufacturer.GARMIN
            timeCreated = DateTime(t0)
        })
        // Lap 0 records: VO=80 mm (8.0 cm), GCT=250 ms, GCTB=50.6%, SL=1000 mm (1.00 m), explicit VR=8.0%
        listOf(t0 to 0f, t1 to 35f).forEach { (dt, dist) ->
            enc.write(RecordMesg().apply {
                timestamp = DateTime(dt)
                distance = dist
                speed = 3.5f
                verticalOscillation = 80.0f
                stanceTime = 250.0f
                stanceTimeBalance = 50.6f
                stepLength = 1000.0f
                verticalRatio = 8.0f
            })
        }
        // Lap 1 records: VO=96 mm (9.6 cm), GCT=215 ms, GCTB=49.2%, SL=1200 mm (1.20 m), VR OMITTED -> derived 8.0%
        listOf(t2 to 75f, t3 to 115f).forEach { (dt, dist) ->
            enc.write(RecordMesg().apply {
                timestamp = DateTime(dt)
                distance = dist
                speed = 4.0f
                verticalOscillation = 96.0f
                stanceTime = 215.0f
                stanceTimeBalance = 49.2f
                stepLength = 1200.0f
            })
        }
        enc.write(LapMesg().apply {
            startTime = DateTime(t0); timestamp = DateTime(t2)
            totalTimerTime = 20f; totalElapsedTime = 20f; totalDistance = 70f
            avgVerticalOscillation = 80.0f; avgStanceTime = 250.0f
            avgStanceTimeBalance = 50.6f; avgStepLength = 1000.0f; avgVerticalRatio = 8.0f
        })
        enc.write(LapMesg().apply {
            startTime = DateTime(t2); timestamp = DateTime(t4)
            totalTimerTime = 20f; totalElapsedTime = 20f; totalDistance = 80f
            avgVerticalOscillation = 96.0f; avgStanceTime = 215.0f
            avgStanceTimeBalance = 49.2f; avgStepLength = 1200.0f
            // avgVerticalRatio omitted -> derived 9.6 / 1.2 = 8.0%
        })
        enc.write(SessionMesg().apply {
            startTime = DateTime(t0); timestamp = DateTime(t4)
            sport = Sport.RUNNING
            totalTimerTime = 40f; totalElapsedTime = 40f; totalDistance = 150f
            avgVerticalOscillation = 88.0f; avgStanceTime = 232.5f
            avgStanceTimeBalance = 49.9f; avgStepLength = 1100.0f; avgVerticalRatio = 8.0f
        })
        enc.write(ActivityMesg().apply {
            timestamp = DateTime(t4); totalTimerTime = 40f; numSessions = 1; type = Activity.MANUAL
        })
        enc.close()

        // 2. Import FIT into real SQLite via LegacyImportEngine
        val importResult = LegacyImportEngine.importFromFitResult(app, sourceFit, uploadToStrava = false)
        assertEquals(LegacyImportEngine.ImportStatus.SUCCESS, importResult.status)
        val workoutId = importResult.workoutId!!
        assertTrue(workoutId > 0L)

        val repo = WorkoutRepository.getInstance(app)
        val laps = repo.getLaps(workoutId)
        assertEquals(2, laps.size)
        // Verify distinct 0-based lap averages in Laps.db v4
        assertEquals(0L, laps[0].lapNr)
        assertEquals(8.0, laps[0].avgVerticalOscillationCm!!, 0.02)
        assertEquals(250.0, laps[0].avgGroundContactTimeMs!!, 0.2)
        assertEquals(50.6, laps[0].avgGroundContactBalancePct!!, 0.02)
        assertEquals(1.00, laps[0].avgStepLengthM!!, 0.002)
        assertEquals(8.0, laps[0].avgVerticalRatioPct!!, 0.02)

        assertEquals(1L, laps[1].lapNr)
        assertEquals(9.6, laps[1].avgVerticalOscillationCm!!, 0.02)
        assertEquals(215.0, laps[1].avgGroundContactTimeMs!!, 0.2)
        assertEquals(49.2, laps[1].avgGroundContactBalancePct!!, 0.02)
        assertEquals(1.20, laps[1].avgStepLengthM!!, 0.002)
        assertEquals(8.0, laps[1].avgVerticalRatioPct!!, 0.02)

        // Verify session extrema in TABLE_EXTREMA_VALUES
        assertEquals(8.8, repo.getExtremaValue(workoutId, SensorType.VERTICAL_OSCILLATION, ExtremaType.AVG)!!, 0.02)
        assertEquals(232.5, repo.getExtremaValue(workoutId, SensorType.GROUND_CONTACT_TIME, ExtremaType.AVG)!!, 0.2)
        assertEquals(49.9, repo.getExtremaValue(workoutId, SensorType.GROUND_CONTACT_BALANCE, ExtremaType.AVG)!!, 0.02)
        assertEquals(1.10, repo.getExtremaValue(workoutId, SensorType.STEP_LENGTH, ExtremaType.AVG)!!, 0.002)
        assertEquals(8.0, repo.getExtremaValue(workoutId, SensorType.VERTICAL_RATIO, ExtremaType.AVG)!!, 0.02)

        // 3. Re-export via FitFileWriter -> verify ZERO Lap 0 / Lap 1 collision in binary FIT!
        val fileBaseName = WorkoutSummariesDatabaseManager.getInstance(app).getBaseFileName(workoutId)!!
        val exportInfo = ExportInfo(fileBaseName, FileFormat.FIT, ExportType.FILE)
        val writer = FitFileWriter(app)
        val exportResult = writer.doExport(exportInfo)
        assertTrue("Re-export must succeed: ${exportResult.answer()}", exportResult.success())

        val exportedFile = File(BaseExporter.getBaseDirFile(app), exportInfo.shortPath)
        val decoded = decodeFit(exportedFile)
        assertEquals(4, decoded.records.size)
        assertEquals(80.0f, decoded.records[0].verticalOscillation!!, 0.2f)
        assertEquals(1000.0f, decoded.records[0].stepLength!!, 1.0f)
        assertEquals(96.0f, decoded.records[2].verticalOscillation!!, 0.2f)
        assertEquals(1200.0f, decoded.records[2].stepLength!!, 1.0f)
        assertEquals(8.0f, decoded.records[2].verticalRatio!!, 0.02f)

        assertEquals(2, decoded.laps.size)
        // Lap 0 MUST stay 80 mm / 250 ms / 50.6% / 1000 mm (NOT collided with Lap 1's 96 mm!)
        assertEquals(80.0f, decoded.laps[0].avgVerticalOscillation!!, 0.2f)
        assertEquals(250.0f, decoded.laps[0].avgStanceTime!!, 0.2f)
        assertEquals(50.6f, decoded.laps[0].avgStanceTimeBalance!!, 0.02f)
        assertEquals(1000.0f, decoded.laps[0].avgStepLength!!, 1.0f)
        assertEquals(8.0f, decoded.laps[0].avgVerticalRatio!!, 0.02f)

        // Lap 1 MUST stay 96 mm / 215 ms / 49.2% / 1200 mm / 8.0%
        assertEquals(96.0f, decoded.laps[1].avgVerticalOscillation!!, 0.2f)
        assertEquals(215.0f, decoded.laps[1].avgStanceTime!!, 0.2f)
        assertEquals(49.2f, decoded.laps[1].avgStanceTimeBalance!!, 0.02f)
        assertEquals(1200.0f, decoded.laps[1].avgStepLength!!, 1.0f)
        assertEquals(8.0f, decoded.laps[1].avgVerticalRatio!!, 0.02f)

        val session = decoded.sessions.single()
        assertEquals(88.0f, session.avgVerticalOscillation!!, 0.2f)
        assertEquals(232.5f, session.avgStanceTime!!, 0.2f)
        assertEquals(49.9f, session.avgStanceTimeBalance!!, 0.02f)
        assertEquals(1100.0f, session.avgStepLength!!, 1.0f)
        assertEquals(8.0f, session.avgVerticalRatio!!, 0.02f)

        // 4. Parse exported FIT again via FitWorkoutParser confirming lossless round-trip
        val reparsed = FitWorkoutParser.parse(exportedFile, app).getOrThrow()
        assertEquals(2, reparsed.parsedLaps.size)
        assertEquals(8.0, reparsed.parsedLaps[0].runningDynamics!!.avgVerticalOscillationCm!!, 0.02)
        assertEquals(9.6, reparsed.parsedLaps[1].runningDynamics!!.avgVerticalOscillationCm!!, 0.02)
        assertNotNull(reparsed.sessionRunningDynamics)
        assertEquals(8.8, reparsed.sessionRunningDynamics!!.avgVerticalOscillationCm!!, 0.02)
    }

    @Test
    @Tst("TST-EXP-054.4")
    fun testSummaryOnlyFitFallback_persistsLapAndSessionRunningDynamicsWithout1HzSamples() = runBlocking {
        // FIT file with GPS/speed records lacking 1-Hz RD, carrying RD averages ONLY on LapMesg & SessionMesg
        val summaryOnlyFit = File(app.cacheDir, "rd_summary_only.fit")
        val t0 = utcDate("2026-12-01 10:00:00")
        val t1 = utcDate("2026-12-01 10:00:30")
        val t2 = utcDate("2026-12-01 10:01:00")

        val enc = FileEncoder(summaryOnlyFit, Fit.ProtocolVersion.V2_0)
        enc.write(FileIdMesg().apply {
            type = com.garmin.fit.File.ACTIVITY
            manufacturer = Manufacturer.GARMIN
            timeCreated = DateTime(t0)
        })
        enc.write(RecordMesg().apply { timestamp = DateTime(t0); distance = 0f; speed = 3.2f })
        enc.write(RecordMesg().apply { timestamp = DateTime(t1); distance = 100f; speed = 3.8f })
        enc.write(LapMesg().apply {
            startTime = DateTime(t0); timestamp = DateTime(t1)
            totalTimerTime = 30f; totalElapsedTime = 30f; totalDistance = 100f
            avgVerticalOscillation = 75.0f; avgStanceTime = 260.0f
            avgStanceTimeBalance = 51.0f; avgStepLength = 950.0f
        })
        enc.write(LapMesg().apply {
            startTime = DateTime(t1); timestamp = DateTime(t2)
            totalTimerTime = 30f; totalElapsedTime = 30f; totalDistance = 115f
            avgVerticalOscillation = 90.0f; avgStanceTime = 225.0f
            avgStanceTimeBalance = 49.0f; avgStepLength = 1250.0f
        })
        enc.write(SessionMesg().apply {
            startTime = DateTime(t0); timestamp = DateTime(t2)
            sport = Sport.RUNNING
            totalTimerTime = 60f; totalElapsedTime = 60f; totalDistance = 215f
            avgVerticalOscillation = 82.5f; avgStanceTime = 242.5f
            avgStanceTimeBalance = 50.0f; avgStepLength = 1100.0f
        })
        enc.write(ActivityMesg().apply {
            timestamp = DateTime(t2); totalTimerTime = 60f; numSessions = 1; type = Activity.MANUAL
        })
        enc.close()

        val imported = LegacyImportEngine.importFromFitResult(app, summaryOnlyFit, uploadToStrava = false)
        assertEquals(LegacyImportEngine.ImportStatus.SUCCESS, imported.status)
        val wid = imported.workoutId!!
        val repo = WorkoutRepository.getInstance(app)

        // Session fallback persisted into TABLE_EXTREMA_VALUES (including auto-derived VR 8.25 / 1.1 = 7.5%)
        assertEquals(8.25, repo.getExtremaValue(wid, SensorType.VERTICAL_OSCILLATION, ExtremaType.AVG)!!, 0.02)
        assertEquals(242.5, repo.getExtremaValue(wid, SensorType.GROUND_CONTACT_TIME, ExtremaType.AVG)!!, 0.2)
        assertEquals(50.0, repo.getExtremaValue(wid, SensorType.GROUND_CONTACT_BALANCE, ExtremaType.AVG)!!, 0.02)
        assertEquals(1.10, repo.getExtremaValue(wid, SensorType.STEP_LENGTH, ExtremaType.AVG)!!, 0.002)
        assertEquals(7.5, repo.getExtremaValue(wid, SensorType.VERTICAL_RATIO, ExtremaType.AVG)!!, 0.02)

        // Re-export must pull distinct per-lap RD from Laps.db v4 (NOT overwrite with session averages!)
        val base = WorkoutSummariesDatabaseManager.getInstance(app).getBaseFileName(wid)!!
        val exportInfo = ExportInfo(base, FileFormat.FIT, ExportType.FILE)
        assertTrue(FitFileWriter(app).doExport(exportInfo).success())
        val decoded = decodeFit(File(BaseExporter.getBaseDirFile(app), exportInfo.shortPath))
        assertEquals(2, decoded.laps.size)
        assertEquals(75.0f, decoded.laps[0].avgVerticalOscillation!!, 0.2f)
        assertEquals(90.0f, decoded.laps[1].avgVerticalOscillation!!, 0.2f)
        assertEquals(950.0f, decoded.laps[0].avgStepLength!!, 1.0f)
        assertEquals(1250.0f, decoded.laps[1].avgStepLength!!, 1.0f)
        assertEquals(82.5f, decoded.sessions.single().avgVerticalOscillation!!, 0.2f)
        assertEquals(7.5f, decoded.sessions.single().avgVerticalRatio!!, 0.02f)
    }

    @Test
    @Tst("TST-EXP-054.2")
    fun testFitRunningDynamicsCodec_explicitVrPrecedenceOverDerived() {
        val sample = WorkoutSampleRecord(
            verticalOscillationCm = 8.5,
            stepLengthM = 1.00,
            verticalRatioPct = 9.4
        )
        val record = RecordMesg()
        FitRunningDynamicsCodec.writeRecordFields(record, sample)
        assertEquals(9.4f, record.verticalRatio!!, 0.01f)

        val derivedRecord = RecordMesg()
        FitRunningDynamicsCodec.writeRecordFields(
            derivedRecord,
            WorkoutSampleRecord(verticalOscillationCm = 8.5, stepLengthM = 1.00, verticalRatioPct = null)
        )
        assertEquals(8.5f, derivedRecord.verticalRatio!!, 0.01f)

        val decodedValues = ContentValues()
        val found = mutableSetOf<SensorType>()
        FitRunningDynamicsCodec.readRecordFields(derivedRecord, decodedValues, found)
        assertTrue(found.contains(SensorType.VERTICAL_RATIO))
        assertEquals(8.5, decodedValues.getAsDouble(SensorType.VERTICAL_RATIO.name), 0.02)
    }

    @Test
    @Tst("TST-EXP-054.4")
    fun testMultiLapFitExport_nonRdWalkingLapAndPartialRdLap_neverFabricateOrMixSessionRd() = runBlocking {
        // Multi-lap workout:
        // - Lap 0 (walking warmup): ZERO Running Dynamics samples and NULL persisted lap RD
        // - Lap 1 (partial RD): ONLY Vertical Oscillation (8.0 cm), NO Step Length, NO VR
        // - Lap 2 (full RD run): VO=9.6 cm, GCT=220 ms, GCTB=49.5%, SL=1.20 m, VR=8.0%
        val sourceFit = File(app.cacheDir, "rd_multilap_isolation.fit")
        val t0 = utcDate("2026-12-01 11:00:00")
        val t1 = utcDate("2026-12-01 11:00:10")
        val t2 = utcDate("2026-12-01 11:00:20")
        val t3 = utcDate("2026-12-01 11:00:30")
        val t4 = utcDate("2026-12-01 11:00:40")
        val t5 = utcDate("2026-12-01 11:00:50")
        val t6 = utcDate("2026-12-01 11:01:00")

        val enc = FileEncoder(sourceFit, Fit.ProtocolVersion.V2_0)
        enc.write(FileIdMesg().apply {
            type = com.garmin.fit.File.ACTIVITY
            manufacturer = Manufacturer.GARMIN
            timeCreated = DateTime(t0)
        })
        // Lap 0: walking warmup (no RD)
        listOf(t0 to 0f, t1 to 15f).forEach { (dt, dist) ->
            enc.write(RecordMesg().apply { timestamp = DateTime(dt); distance = dist; speed = 1.5f })
        }
        // Lap 1: partial RD (VO only, no StepLength, no VR)
        listOf(t2 to 45f, t3 to 80f).forEach { (dt, dist) ->
            enc.write(RecordMesg().apply {
                timestamp = DateTime(dt); distance = dist; speed = 3.5f
                verticalOscillation = 80.0f
            })
        }
        // Lap 2: full RD running
        listOf(t4 to 120f, t5 to 160f).forEach { (dt, dist) ->
            enc.write(RecordMesg().apply {
                timestamp = DateTime(dt); distance = dist; speed = 4.0f
                verticalOscillation = 96.0f
                stanceTime = 220.0f
                stanceTimeBalance = 49.5f
                stepLength = 1200.0f
                verticalRatio = 8.0f
            })
        }
        enc.write(LapMesg().apply {
            startTime = DateTime(t0); timestamp = DateTime(t2)
            totalTimerTime = 20f; totalElapsedTime = 20f; totalDistance = 30f
        })
        enc.write(LapMesg().apply {
            startTime = DateTime(t2); timestamp = DateTime(t4)
            totalTimerTime = 20f; totalElapsedTime = 20f; totalDistance = 70f
            avgVerticalOscillation = 80.0f
        })
        enc.write(LapMesg().apply {
            startTime = DateTime(t4); timestamp = DateTime(t6)
            totalTimerTime = 20f; totalElapsedTime = 20f; totalDistance = 80f
            avgVerticalOscillation = 96.0f; avgStanceTime = 220.0f
            avgStanceTimeBalance = 49.5f; avgStepLength = 1200.0f; avgVerticalRatio = 8.0f
        })
        enc.write(SessionMesg().apply {
            startTime = DateTime(t0); timestamp = DateTime(t6)
            sport = Sport.RUNNING
            totalTimerTime = 60f; totalElapsedTime = 60f; totalDistance = 180f
            avgVerticalOscillation = 88.0f; avgStanceTime = 220.0f
            avgStanceTimeBalance = 49.5f; avgStepLength = 1200.0f; avgVerticalRatio = 8.0f
        })
        enc.write(ActivityMesg().apply {
            timestamp = DateTime(t6); totalTimerTime = 60f; numSessions = 1; type = Activity.MANUAL
        })
        enc.close()

        val imported = LegacyImportEngine.importFromFitResult(app, sourceFit, uploadToStrava = false)
        assertEquals(LegacyImportEngine.ImportStatus.SUCCESS, imported.status)
        val wid = imported.workoutId!!
        val base = WorkoutSummariesDatabaseManager.getInstance(app).getBaseFileName(wid)!!
        val exportInfo = ExportInfo(base, FileFormat.FIT, ExportType.FILE)
        assertTrue(FitFileWriter(app).doExport(exportInfo).success())

        val decoded = decodeFit(File(BaseExporter.getBaseDirFile(app), exportInfo.shortPath))
        assertEquals(3, decoded.laps.size)

        // Lap 0 (walking warmup): MUST NOT fabricate ANY RD fields from sessionRdAcc
        val walkLap = decoded.laps[0]
        assertNull("Walking warmup lap must not fabricate avgVerticalOscillation", walkLap.avgVerticalOscillation)
        assertNull("Walking warmup lap must not fabricate avgStanceTime", walkLap.avgStanceTime)
        assertNull("Walking warmup lap must not fabricate avgStanceTimeBalance", walkLap.avgStanceTimeBalance)
        assertNull("Walking warmup lap must not fabricate avgStepLength", walkLap.avgStepLength)
        assertNull("Walking warmup lap must not fabricate avgVerticalRatio", walkLap.avgVerticalRatio)

        // Lap 1 (partial RD): MUST keep VO=80mm and MUST NOT pull Session StepLength or synthesize chimeric VR
        val partialLap = decoded.laps[1]
        assertEquals(80.0f, partialLap.avgVerticalOscillation!!, 0.2f)
        assertNull("Partial-RD lap must not mix Session avgStanceTime", partialLap.avgStanceTime)
        assertNull("Partial-RD lap must not mix Session avgStanceTimeBalance", partialLap.avgStanceTimeBalance)
        assertNull("Partial-RD lap must not mix Session avgStepLength", partialLap.avgStepLength)
        assertNull("Partial-RD lap must not synthesize chimeric avgVerticalRatio", partialLap.avgVerticalRatio)

        // Lap 2 (full RD): MUST retain all 5 authentic running dynamics fields
        val runLap = decoded.laps[2]
        assertEquals(96.0f, runLap.avgVerticalOscillation!!, 0.2f)
        assertEquals(220.0f, runLap.avgStanceTime!!, 0.2f)
        assertEquals(49.5f, runLap.avgStanceTimeBalance!!, 0.02f)
        assertEquals(1200.0f, runLap.avgStepLength!!, 1.0f)
        assertEquals(8.0f, runLap.avgVerticalRatio!!, 0.02f)

        // Direct codec guard: even when sessionAcc is passed to applyToLap alongside a partial lapAcc,
        // sessionAcc must never leak per-field into the partial lap.
        val partialAcc = FitRunningDynamicsCodec.Accumulator().apply {
            add(WorkoutSampleRecord(verticalOscillationCm = 8.0))
        }
        val sessionAcc = FitRunningDynamicsCodec.Accumulator().apply {
            add(WorkoutSampleRecord(verticalOscillationCm = 9.6, stepLengthM = 1.20, groundContactTimeMs = 220.0))
        }
        val directLapMesg = LapMesg()
        FitRunningDynamicsCodec.applyToLap(directLapMesg, partialAcc, null, sessionAcc)
        assertEquals(80.0f, directLapMesg.avgVerticalOscillation!!, 0.2f)
        assertNull(directLapMesg.avgStepLength)
        assertNull(directLapMesg.avgVerticalRatio)
        assertNull(directLapMesg.avgStanceTime)
    }

    @Test
    @Tst("TST-EXP-054.4")
    fun testThreeLapZeroBasedFitExport_emptySampleMiddleLap_neverStealsNextLapAccumulator() = runBlocking {
        // 3-lap 0-based FIT workout (lapNr = 0, 1, 2):
        // - Lap 0 (t0..t2): 1-Hz RD samples (VO=8.0 cm, GCT=250 ms, GCTB=50.5%, SL=1.00 m, VR=8.0%)
        // - Lap 1 (t2..t4): ZERO 1-Hz samples (e.g. pause / dropout lap)
        // - Lap 2 (t4..t6): 1-Hz RD samples (VO=9.6 cm, GCT=215 ms, GCTB=49.2%, SL=1.20 m, VR=8.0%)
        // Verifies FitFileWriter never uses an off-by-one lapSeq fallback that steals Lap 2's accumulator for Lap 1.
        val t0 = utcDate("2026-12-01 12:00:00")
        val t1 = utcDate("2026-12-01 12:00:10")
        val t2 = utcDate("2026-12-01 12:00:20")
        val t4 = utcDate("2026-12-01 12:00:40")
        val t5 = utcDate("2026-12-01 12:00:50")
        val t6 = utcDate("2026-12-01 12:01:00")

        val sourceNullLap1 = File(app.cacheDir, "rd_3lap_empty_mid_null.fit")
        writeThreeLapEmptyMiddleFit(sourceNullLap1, t0, t1, t2, t4, t5, t6, middleLapPersistedRd = null)

        val importedNull = LegacyImportEngine.importFromFitResult(app, sourceNullLap1, uploadToStrava = false)
        assertEquals(LegacyImportEngine.ImportStatus.SUCCESS, importedNull.status)
        val widNull = importedNull.workoutId!!
        val baseNull = WorkoutSummariesDatabaseManager.getInstance(app).getBaseFileName(widNull)!!
        val exportInfoNull = ExportInfo(baseNull, FileFormat.FIT, ExportType.FILE)
        assertTrue(FitFileWriter(app).doExport(exportInfoNull).success())

        val decodedNull = decodeFit(File(BaseExporter.getBaseDirFile(app), exportInfoNull.shortPath))
        assertEquals(3, decodedNull.laps.size)
        assertEquals(80.0f, decodedNull.laps[0].avgVerticalOscillation!!, 0.2f)
        // Case A: Empty-sample Lap 1 with null persisted RD MUST stay null (NOT steal Lap 2's 96 mm!)
        assertNull("Empty Lap 1 must not steal Lap 2 avgVerticalOscillation", decodedNull.laps[1].avgVerticalOscillation)
        assertNull("Empty Lap 1 must not steal Lap 2 avgStanceTime", decodedNull.laps[1].avgStanceTime)
        assertNull("Empty Lap 1 must not steal Lap 2 avgStanceTimeBalance", decodedNull.laps[1].avgStanceTimeBalance)
        assertNull("Empty Lap 1 must not steal Lap 2 avgStepLength", decodedNull.laps[1].avgStepLength)
        assertNull("Empty Lap 1 must not steal Lap 2 avgVerticalRatio", decodedNull.laps[1].avgVerticalRatio)
        assertEquals(96.0f, decodedNull.laps[2].avgVerticalOscillation!!, 0.2f)

        // Case B: Empty-sample Lap 1 with distinct persisted Laps.db v4 RD MUST emit its own persisted RD
        // (74 mm / 265 ms / 50.8% / 920 mm / 8.04%) and NOT be overwritten by Lap 2's 96 mm!
        resetDatabases()
        val sourcePersistedLap1 = File(app.cacheDir, "rd_3lap_empty_mid_persisted.fit")
        val persistedMidRd = LapRunningDynamics(
            avgVerticalOscillationCm = 7.4,
            avgGroundContactTimeMs = 265.0,
            avgGroundContactBalancePct = 50.8,
            avgStepLengthM = 0.92,
            avgVerticalRatioPct = 8.04
        )
        writeThreeLapEmptyMiddleFit(sourcePersistedLap1, t0, t1, t2, t4, t5, t6, middleLapPersistedRd = persistedMidRd)

        val importedPersisted = LegacyImportEngine.importFromFitResult(app, sourcePersistedLap1, uploadToStrava = false)
        assertEquals(LegacyImportEngine.ImportStatus.SUCCESS, importedPersisted.status)
        val widPersisted = importedPersisted.workoutId!!
        val basePersisted = WorkoutSummariesDatabaseManager.getInstance(app).getBaseFileName(widPersisted)!!
        val exportInfoPersisted = ExportInfo(basePersisted, FileFormat.FIT, ExportType.FILE)
        assertTrue(FitFileWriter(app).doExport(exportInfoPersisted).success())

        val decodedPersisted = decodeFit(File(BaseExporter.getBaseDirFile(app), exportInfoPersisted.shortPath))
        assertEquals(3, decodedPersisted.laps.size)
        assertEquals(80.0f, decodedPersisted.laps[0].avgVerticalOscillation!!, 0.2f)
        assertEquals(74.0f, decodedPersisted.laps[1].avgVerticalOscillation!!, 0.2f)
        assertEquals(265.0f, decodedPersisted.laps[1].avgStanceTime!!, 0.2f)
        assertEquals(50.8f, decodedPersisted.laps[1].avgStanceTimeBalance!!, 0.02f)
        assertEquals(920.0f, decodedPersisted.laps[1].avgStepLength!!, 1.0f)
        assertEquals(8.04f, decodedPersisted.laps[1].avgVerticalRatio!!, 0.02f)
        assertEquals(96.0f, decodedPersisted.laps[2].avgVerticalOscillation!!, 0.2f)
    }

    private fun writeThreeLapEmptyMiddleFit(
        target: File,
        t0: Date,
        t1: Date,
        t2: Date,
        t4: Date,
        t5: Date,
        t6: Date,
        middleLapPersistedRd: LapRunningDynamics?
    ) {
        val enc = FileEncoder(target, Fit.ProtocolVersion.V2_0)
        enc.write(FileIdMesg().apply {
            type = com.garmin.fit.File.ACTIVITY
            manufacturer = Manufacturer.GARMIN
            timeCreated = DateTime(t0)
        })
        // Lap 0 records (t0, t1)
        listOf(t0 to 0f, t1 to 35f).forEach { (dt, dist) ->
            enc.write(RecordMesg().apply {
                timestamp = DateTime(dt); distance = dist; speed = 3.5f
                verticalOscillation = 80.0f; stanceTime = 250.0f
                stanceTimeBalance = 50.5f; stepLength = 1000.0f; verticalRatio = 8.0f
            })
        }
        // Lap 1 (t2..t4) intentionally has ZERO RecordMesg samples
        // Lap 2 records (t4, t5)
        listOf(t4 to 70f, t5 to 110f).forEach { (dt, dist) ->
            enc.write(RecordMesg().apply {
                timestamp = DateTime(dt); distance = dist; speed = 4.0f
                verticalOscillation = 96.0f; stanceTime = 215.0f
                stanceTimeBalance = 49.2f; stepLength = 1200.0f; verticalRatio = 8.0f
            })
        }
        enc.write(LapMesg().apply {
            startTime = DateTime(t0); timestamp = DateTime(t2)
            totalTimerTime = 20f; totalElapsedTime = 20f; totalDistance = 70f
            avgVerticalOscillation = 80.0f; avgStanceTime = 250.0f
            avgStanceTimeBalance = 50.5f; avgStepLength = 1000.0f; avgVerticalRatio = 8.0f
        })
        enc.write(LapMesg().apply {
            startTime = DateTime(t2); timestamp = DateTime(t4)
            totalTimerTime = 20f; totalElapsedTime = 20f; totalDistance = 0f
            middleLapPersistedRd?.let { rd ->
                rd.avgVerticalOscillationCm?.let { avgVerticalOscillation = (it * 10.0).toFloat() }
                rd.avgGroundContactTimeMs?.let { avgStanceTime = it.toFloat() }
                rd.avgGroundContactBalancePct?.let { avgStanceTimeBalance = it.toFloat() }
                rd.avgStepLengthM?.let { avgStepLength = (it * 1000.0).toFloat() }
                rd.avgVerticalRatioPct?.let { avgVerticalRatio = it.toFloat() }
            }
        })
        enc.write(LapMesg().apply {
            startTime = DateTime(t4); timestamp = DateTime(t6)
            totalTimerTime = 20f; totalElapsedTime = 20f; totalDistance = 80f
            avgVerticalOscillation = 96.0f; avgStanceTime = 215.0f
            avgStanceTimeBalance = 49.2f; avgStepLength = 1200.0f; avgVerticalRatio = 8.0f
        })
        enc.write(SessionMesg().apply {
            startTime = DateTime(t0); timestamp = DateTime(t6)
            sport = Sport.RUNNING
            totalTimerTime = 60f; totalElapsedTime = 60f; totalDistance = 150f
            avgVerticalOscillation = 88.0f; avgStanceTime = 232.5f
            avgStanceTimeBalance = 49.85f; avgStepLength = 1100.0f; avgVerticalRatio = 8.0f
        })
        enc.write(ActivityMesg().apply {
            timestamp = DateTime(t6); totalTimerTime = 60f; numSessions = 1; type = Activity.MANUAL
        })
        enc.close()
    }

    @Test
    @Tst("TST-FIL-075.3")
    fun testErtsRefreshedLapsExportToFitLapAndSessionMesg_tstFil075_3() = runBlocking {
        val baseName = "erts_fit_rd_roundtrip"
        val summariesDb = WorkoutSummariesDatabaseManager.getInstance(app).database
        val workoutId = summariesDb.insertOrThrow(
            WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME, baseName)
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_NAME, "ERTS FIT RD")
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.B_SPORT, BSportType.RUN.name)
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_START, "2026-12-04 12:00:00")
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_ACTIVE_s, 16)
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_TOTAL_s, 16)
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.DISTANCE_TOTAL_m, 48.0)
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.SPEED_AVERAGE_mps, 3.0)
            }
        )
        val samplesManager = WorkoutSamplesDatabaseManager.getInstance(app)
        val table = WorkoutSamplesDatabaseManager.getTableName(baseName)
        samplesManager.database.execSQL(
            "CREATE TABLE $table (_id INTEGER PRIMARY KEY AUTOINCREMENT, time TEXT, LATITUDE real, LONGITUDE real, " +
                "SPEED_mps real, PACE_spm real, DISTANCE_m real, DISTANCE_m_LAP real, BEARING real, ACCURACY real, " +
                "CADENCE real, VERTICAL_OSCILLATION real, GROUND_CONTACT_TIME real, STEP_LENGTH real, " +
                "VERTICAL_RATIO real, LAP_NR int, TIME_TOTAL int, TIME_ACTIVE int)"
        )
        val degPerM = 1.0 / 111_132.0
        for (i in 0 until 16) {
            val lapNr = if (i < 8) 1L else 2L
            samplesManager.database.insertOrThrow(table, null, ContentValues().apply {
                put("time", String.format(Locale.US, "2026-12-04 12:00:%02d", i))
                put("LATITUDE", 48.0 + (i * 3.0) * degPerM)
                put("LONGITUDE", 9.0)
                put("SPEED_mps", 3.0)
                put("DISTANCE_m", i * 3.0)
                put("DISTANCE_m_LAP", (i % 8) * 3.0)
                put("BEARING", 0.0)
                put("ACCURACY", 4.0)
                put("CADENCE", 90.0)
                put("VERTICAL_OSCILLATION", if (lapNr == 1L) 8.0 else 8.6)
                put("GROUND_CONTACT_TIME", if (lapNr == 1L) 242.0 else 234.0)
                put("STEP_LENGTH", 0.65)
                put("VERTICAL_RATIO", 12.3)
                put("LAP_NR", lapNr)
                put("TIME_TOTAL", i)
                put("TIME_ACTIVE", i)
            })
        }
        val lapsManager = LapsDatabaseManager.getInstance(app)
        lapsManager.saveLap(workoutId, 1L, "2026-12-04 12:00:00", 8, 24.0, 3.0, "Lap 1", null)
        lapsManager.saveLap(workoutId, 2L, "2026-12-04 12:00:08", 8, 24.0, 3.0, "Lap 2", null)

        assertTrue(com.atrainingtracker.trainingtracker.database.ErtsPostWorkoutRecomputer.recomputeWorkout(app, workoutId))

        val exportInfo = ExportInfo(baseName, FileFormat.FIT, ExportType.FILE)
        val writer = FitFileWriter(app)
        val result = writer.doExport(exportInfo)
        assertTrue("FIT export must succeed: ${result.answer()}", result.success())
        val fitFile = File(BaseExporter.getBaseDirFile(app), exportInfo.shortPath)
        assertTrue(fitFile.exists() && fitFile.length() > 0L)

        val decoded = decodeFit(fitFile)
        val decodedLaps = decoded.laps
        val decodedSession = decoded.sessions.single()

        assertEquals(2, decodedLaps.size)
        assertNotNull("Lap 1 FIT LapMesg must include avgStepLength", decodedLaps[0].avgStepLength)
        assertNotNull("Lap 1 FIT LapMesg must include avgVerticalRatio", decodedLaps[0].avgVerticalRatio)
        assertNotNull("Lap 2 FIT LapMesg must include avgStepLength", decodedLaps[1].avgStepLength)
        assertTrue("Lap 1 FIT avgStepLength (mm) must reflect ERTS ~1000 mm", decodedLaps[0].avgStepLength!! > 850f)
        assertNotNull("FIT SessionMesg must include avgStepLength", decodedSession.avgStepLength)
        assertNotNull("FIT SessionMesg must include avgVerticalRatio", decodedSession.avgVerticalRatio)
    }
}
