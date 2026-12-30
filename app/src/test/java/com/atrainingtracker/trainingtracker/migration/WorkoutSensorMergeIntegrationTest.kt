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

package com.atrainingtracker.trainingtracker.migration

import android.app.Application
import android.content.ContentValues
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrDatabaseManager
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrRepository
import com.atrainingtracker.trainingtracker.exporter.BaseExporter
import com.atrainingtracker.trainingtracker.exporter.ExportStatus
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.exporter.db.ExportStatusDatabaseManager
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.migration.parsers.FitRrBeat
import com.atrainingtracker.trainingtracker.migration.parsers.ParsedWorkoutData
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.repositories.WorkoutSensorMergeRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.garmin.fit.ActivityMesg
import com.garmin.fit.DateTime
import com.garmin.fit.FileEncoder
import com.garmin.fit.FileIdMesg
import com.garmin.fit.Fit
import com.garmin.fit.RecordMesg
import com.garmin.fit.SessionMesg
import com.garmin.fit.Sport
import com.garmin.fit.SubSport
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Date
import java.util.TimeZone

/**
 * End-to-end real Robolectric SQLite integration tests for duplicate workout missing-sensor and
 * RR/HRV merging across `WorkoutSamples.db`, `WorkoutSummaries.db`, `WorkoutRr.db`,
 * `WorkoutClusters.db`, `KnownLocations.db`, `ExportStatus.db`, and `StravaUpload.db`
 * (`REQ-MIG-063.1`–`.4`, `TST-MIG-063.1`, `TST-MIG-063.3`, `TST-MIG-063.4`).
 */
// Linked test specs: TST-MIG-063.1, TST-MIG-063.3, TST-MIG-063.4
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WorkoutSensorMergeIntegrationTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var originalTimeZone: TimeZone

    @Before
    fun setUp() {
        originalTimeZone = TimeZone.getDefault()
        app = ApplicationProvider.getApplicationContext()
        context = app
        setStaticField(TrainingApplication::class.java, "cAppContext", context)
        setStaticField(
            TrainingApplication::class.java,
            "cSharedPreferences",
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        )
        resetSingletons()
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(originalTimeZone)
        unmockkAll()
        resetSingletons()
        setStaticField(TrainingApplication::class.java, "cAppContext", null)
        setStaticField(TrainingApplication::class.java, "cSharedPreferences", null)
    }

    private fun resetSingletons() {
        DatabaseConnectionManager.quiesceAllDatabases(context, closeConnections = true)
        listOf(
            "WorkoutSummaries.db",
            "WorkoutSamples.db",
            "WorkoutRr.db",
            "WorkoutClusters.db",
            "KnownLocations.db",
            "ExportStatus.db",
            "StravaUpload.db",
            "Laps.db",
            "Climbs.db"
        ).forEach { context.deleteDatabase(it) }
        WorkoutSensorMergeRepository.resetForTesting(null)
        WorkoutRepository.resetForTesting(null)
        WorkoutRrRepository.resetForTesting(null)
        WorkoutRrDatabaseManager.resetForTesting(null)
        WorkoutClusterEngine.resetForTesting(null)
        WorkoutClusterRepository.resetForTesting(null)
        KnownLocationsRepository.resetForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        StravaUploadDbHelper.resetForTesting(null)
    }

    private fun setStaticField(clazz: Class<*>, fieldName: String, value: Any?) {
        try {
            val field = clazz.getDeclaredField(fieldName)
            field.isAccessible = true
            field.set(null, value)
        } catch (_: Exception) {
        }
    }

    private fun seedExistingFinishedWorkout(
        baseFileName: String,
        timeStart: String,
        columns: List<SensorType>,
        rows: List<ContentValues>,
        workoutName: String = "Existing Ride",
        source: WorkoutSource = WorkoutSource.TCX,
        finished: Int = 1,
        equipmentId: Long = -1L,
        sportId: Long = 2L,
        bSport: BSportType = BSportType.BIKE,
        description: String? = null,
        goal: String? = null,
        rpe: Int? = null,
        feel: Int? = null,
        method: String? = null,
        commute: Int = 0,
        trainer: Int = 0,
        race: Int = 0,
        epic: Int = 0,
        gcData: String = "T---H---G--"
    ): Long {
        val summariesDb = WorkoutSummariesDatabaseManager.getInstance(context).database
        val cv = ContentValues().apply {
            put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
            put(WorkoutSummaries.WORKOUT_NAME, workoutName)
            put(WorkoutSummaries.TIME_START, timeStart)
            put(WorkoutSummaries.SPORT_ID, sportId)
            put(WorkoutSummaries.B_SPORT, bSport.name)
            put(WorkoutSummaries.EQUIPMENT_ID, equipmentId)
            put(WorkoutSummaries.SOURCE, source.name)
            put(WorkoutSummaries.FINISHED, finished)
            put(WorkoutSummaries.TIME_ACTIVE_s, rows.size * 5)
            put(WorkoutSummaries.TIME_TOTAL_s, rows.size * 5)
            put(WorkoutSummaries.DISTANCE_TOTAL_m, 1000.0)
            put(WorkoutSummaries.GC_DATA, gcData)
            put(WorkoutSummaries.CLUSTER_ID, -1L)
            if (description != null) put(WorkoutSummaries.DESCRIPTION, description)
            if (goal != null) put(WorkoutSummaries.GOAL, goal)
            if (rpe != null) put(WorkoutSummaries.RPE, rpe)
            if (feel != null) put(WorkoutSummaries.FEEL, feel)
            if (method != null) put(WorkoutSummaries.METHOD, method)
            put(WorkoutSummaries.COMMUTE, commute)
            put(WorkoutSummaries.TRAINER, trainer)
            put(WorkoutSummaries.RACE, race)
            put(WorkoutSummaries.EPIC, epic)
        }
        val workoutId = summariesDb.insert(WorkoutSummaries.TABLE, null, cv)
        assertTrue(workoutId > 0L)

        val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(context)
        samplesMgr.createNewTable(baseFileName, columns)
        val table = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val samplesDb = samplesMgr.database
        rows.forEach { row ->
            assertTrue(samplesDb.insert(table, null, row) > 0L)
        }
        return workoutId
    }

    private fun createDuplicateFitFile(file: File, startEpochMs: Long, offsetSeconds: Long = 2L) {
        val encoder = FileEncoder(file, Fit.ProtocolVersion.V2_0)
        val fileId = FileIdMesg().apply {
            type = com.garmin.fit.File.ACTIVITY
            manufacturer = 1
            product = 1
            timeCreated = DateTime(Date(startEpochMs))
        }
        encoder.write(fileId)

        val offsetsSec = listOf(0L, 5L, 10L)
        val powers = listOf(220, 260, 240)
        val cadences = listOf<Short>(88, 92, 90)
        val hrs = listOf<Short>(170, 175, 172) // intentionally different from existing HR to prove non-overwrite!
        val balances = listOf<Short>(0x80.or(52).toShort(), 0x80.or(50).toShort(), 0x80.or(51).toShort())

        offsetsSec.forEachIndexed { idx, sec ->
            val rec = RecordMesg().apply {
                timestamp = DateTime(Date(startEpochMs + (sec + offsetSeconds) * 1000L))
                heartRate = hrs[idx]
                power = powers[idx]
                cadence = cadences[idx]
                leftRightBalance = balances[idx]
            }
            encoder.write(rec)
        }

        val session = SessionMesg().apply {
            timestamp = DateTime(Date(startEpochMs + 12_000L))
            startTime = DateTime(Date(startEpochMs + offsetSeconds * 1000L))
            sport = Sport.CYCLING
            subSport = SubSport.ROAD
            totalElapsedTime = 15f
            totalTimerTime = 15f
            totalDistance = 1000f
        }
        encoder.write(session)
        encoder.write(ActivityMesg().apply {
            timestamp = DateTime(Date(startEpochMs + 12_000L))
            numSessions = 1
        })
        encoder.close()
    }

    @Test
    fun ac1_crossFormatFitOverTcxUnderEuropeBerlinTz_mergesPowerCadenceDynamicsAndEmitsMutationEvent() = runBlocking {
        // Gate 3 critical finding #1: verify non-UTC device timezone aligns FIT and TCX identically
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))

        // 2026-06-15 08:00:00 UTC = 1781510400000 ms (10:00:00 CEST in Europe/Berlin)
        val startEpochMs = 1_781_510_400_000L
        val baseName = "2026-06-15_080000"
        val workoutId = seedExistingFinishedWorkout(
            baseFileName = baseName,
            timeStart = "2026-06-15 08:00:00",
            columns = listOf(SensorType.LATITUDE, SensorType.LONGITUDE, SensorType.HR),
            rows = listOf(
                ContentValues().apply { put("time", "2026-06-15 08:00:00"); put(SensorType.LATITUDE.name, 48.10); put(SensorType.LONGITUDE.name, 11.50); put(SensorType.HR.name, 140) },
                ContentValues().apply { put("time", "2026-06-15 08:00:05"); put(SensorType.LATITUDE.name, 48.11); put(SensorType.LONGITUDE.name, 11.51); put(SensorType.HR.name, 145) },
                ContentValues().apply { put("time", "2026-06-15 08:00:10"); put(SensorType.LATITUDE.name, 48.12); put(SensorType.LONGITUDE.name, 11.52); put(SensorType.HR.name, 148) }
            ),
            source = WorkoutSource.TCX,
            gcData = "T---H---G--"
        )

        val workoutRepo = WorkoutRepository.getInstance(app)
        val mutationDeferred = async {
            withTimeout(5_000L) {
                workoutRepo.workoutMutationEvents.first()
            }
        }

        val fitFile = File.createTempFile("2026-06-15_080000_garmin", ".fit").apply { deleteOnExit() }
        createDuplicateFitFile(fitFile, startEpochMs = startEpochMs, offsetSeconds = 2L)

        val result = LegacyImportEngine.importFromFitResult(context, fitFile, listener = null, uploadToStrava = false)

        assertEquals(LegacyImportEngine.ImportStatus.MERGED, result.status)
        assertEquals(workoutId, result.workoutId)

        // Zero duplicate summary rows created
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        val summaryCount = summariesMgr.database.rawQuery("SELECT COUNT(*) FROM ${WorkoutSummaries.TABLE}", null).use {
            it.moveToFirst(); it.getInt(0)
        }
        assertEquals(1, summaryCount)

        // Verify POWER, CADENCE, PEDAL_POWER_BALANCE columns dynamically added and merged; existing HR & row count untouched
        val samplesDb = WorkoutSamplesDatabaseManager.getInstance(context).database
        val table = WorkoutSamplesDatabaseManager.getTableName(baseName)
        val cols = SqliteSchemaUtils.getTableColumnNames(samplesDb, table)
        assertTrue(cols.contains(SensorType.POWER.name))
        assertTrue(cols.contains(SensorType.CADENCE.name))
        assertTrue(cols.contains(SensorType.PEDAL_POWER_BALANCE.name))

        val hrs = mutableListOf<Int>()
        val powers = mutableListOf<Double>()
        val cadences = mutableListOf<Double>()
        samplesDb.rawQuery(
            "SELECT ${SensorType.HR.name}, ${SensorType.POWER.name}, ${SensorType.CADENCE.name} FROM $table ORDER BY _id ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                hrs.add(c.getInt(0))
                powers.add(c.getDouble(1))
                cadences.add(c.getDouble(2))
            }
        }
        assertEquals(listOf(140, 145, 148), hrs)
        assertEquals(listOf(220.0, 260.0, 240.0), powers)
        assertEquals(listOf(88.0, 92.0, 90.0), cadences)

        // Extrema, cycling dynamics, GC_DATA, AccumulatedSensors updated
        assertEquals(260.0, summariesMgr.getExtremaValue(workoutId, SensorType.POWER, ExtremaType.MAX)!!, 0.01)
        assertEquals(240.0, summariesMgr.getExtremaValue(workoutId, SensorType.POWER, ExtremaType.AVG)!!, 0.01)
        assertEquals(92.0, summariesMgr.getExtremaValue(workoutId, SensorType.CADENCE, ExtremaType.MAX)!!, 0.01)
        assertNotNull(summariesMgr.getExtremaValue(workoutId, SensorType.PEDAL_POWER_BALANCE, ExtremaType.AVG))
        assertEquals("T--PHC--G--", summariesMgr.getString(workoutId, WorkoutSummaries.GC_DATA))

        val accumulated = summariesMgr.getAccumulatedSensorTypes(workoutId)
        assertTrue(SensorType.POWER in accumulated)
        assertTrue(SensorType.CADENCE in accumulated)
        assertTrue(SensorType.PEDAL_POWER_BALANCE in accumulated)

        // Reactive WorkoutMutationEvent.Finalized emitted
        val event = mutationDeferred.await()
        assertTrue(event is WorkoutMutationEvent.Finalized)
        assertEquals(workoutId, (event as WorkoutMutationEvent.Finalized).workoutId)
    }

    @Test
    fun ac2_missingRrIntervals_provisionsHrvColumnsAndPersistsBeats() = runBlocking {
        val baseName = "2026-06-16_090000"
        val startMs = 1_781_600_400_000L // 2026-06-16 09:00:00 UTC
        val rows = (0 until 20).map { i ->
            val sec = i * 3
            ContentValues().apply {
                put("time", String.format(java.util.Locale.US, "2026-06-16 09:00:%02d", sec))
                put(SensorType.HR.name, 130 + (i % 5))
            }
        }
        // Explicitly omit HRV_DFA_A1, HRV_RMSSD, HRV_ARTIFACT_RATE from table schema!
        val workoutId = seedExistingFinishedWorkout(
            baseFileName = baseName,
            timeStart = "2026-06-16 09:00:00",
            columns = listOf(SensorType.HR),
            rows = rows
        )

        val rrBeats = (0 until 60).map { idx ->
            FitRrBeat(rrMs = 750.0 + (idx % 4) * 15.0, anchorTimestampMs = startMs + idx * 780L)
        }
        val incoming = ParsedWorkoutData(
            bSportType = BSportType.BIKE,
            firstTime = "2026-06-16 09:00:00",
            parsedRrBeats = rrBeats
        )

        val result = LegacyImportEngine.persistParsedWorkout(
            context = context,
            baseFileName = "garmin_rr_dup",
            parsedWorkout = incoming,
            source = WorkoutSource.FIT,
            uploadToStrava = false,
            listener = null
        )

        assertEquals(LegacyImportEngine.ImportStatus.MERGED, result.status)
        assertEquals(workoutId, result.workoutId)

        val rrRepo = WorkoutRrRepository.getInstance(context)
        assertTrue(rrRepo.hasIntervalsForWorkoutBlocking(workoutId))
        assertEquals(60, rrRepo.getIntervalsForWorkoutBlocking(workoutId).size)

        // Verify Gate 3 finding #3: HRV columns were auto-provisioned before HrvPostWorkoutRecomputer ran
        val samplesDb = WorkoutSamplesDatabaseManager.getInstance(context).database
        val cols = SqliteSchemaUtils.getTableColumnNames(samplesDb, WorkoutSamplesDatabaseManager.getTableName(baseName))
        assertTrue(cols.contains(SensorType.HRV_DFA_A1.name))
        assertTrue(cols.contains(SensorType.HRV_RMSSD.name))
        assertTrue(cols.contains(SensorType.HRV_ARTIFACT_RATE.name))
    }

    @Test
    fun ac3_gpsAddition_rebuildsPolylineBoundsKnownLocationAndClusterWithoutOverwritingMetadata() = runBlocking {
        val baseName = "2026-06-17_070000"
        val workoutId = seedExistingFinishedWorkout(
            baseFileName = baseName,
            timeStart = "2026-06-17 07:00:00",
            columns = listOf(SensorType.HR),
            rows = listOf(
                ContentValues().apply { put("time", "2026-06-17 07:00:00"); put(SensorType.HR.name, 130) },
                ContentValues().apply { put("time", "2026-06-17 07:00:05"); put(SensorType.HR.name, 135) },
                ContentValues().apply { put("time", "2026-06-17 07:00:10"); put(SensorType.HR.name, 140) },
                ContentValues().apply { put("time", "2026-06-17 07:00:15"); put(SensorType.HR.name, 138) }
            ),
            workoutName = "Curated Morning Loop",
            equipmentId = 42L,
            sportId = 7L,
            bSport = BSportType.BIKE,
            gcData = "T---H------"
        )

        val incomingSamples = listOf(
            ContentValues().apply { put("time", "2026-06-17 07:00:00"); put(SensorType.LATITUDE.name, 48.1351); put(SensorType.LONGITUDE.name, 11.5820); put(SensorType.ALTITUDE.name, 520.0) },
            // Null-Island fix MUST be rejected and NOT corrupt bounds!
            ContentValues().apply { put("time", "2026-06-17 07:00:05"); put(SensorType.LATITUDE.name, 0.0); put(SensorType.LONGITUDE.name, 0.0); put(SensorType.ALTITUDE.name, 535.0) },
            ContentValues().apply { put("time", "2026-06-17 07:00:10"); put(SensorType.LATITUDE.name, 48.1400); put(SensorType.LONGITUDE.name, 11.5900); put(SensorType.ALTITUDE.name, 550.0) },
            ContentValues().apply { put("time", "2026-06-17 07:00:15"); put(SensorType.LATITUDE.name, 48.1352); put(SensorType.LONGITUDE.name, 11.5821); put(SensorType.ALTITUDE.name, 522.0) }
        )
        val incoming = ParsedWorkoutData(
            workoutName = "SHOULD NOT OVERWRITE",
            bSportType = BSportType.BIKE,
            firstTime = "2026-06-17 07:00:00",
            bufferedSamples = incomingSamples
        )

        val result = LegacyImportEngine.persistParsedWorkout(
            context = context,
            baseFileName = "2026-06-17_070000_gps",
            parsedWorkout = incoming,
            source = WorkoutSource.GPX,
            uploadToStrava = false,
            listener = null
        )

        assertEquals(LegacyImportEngine.ImportStatus.MERGED, result.status)
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        val polyline = summariesMgr.getString(workoutId, WorkoutSummaries.MAP_POLYLINE)
        assertFalse("MAP_POLYLINE must be populated after GPS merge", polyline.isNullOrBlank())

        // Bounds exclude Null-Island (0.0, 0.0)
        val minLat = summariesMgr.getDouble(baseName, WorkoutSummaries.BOUND_MIN_LAT)!!
        assertTrue("minLat must exclude Null-Island, was $minLat", minLat > 48.0)

        // Spatial extrema persisted
        assertEquals(48.1351, summariesMgr.getExtremaValue(workoutId, SensorType.LATITUDE, ExtremaType.START)!!, 0.0001)
        assertEquals(11.5820, summariesMgr.getExtremaValue(workoutId, SensorType.LONGITUDE, ExtremaType.START)!!, 0.0001)

        // Cluster assigned while metadata (name, equipment, sport) stayed strictly immutable (Gate 3 finding #2)
        val assignedClusterId = summariesMgr.getLong(workoutId, WorkoutSummaries.CLUSTER_ID) ?: -1L
        assertTrue("Cluster must be assigned after GPS merge", assignedClusterId > 0L)
        assertEquals("Curated Morning Loop", summariesMgr.getString(workoutId, WorkoutSummaries.WORKOUT_NAME))
        assertEquals(42L, summariesMgr.getLong(workoutId, WorkoutSummaries.EQUIPMENT_ID))
        assertEquals(7L, summariesMgr.getLong(workoutId, WorkoutSummaries.SPORT_ID))
        assertEquals(BSportType.BIKE.name, summariesMgr.getString(workoutId, WorkoutSummaries.B_SPORT))

        // KnownLocations recorded start location
        val knownLoc = KnownLocationsDatabaseManager.getInstance(context).getMyLocation(LatLng(48.1351, 11.5820))
        assertNotNull("KnownLocationsRepository.recordWorkoutStart must persist start geofence", knownLoc)
    }

    @Test
    fun ac4_metadataPartialStreamAndExportStatusProtection() = runBlocking {
        val baseName = "2026-06-18_060000"
        val workoutId = seedExistingFinishedWorkout(
            baseFileName = baseName,
            timeStart = "2026-06-18 06:00:00",
            columns = listOf(SensorType.HR),
            rows = listOf(
                ContentValues().apply { put("time", "2026-06-18 06:00:00"); put(SensorType.HR.name, 140) },
                ContentValues().apply { put("time", "2026-06-18 06:00:05") }, // NULL HR dropout MUST stay NULL!
                ContentValues().apply { put("time", "2026-06-18 06:00:10"); put(SensorType.HR.name, 145) }
            ),
            workoutName = "My Curated Title",
            description = "Curated Notes",
            goal = "Threshold",
            equipmentId = 99L,
            sportId = 5L,
            bSport = BSportType.BIKE,
            rpe = 8,
            feel = 4,
            method = "Intervals",
            commute = 1,
            trainer = 1,
            race = 1,
            epic = 1,
            source = WorkoutSource.TRACKED
        )

        // Seed Strava link + ExportStatus rows + cached local derived file + irreplaceable raw sidecar
        StravaUploadDbHelper.getInstance(context).updateAll(baseName, "up1", "strava_777", "Uploaded", null)
        val exportStatusDb = ExportStatusDatabaseManager.getInstance(context)
        fun putStatus(type: ExportType, format: FileFormat, status: ExportStatus) {
            val v = ContentValues().apply {
                put(ExportStatusDatabaseManager.EXPORT_STATUS, status.name)
                put(ExportStatusDatabaseManager.ANSWER, "ok")
            }
            exportStatusDb.updateExportStatus(v, baseName, type, format)
        }
        putStatus(ExportType.FILE, FileFormat.TCX, ExportStatus.FINISHED_SUCCESS)
        putStatus(ExportType.FILE, FileFormat.GPX, ExportStatus.UNWANTED)
        putStatus(ExportType.COMMUNITY, FileFormat.STRAVA, ExportStatus.FINISHED_SUCCESS)
        putStatus(ExportType.FILE, FileFormat.RAW_SENSOR, ExportStatus.FINISHED_SUCCESS)

        val baseDir = BaseExporter.getBaseDirFile(context)
        val derivedTcx = File(baseDir, "${FileFormat.TCX.dirName}/$baseName${FileFormat.TCX.fileEnding}").apply {
            parentFile?.mkdirs(); writeText("<tcx/>")
        }
        val rawSidecar = File(context.filesDir, "raw_sensor/$baseName.polar_raw.csv.gz").apply {
            parentFile?.mkdirs(); writeText("raw-bytes")
        }

        val incoming = ParsedWorkoutData(
            workoutName = "Incoming Overwrite Attempt",
            workoutNotes = "Overwrite Notes",
            goal = "Overwrite Goal",
            equipmentId = 1L,
            bSportType = BSportType.BIKE,
            sessionRpe = 2,
            sessionFeel = 1,
            method = "Easy",
            isCommute = false,
            isTrainer = false,
            isRace = false,
            isEpic = false,
            firstTime = "2026-06-18 06:00:00",
            bufferedSamples = listOf(
                ContentValues().apply { put("time", "2026-06-18 06:00:00"); put(SensorType.HR.name, 160); put(SensorType.POWER.name, 250.0) },
                ContentValues().apply { put("time", "2026-06-18 06:00:05"); put(SensorType.HR.name, 162); put(SensorType.POWER.name, 260.0) },
                ContentValues().apply { put("time", "2026-06-18 06:00:10"); put(SensorType.HR.name, 165); put(SensorType.POWER.name, 270.0) }
            )
        )

        val result = LegacyImportEngine.persistParsedWorkout(context, "dup_fit", incoming, WorkoutSource.FIT, false, null)
        assertEquals(LegacyImportEngine.ImportStatus.MERGED, result.status)

        // Verify partial HR stream (including NULL gap at row 2) stayed untouched while POWER merged
        val samplesDb = WorkoutSamplesDatabaseManager.getInstance(context).database
        val table = WorkoutSamplesDatabaseManager.getTableName(baseName)
        val hrValues = mutableListOf<Int?>()
        val powerValues = mutableListOf<Double?>()
        samplesDb.rawQuery("SELECT ${SensorType.HR.name}, ${SensorType.POWER.name} FROM $table ORDER BY _id ASC", null).use { c ->
            while (c.moveToNext()) {
                hrValues.add(if (c.isNull(0)) null else c.getInt(0))
                powerValues.add(if (c.isNull(1)) null else c.getDouble(1))
            }
        }
        assertEquals(listOf(140, null, 145), hrValues)
        assertEquals(listOf(250.0, 260.0, 270.0), powerValues)

        // Verify ALL user-curated metadata + Strava link remained untouched
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        assertEquals("My Curated Title", summariesMgr.getString(workoutId, WorkoutSummaries.WORKOUT_NAME))
        assertEquals("Curated Notes", summariesMgr.getString(workoutId, WorkoutSummaries.DESCRIPTION))
        assertEquals("Threshold", summariesMgr.getString(workoutId, WorkoutSummaries.GOAL))
        assertEquals(99L, summariesMgr.getLong(workoutId, WorkoutSummaries.EQUIPMENT_ID))
        assertEquals(5L, summariesMgr.getLong(workoutId, WorkoutSummaries.SPORT_ID))
        assertEquals(8, summariesMgr.getInt(baseName, WorkoutSummaries.RPE))
        assertEquals(4, summariesMgr.getInt(baseName, WorkoutSummaries.FEEL))
        assertEquals("Intervals", summariesMgr.getString(workoutId, WorkoutSummaries.METHOD))
        assertEquals(1, summariesMgr.getInt(baseName, WorkoutSummaries.COMMUTE))
        assertEquals(1, summariesMgr.getInt(baseName, WorkoutSummaries.TRAINER))
        assertEquals(1, summariesMgr.getInt(baseName, WorkoutSummaries.RACE))
        assertEquals(1, summariesMgr.getInt(baseName, WorkoutSummaries.EPIC))
        assertEquals(WorkoutSource.TRACKED.name, summariesMgr.getString(workoutId, WorkoutSummaries.SOURCE))
        assertEquals("strava_777", StravaUploadDbHelper.getInstance(context).getActivityId(baseName))

        // Verify Gate 3 finding #4: surgical local FILE invalidation only
        assertFalse("Stale derived local TCX file must be deleted", derivedTcx.exists())
        assertTrue("Irreplaceable raw sensor sidecar MUST be preserved (REQ-EXP-048)", rawSidecar.exists())
        val rowsByKey = exportStatusDb.getExportRows(baseName).associateBy { it.type to it.format }
        assertEquals(ExportStatus.WAITING, rowsByKey[ExportType.FILE to FileFormat.TCX]?.status)
        assertEquals(ExportStatus.UNWANTED, rowsByKey[ExportType.FILE to FileFormat.GPX]?.status)
        assertEquals(ExportStatus.FINISHED_SUCCESS, rowsByKey[ExportType.COMMUNITY to FileFormat.STRAVA]?.status)
        assertEquals(ExportStatus.FINISHED_SUCCESS, rowsByKey[ExportType.FILE to FileFormat.RAW_SENSOR]?.status)
    }

    @Test
    fun ac5_zeroWriteNoOp_liveTrackingIsolation_andCrossDbCompensatoryRollback() = runBlocking {
        // (a) No missing streams -> zero writes, DUPLICATE_SKIPPED
        val base1 = "2026-06-19_080000"
        seedExistingFinishedWorkout(
            baseFileName = base1,
            timeStart = "2026-06-19 08:00:00",
            columns = listOf(SensorType.HR, SensorType.POWER),
            rows = listOf(ContentValues().apply { put("time", "2026-06-19 08:00:00"); put(SensorType.HR.name, 140); put(SensorType.POWER.name, 200.0) })
        )
        val noNewStreams = ParsedWorkoutData(
            bSportType = BSportType.BIKE,
            firstTime = "2026-06-19 08:00:00",
            bufferedSamples = listOf(ContentValues().apply { put("time", "2026-06-19 08:00:00"); put(SensorType.HR.name, 150); put(SensorType.POWER.name, 300.0) })
        )
        assertEquals(
            LegacyImportEngine.ImportStatus.DUPLICATE_SKIPPED,
            LegacyImportEngine.persistParsedWorkout(context, "dup1", noNewStreams, WorkoutSource.FIT, false, null).status
        )

        // (b) Missing CADENCE but timestamps shifted by +10 s (> ±2 s) -> zero writes, no CADENCE column added
        val noOverlap = ParsedWorkoutData(
            bSportType = BSportType.BIKE,
            firstTime = "2026-06-19 08:00:10",
            bufferedSamples = listOf(ContentValues().apply { put("time", "2026-06-19 08:00:10"); put(SensorType.CADENCE.name, 90.0) })
        )
        assertEquals(
            LegacyImportEngine.ImportStatus.DUPLICATE_SKIPPED,
            LegacyImportEngine.persistParsedWorkout(context, "dup2", noOverlap, WorkoutSource.FIT, false, null).status
        )
        val samplesDb = WorkoutSamplesDatabaseManager.getInstance(context).database
        assertFalse(
            "No-op must not alter table schema",
            SqliteSchemaUtils.hasColumn(samplesDb, WorkoutSamplesDatabaseManager.getTableName(base1), SensorType.CADENCE.name)
        )

        // (c) Unfinished live TrackerService session (FINISHED = 0) -> DUPLICATE_SKIPPED, never mutated (REQ-STB-020.4)
        val liveBase = "2026-06-19_120000"
        seedExistingFinishedWorkout(
            baseFileName = liveBase,
            timeStart = "2026-06-19 12:00:00",
            columns = listOf(SensorType.HR),
            rows = listOf(ContentValues().apply { put("time", "2026-06-19 12:00:00"); put(SensorType.HR.name, 130) }),
            finished = 0
        )
        val incomingOverLive = ParsedWorkoutData(
            bSportType = BSportType.BIKE,
            firstTime = "2026-06-19 12:00:00",
            bufferedSamples = listOf(ContentValues().apply { put("time", "2026-06-19 12:00:00"); put(SensorType.POWER.name, 250.0) })
        )
        assertEquals(
            LegacyImportEngine.ImportStatus.DUPLICATE_SKIPPED,
            LegacyImportEngine.persistParsedWorkout(context, liveBase, incomingOverLive, WorkoutSource.FIT, false, null).status
        )
        assertFalse(
            "Unfinished live workout table must never be mutated",
            SqliteSchemaUtils.hasColumn(samplesDb, WorkoutSamplesDatabaseManager.getTableName(liveBase), SensorType.POWER.name)
        )

        // (d) Cross-DB compensatory rollback: if WorkoutRr.db insertion throws, newly written CADENCE rolls back to NULL
        val rollbackTarget = WorkoutSensorMergeRepository.getInstance(context).findMatchingWorkout(base1, "2026-06-19 08:00:00", BSportType.BIKE)!!
        val failingRrRepo = mockk<WorkoutRrRepository>()
        every { failingRrRepo.hasIntervalsForWorkoutBlocking(any()) } returns false
        every { failingRrRepo.insertIntervalsBlocking(any()) } throws RuntimeException("Simulated WorkoutRr.db failure")

        val incomingWithFailingRr = ParsedWorkoutData(
            bSportType = BSportType.BIKE,
            firstTime = "2026-06-19 08:00:00",
            bufferedSamples = listOf(ContentValues().apply { put("time", "2026-06-19 08:00:00"); put(SensorType.CADENCE.name, 95.0) }),
            parsedRrBeats = listOf(FitRrBeat(800.0, 1_781_856_000_000L))
        )
        var threw = false
        try {
            WorkoutSensorMergeEngine.mergeIntoExistingWorkout(
                context = context,
                target = rollbackTarget,
                parsedWorkout = incomingWithFailingRr,
                rrRepo = failingRrRepo
            )
        } catch (_: RuntimeException) {
            threw = true
        }
        assertTrue("Merge must propagate RR write failure after rolling back samples", threw)

        val nonNullCadence = samplesDb.rawQuery(
            "SELECT COUNT(*) FROM ${WorkoutSamplesDatabaseManager.getTableName(base1)} WHERE ${SensorType.CADENCE.name} IS NOT NULL",
            null
        ).use { it.moveToFirst(); it.getInt(0) }
        assertEquals("Compensatory rollback must reset newly written column back to NULL", 0, nonNullCadence)
    }

    @Test
    fun bounce1_shortRrSeriesUnder32Beats_persistsRrWithoutPhantomHrvDfaA1() = runBlocking {
        // Stage 6 Bounce 1/5 Finding 2 (REQ-TRK-084.4 / Rule 52):
        // Merging < 32 RR beats must persist RR_INTERVAL and NOT insert phantom HRV_DFA_A1 into AccumulatedSensors.
        val baseName = "2026-06-20_080000"
        val startMs = 1_781_942_400_000L // 2026-06-20 08:00:00 UTC
        val rows = (0 until 15).map { i ->
            ContentValues().apply {
                put("time", String.format(java.util.Locale.US, "2026-06-20 08:00:%02d", i))
                put(SensorType.HR.name, 135)
            }
        }
        val workoutId = seedExistingFinishedWorkout(
            baseFileName = baseName,
            timeStart = "2026-06-20 08:00:00",
            columns = listOf(SensorType.HR),
            rows = rows
        )

        // 20 beats (>= 10 for recomputer rMSSD, strictly < 32 MIN_DFA_BEATS so DFA alpha1 is not computed)
        val shortBeats = (0 until 20).map { idx ->
            FitRrBeat(rrMs = 760.0 + (idx % 3) * 10.0, anchorTimestampMs = startMs + idx * 760L)
        }
        val incoming = ParsedWorkoutData(
            bSportType = BSportType.BIKE,
            firstTime = "2026-06-20 08:00:00",
            parsedRrBeats = shortBeats
        )

        val result = LegacyImportEngine.persistParsedWorkout(
            context = context,
            baseFileName = "short_rr_dup",
            parsedWorkout = incoming,
            source = WorkoutSource.FIT,
            uploadToStrava = false,
            listener = null
        )

        assertEquals(LegacyImportEngine.ImportStatus.MERGED, result.status)
        val accumulated = WorkoutSummariesDatabaseManager.getInstance(context).getAccumulatedSensorTypes(workoutId)
        assertTrue("RR_INTERVAL must be recorded when RR beats were persisted", SensorType.RR_INTERVAL in accumulated)
        assertFalse("Phantom HRV_DFA_A1 must NOT be inserted when < 32 RR beats were merged", SensorType.HRV_DFA_A1 in accumulated)
    }

    @Test
    fun bounce1_gpsOnlyMergeOntoZeroDistanceWorkout_derivesGeodesicDistanceAndMatchesCluster() = runBlocking {
        // Stage 6 Bounce 1/5 Finding 3: GPS-only merge (no DISTANCE_m column) onto a 0 m workout must derive
        // geodesic cumulative distance so DISTANCE_TOTAL_m, SPEED_AVERAGE_mps, DISTANCE_STREAM, and cluster matching succeed.
        val trackPoints = listOf(
            LatLng(48.1351, 11.5820),
            LatLng(48.1400, 11.5900),
            LatLng(48.1450, 11.5980),
            LatLng(48.1352, 11.5821)
        )
        val expectedGeodesicDist = WorkoutSensorMergeRepository.computeCumulativeDistanceMeters(trackPoints)
        assertTrue("Expected non-zero geodesic track distance (> 2000 m), got $expectedGeodesicDist", expectedGeodesicDist > 2_000.0)

        // Pre-seed a matching route cluster with the true track distance so suggestCluster must match it
        val clusterEngine = WorkoutClusterEngine.getInstance(context)
        val apex = clusterEngine.findApexFromPoints(trackPoints.first(), trackPoints, trackPoints.last())
        val existingClusterId = clusterEngine.learnFromWorkout(
            start = trackPoints.first(),
            end = trackPoints.last(),
            apex = apex,
            distance = expectedGeodesicDist,
            userSpecifiedName = "Munich Loop",
            userSportId = 5L,
            clusterIdOverride = -1L
        )
        assertTrue(existingClusterId > 0L)

        // Existing workout has 0.0 m distance, activeTimeS = 600, HR only, no GPS and no cluster
        val baseName = "2026-06-21_070000"
        val workoutId = seedExistingFinishedWorkout(
            baseFileName = baseName,
            timeStart = "2026-06-21 07:00:00",
            columns = listOf(SensorType.HR),
            rows = listOf(
                ContentValues().apply { put("time", "2026-06-21 07:00:00"); put(SensorType.HR.name, 132) },
                ContentValues().apply { put("time", "2026-06-21 07:03:00"); put(SensorType.HR.name, 140) },
                ContentValues().apply { put("time", "2026-06-21 07:06:00"); put(SensorType.HR.name, 145) },
                ContentValues().apply { put("time", "2026-06-21 07:10:00"); put(SensorType.HR.name, 138) }
            ),
            workoutName = "Curated Indoor-to-Outdoor Loop",
            sportId = 5L,
            bSport = BSportType.BIKE,
            gcData = "T---H------"
        )
        // Set TIME_ACTIVE_s = 600 and verify DISTANCE_TOTAL_m starts at 0.0
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        summariesMgr.database.update(
            WorkoutSummaries.TABLE,
            ContentValues().apply {
                put(WorkoutSummaries.DISTANCE_TOTAL_m, 0.0)
                put(WorkoutSummaries.TIME_ACTIVE_s, 600)
                put(WorkoutSummaries.SPEED_AVERAGE_mps, 0.0)
            },
            "${WorkoutSummaries.C_ID} = ?",
            arrayOf(workoutId.toString())
        )

        // Incoming GPS-only file (no DISTANCE_m!)
        val incomingGpsOnly = ParsedWorkoutData(
            bSportType = BSportType.BIKE,
            firstTime = "2026-06-21 07:00:00",
            bufferedSamples = listOf(
                ContentValues().apply { put("time", "2026-06-21 07:00:00"); put(SensorType.LATITUDE.name, 48.1351); put(SensorType.LONGITUDE.name, 11.5820) },
                ContentValues().apply { put("time", "2026-06-21 07:03:00"); put(SensorType.LATITUDE.name, 48.1400); put(SensorType.LONGITUDE.name, 11.5900) },
                ContentValues().apply { put("time", "2026-06-21 07:06:00"); put(SensorType.LATITUDE.name, 48.1450); put(SensorType.LONGITUDE.name, 11.5980) },
                ContentValues().apply { put("time", "2026-06-21 07:10:00"); put(SensorType.LATITUDE.name, 48.1352); put(SensorType.LONGITUDE.name, 11.5821) }
            )
        )

        val result = LegacyImportEngine.persistParsedWorkout(
            context = context,
            baseFileName = "gps_only_dup",
            parsedWorkout = incomingGpsOnly,
            source = WorkoutSource.GPX,
            uploadToStrava = false,
            listener = null
        )

        assertEquals(LegacyImportEngine.ImportStatus.MERGED, result.status)
        val updatedDist = summariesMgr.getDouble(baseName, WorkoutSummaries.DISTANCE_TOTAL_m) ?: 0.0
        assertEquals(expectedGeodesicDist, updatedDist, 5.0)
        val updatedSpeed = summariesMgr.getDouble(baseName, WorkoutSummaries.SPEED_AVERAGE_mps) ?: 0.0
        assertEquals(expectedGeodesicDist / 600.0, updatedSpeed, 0.05)
        val distStream = summariesMgr.getString(workoutId, WorkoutSummaries.DISTANCE_STREAM)
        assertFalse("DISTANCE_STREAM must be populated from derived geodesic distances", distStream.isNullOrBlank())

        val assignedClusterId = summariesMgr.getLong(workoutId, WorkoutSummaries.CLUSTER_ID) ?: -1L
        assertEquals(
            "GPS-only merge must match the pre-existing non-zero-distance cluster instead of creating a 0 m cluster",
            existingClusterId,
            assignedClusterId
        )
        assertEquals("Curated Indoor-to-Outdoor Loop", summariesMgr.getString(workoutId, WorkoutSummaries.WORKOUT_NAME))
    }
}
