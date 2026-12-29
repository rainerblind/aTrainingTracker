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

package com.atrainingtracker.trainingtracker.repositories

import android.app.Application
import android.content.ContentValues
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.climbs.LiveClimbsRepository
import com.atrainingtracker.trainingtracker.database.AthleteMetricsDatabaseManager
import com.atrainingtracker.trainingtracker.database.ClimbsDatabaseManager
import com.atrainingtracker.trainingtracker.database.ElevationCacheDatabaseManager
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.database.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrDatabaseManager
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrInterval
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrRepository
import com.atrainingtracker.trainingtracker.exporter.ExportInfo
import com.atrainingtracker.trainingtracker.exporter.ExportStatus
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.exporter.db.ExportStatusDatabaseManager
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.crop.CropStorageException
import com.google.android.gms.maps.model.LatLng
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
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
import org.robolectric.shadows.ShadowStatFs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * End-to-end Robolectric SQLite verification for [WorkoutCropExtremaRecomputer] and
 * `WorkoutRepository.cropWorkout(..., triggerExport = false)` (`REQ-WKO-041.3`, `TST-WKO-041.3`, `ATT-9837`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WorkoutCropExtremaRecomputerTest {

    private lateinit var app: Application
    private lateinit var summariesDb: WorkoutSummariesDatabaseManager
    private lateinit var samplesDb: WorkoutSamplesDatabaseManager
    private lateinit var lapsDb: LapsDatabaseManager
    private lateinit var rrDb: WorkoutRrDatabaseManager
    private lateinit var exportStatusDb: ExportStatusDatabaseManager
    private lateinit var workoutRepo: WorkoutRepository

    private val utcFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }

    private fun setTrainingAppStaticField(fieldName: String, value: Any?) {
        val field = TrainingApplication::class.java.getDeclaredField(fieldName)
        field.isAccessible = true
        field.set(null, value)
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        setTrainingAppStaticField("cAppContext", app)
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        setTrainingAppStaticField("cSharedPreferences", prefs)
        // Mark one-time historical climb backfills complete so WorkoutRepository.init does not
        // spawn background Dispatchers.IO SQLite queries concurrently with test seeding/teardown.
        prefs.edit()
            .putBoolean(WorkoutRepository.PREF_CLIMBS_WORKOUT_BACKFILL_V1, true)
            .putBoolean(WorkoutRepository.PREF_CLIMBS_WORKOUT_CLEANUP_V2, true)
            .putBoolean(WorkoutRepository.PREF_CLIMBS_WORKOUT_DEDUPLICATION_V3, true)
            .commit()
        ShadowStatFs.reset()
        ShadowStatFs.registerStats(app.filesDir.path, 200_000, 200_000, 200_000)
        resetSingletons()
        // Stub fire-and-forget post-crop cluster refresh so background Dispatchers.IO cluster
        // recalculations cannot outlive tearDown() and race on closed SQLiteDatabase handles.
        WorkoutClusterRepository.resetForTesting(mockk(relaxed = true))

        summariesDb = WorkoutSummariesDatabaseManager.getInstance(app)
        samplesDb = WorkoutSamplesDatabaseManager.getInstance(app)
        lapsDb = LapsDatabaseManager.getInstance(app)
        rrDb = WorkoutRrDatabaseManager.getInstance(app)
        exportStatusDb = ExportStatusDatabaseManager.getInstance(app)
        workoutRepo = WorkoutRepository.getInstance(app)
    }

    @After
    fun tearDown() {
        resetSingletons()
        ShadowStatFs.reset()
        setTrainingAppStaticField("cSharedPreferences", null)
        setTrainingAppStaticField("cAppContext", null)
    }

    private fun resetSingletons() {
        WorkoutRepository.resetForTesting(null)
        WorkoutClusterRepository.resetForTesting(null)
        WorkoutClusterEngine.resetForTesting(null)
        WorkoutClusterDatabaseManager.resetForTesting(null)
        WorkoutPauseRepository.setInstanceForTesting(null)
        LiveClimbsRepository.resetForTesting(null)
        ClimbsDatabaseManager.resetForTesting(null)
        ElevationCacheDatabaseManager.resetForTesting(null)
        BANALServiceRepository.resetForTesting(null)
        KnownLocationsRepository.resetForTesting(null)
        RoutesRepository.resetForTesting(null)
        SportTypeDatabaseManager.resetForTesting(null)
        AthleteMetricsDatabaseManager.resetForTesting(null)
        SettingsDataStore.setInstanceForTesting(null)
        TuningPreferencesDataStore.setInstanceForTesting(null)
        WorkoutRrRepository.resetForTesting(null)
        WorkoutRrDatabaseManager.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        LapsDatabaseManager.resetForTesting(null)
        ExportStatusDatabaseManager.resetForTesting(null)
    }

    private data class SeededWorkout(
        val workoutId: Long,
        val baseFileName: String,
        val startEpochMs: Long
    )

    private fun seedCyclingPlusCarTailWorkout(baseFileName: String): SeededWorkout {
        val startEpochMs = 1_763_661_600_000L // 2025-11-20 18:00:00 UTC
        val summaryValues = ContentValues().apply {
            put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
            put(WorkoutSummaries.WORKOUT_NAME, "Evening Ride")
            put(WorkoutSummaries.TIME_START, utcFormat.format(Date(startEpochMs)))
            put(WorkoutSummaries.B_SPORT, BSportType.BIKE.name)
            put(WorkoutSummaries.SPORT_ID, 2L)
            put(WorkoutSummaries.TIME_TOTAL_s, 180)
            put(WorkoutSummaries.TIME_ACTIVE_s, 180)
            put(WorkoutSummaries.DISTANCE_TOTAL_m, 2460.0)
            put(WorkoutSummaries.CALORIES, 250)
            put(WorkoutSummaries.LAPS, 3)
            put(WorkoutSummaries.FINISHED, 1)
        }
        val workoutId = summariesDb.database.insert(WorkoutSummaries.TABLE, null, summaryValues)
        assertTrue("Inserted workoutId must be > 0", workoutId > 0L)

        // Seed contaminated car-tail MAX speed (25 m/s = 90 km/h) in ExtremumValues
        fun insertExtremum(sensor: SensorType, type: ExtremaType, value: Double) {
            summariesDb.database.insert(
                WorkoutSummaries.TABLE_EXTREMA_VALUES,
                null,
                ContentValues().apply {
                    put(WorkoutSummaries.WORKOUT_ID, workoutId)
                    put(WorkoutSummaries.SENSOR_TYPE, sensor.name)
                    put(WorkoutSummaries.EXTREMA_TYPE, type.name)
                    put(WorkoutSummaries.VALUE, value)
                }
            )
        }
        insertExtremum(SensorType.SPEED_mps, ExtremaType.MAX, 25.0)
        insertExtremum(SensorType.HR, ExtremaType.MAX, 160.0)
        insertExtremum(SensorType.POWER, ExtremaType.MAX, 260.0)
        // Seed radar, W'bal, pedal dynamics, and non-sample-column (LIVE_HR_DRIFT) extrema (Bounce 1 Finding 1 & 2)
        insertExtremum(SensorType.RADAR_VEHICLE_COUNT, ExtremaType.MAX, 25.0)
        insertExtremum(SensorType.RADAR_LARGE_VEHICLE_COUNT, ExtremaType.MAX, 6.0)
        insertExtremum(SensorType.RADAR_APPROACH_SPEED_mps, ExtremaType.MAX, 30.0)
        insertExtremum(SensorType.RADAR_PASSING_DISTANCE_m, ExtremaType.MIN, 0.6)
        insertExtremum(SensorType.W_PRIME_BAL, ExtremaType.MIN, 12_000.0)
        insertExtremum(SensorType.W_PRIME_BAL, ExtremaType.END, 19_000.0)
        insertExtremum(SensorType.PEDAL_POWER_BALANCE, ExtremaType.AVG, 50.0)
        insertExtremum(SensorType.LIVE_HR_DRIFT, ExtremaType.END, 4.2)

        // Create samples table with telemetry columns (incl. radar, W'bal, pedal balance)
        val sensorTypes = listOf(
            SensorType.TIME_TOTAL,
            SensorType.TIME_ACTIVE,
            SensorType.DISTANCE_m,
            SensorType.LATITUDE,
            SensorType.LONGITUDE,
            SensorType.ALTITUDE,
            SensorType.SPEED_mps,
            SensorType.HR,
            SensorType.POWER,
            SensorType.CADENCE,
            SensorType.CALORIES,
            SensorType.LAP_NR,
            SensorType.RADAR_VEHICLE_COUNT,
            SensorType.RADAR_LARGE_VEHICLE_COUNT,
            SensorType.RADAR_APPROACH_SPEED_mps,
            SensorType.RADAR_PASSING_DISTANCE_m,
            SensorType.W_PRIME_BAL,
            SensorType.PEDAL_POWER_BALANCE
        )
        samplesDb.createNewTable(baseFileName, sensorTypes)
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)

        val db = samplesDb.database
        db.beginTransaction()
        try {
            var dist = 0.0
            for (sec in 0 until 180) {
                val isCarTail = sec >= 120
                val lapNr = when {
                    sec < 60 -> 1L
                    sec < 120 -> 2L
                    else -> 3L
                }
                val speed = if (isCarTail) 25.0 else 8.0
                if (sec > 0) dist += speed
                val hr = if (isCarTail) 95.0 else 150.0
                val power = if (isCarTail) 0.0 else 220.0
                val cadence = if (isCarTail) 0.0 else 85.0
                val calories = if (isCarTail) 200L + (sec - 120) else (sec * 200L) / 119L
                val radarCount = if (isCarTail) 12.0 + ((sec - 119) * 13.0) / 60.0 else (sec * 12.0) / 119.0
                val radarLarge = if (isCarTail) 6.0 else if (sec == 0) 0.0 else 2.0
                val radarApproach = if (isCarTail) 30.0 else 14.0
                val radarDist = if (isCarTail) 0.6 else 1.8
                val wPrimeBal = when {
                    isCarTail -> 19_000.0
                    sec == 60 -> 12_000.0
                    else -> 14_500.0
                }
                val pedalBalance = if (isCarTail) 0.0 else 51.0

                val cv = ContentValues().apply {
                    put(WorkoutSamplesDbHelper.TIME, utcFormat.format(Date(startEpochMs + sec * 1000L)))
                    put(SensorType.TIME_TOTAL.name, sec)
                    put(SensorType.TIME_ACTIVE.name, sec)
                    put(SensorType.DISTANCE_m.name, dist)
                    put(SensorType.LATITUDE.name, 48.1000 + sec * 0.0001)
                    put(SensorType.LONGITUDE.name, 11.5000 + sec * 0.0001)
                    put(SensorType.ALTITUDE.name, 520.0)
                    put(SensorType.SPEED_mps.name, speed)
                    put(SensorType.HR.name, hr)
                    put(SensorType.POWER.name, power)
                    put(SensorType.CADENCE.name, cadence)
                    put(SensorType.CALORIES.name, calories)
                    put(SensorType.LAP_NR.name, lapNr)
                    put(SensorType.RADAR_VEHICLE_COUNT.name, radarCount)
                    put(SensorType.RADAR_LARGE_VEHICLE_COUNT.name, radarLarge)
                    put(SensorType.RADAR_APPROACH_SPEED_mps.name, radarApproach)
                    put(SensorType.RADAR_PASSING_DISTANCE_m.name, radarDist)
                    put(SensorType.W_PRIME_BAL.name, wPrimeBal)
                    put(SensorType.PEDAL_POWER_BALANCE.name, pedalBalance)
                }
                db.insert(tableName, null, cv)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        // Seed 3 laps (Lap 1: 0..59, Lap 2: 60..119, Lap 3: 120..179 car tail)
        lapsDb.saveLap(workoutId, 1L, utcFormat.format(Date(startEpochMs)), 59, 472.0, 8.0)
        lapsDb.saveLap(workoutId, 2L, utcFormat.format(Date(startEpochMs + 60_000L)), 59, 472.0, 8.0)
        lapsDb.saveLap(workoutId, 3L, utcFormat.format(Date(startEpochMs + 120_000L)), 59, 1475.0, 25.0)

        // Seed RR beats spanning workout + car tail
        rrDb.insertIntervals(
            listOf(
                WorkoutRrInterval(workoutId = workoutId, beatIndex = 0, beatTimestampMs = startEpochMs + 10_000L, rrMs = 400f),
                WorkoutRrInterval(workoutId = workoutId, beatIndex = 1, beatTimestampMs = startEpochMs + 119_000L, rrMs = 410f),
                WorkoutRrInterval(workoutId = workoutId, beatIndex = 2, beatTimestampMs = startEpochMs + 130_000L, rrMs = 630f),
                WorkoutRrInterval(workoutId = workoutId, beatIndex = 3, beatTimestampMs = startEpochMs + 170_000L, rrMs = 640f)
            )
        )

        // Seed ExportStatus row as TRACKING (must NOT be clobbered when triggerExport == false)
        exportStatusDb.addExportStatus(
            ContentValues().apply {
                put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
                put(ExportStatusDatabaseManager.FORMAT, FileFormat.FIT.name)
                put(ExportStatusDatabaseManager.TYPE, ExportType.FILE.name)
                put(ExportStatusDatabaseManager.EXPORT_STATUS, ExportStatus.TRACKING.name)
            }
        )

        return SeededWorkout(workoutId, baseFileName, startEpochMs)
    }

    private fun readExtremum(workoutId: Long, sensor: SensorType, type: ExtremaType): Pair<Double?, Int?> {
        summariesDb.database.query(
            WorkoutSummaries.TABLE_EXTREMA_VALUES,
            arrayOf(WorkoutSummaries.VALUE, WorkoutSummaries.COUNT),
            "${WorkoutSummaries.WORKOUT_ID}=? AND ${WorkoutSummaries.SENSOR_TYPE}=? AND ${WorkoutSummaries.EXTREMA_TYPE}=?",
            arrayOf(workoutId.toString(), sensor.name, type.name),
            null,
            null,
            null
        ).use { c ->
            if (!c.moveToFirst()) return null to null
            val v = if (c.isNull(0)) null else c.getDouble(0)
            val cnt = if (c.isNull(1)) null else c.getInt(1)
            return v to cnt
        }
    }

    @Test
    @Tst("TST-WKO-041.3")
    fun testCropWorkoutTailTrim_recomputesAllExtremaCaloriesLapsRrAndSkipsExport_tstWko041_3() = runBlocking {
        val seeded = seedCyclingPlusCarTailWorkout("2025_11_20_180000_tail")

        val result = workoutRepo.cropWorkout(
            workoutId = seeded.workoutId,
            startIndex = 0,
            endIndex = 119,
            triggerExport = false
        )
        assertTrue("Tail trim cropWorkout must succeed: ${result.exceptionOrNull()}", result.isSuccess)

        // 1. Retained samples == 120 and Lap 1 + Lap 2 remain distinct (lapOffset == 0, NOT merged!)
        val tableName = WorkoutSamplesDatabaseManager.getTableName(seeded.baseFileName)
        val distinctSampleLaps = mutableSetOf<Long>()
        var rowCount = 0
        samplesDb.database.rawQuery("SELECT ${SensorType.LAP_NR.name} FROM $tableName", null).use { c ->
            while (c.moveToNext()) {
                rowCount++
                distinctSampleLaps.add(c.getLong(0))
            }
        }
        assertEquals(120, rowCount)
        assertEquals(setOf(1L, 2L), distinctSampleLaps)

        // 2. Laps.db matches (Lap 1 and Lap 2 retained; Lap 3 car tail removed)
        val laps = lapsDb.getLaps(seeded.workoutId)
        assertEquals(2, laps.size)
        assertEquals(listOf(1L, 2L), laps.map { it.lapNr })

        // 3. WorkoutSummaries updated: CALORIES=200 (not 250), LAPS=2, TIME_TOTAL_s=119
        summariesDb.database.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.TIME_TOTAL_s, WorkoutSummaries.CALORIES, WorkoutSummaries.LAPS),
            "${WorkoutSummaries.C_ID}=?",
            arrayOf(seeded.workoutId.toString()),
            null, null, null
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(119, c.getInt(0))
            assertEquals(200, c.getInt(1))
            assertEquals(2, c.getInt(2))
        }

        // 4. ExtremumValues recomputed: SPEED_mps MAX drops from 25 m/s (90 km/h) back to 8.0 m/s!
        val (maxSpeed, _) = readExtremum(seeded.workoutId, SensorType.SPEED_mps, ExtremaType.MAX)
        assertNotNull(maxSpeed)
        assertEquals(8.0, maxSpeed!!, 1e-3)

        val (avgHr, hrCount) = readExtremum(seeded.workoutId, SensorType.HR, ExtremaType.AVG)
        assertEquals(150.0, avgHr!!, 1e-3)
        assertEquals(120, hrCount)

        val (avgPower, powerCount) = readExtremum(seeded.workoutId, SensorType.POWER, ExtremaType.AVG)
        assertEquals(220.0, avgPower!!, 1e-3)
        assertEquals(120, powerCount)

        val (npVal, _) = readExtremum(seeded.workoutId, SensorType.NORMALIZED_POWER, ExtremaType.AVG)
        assertNotNull("Normalized power must be recomputed from retained cycling stream", npVal)
        assertTrue("NP should reflect 220W cycling stream", npVal!! >= 200.0)

        val (peak5s, _) = readExtremum(seeded.workoutId, SensorType.POWER_PEAK_5S, ExtremaType.MAX)
        assertNotNull("5s MMP PR must be recomputed", peak5s)
        assertEquals(220.0, peak5s!!, 1.0)

        // 4b. Radar, W'bal, pedal dynamics recomputed from retained ride window; non-sample extrema preserved!
        val (radarVehicles, _) = readExtremum(seeded.workoutId, SensorType.RADAR_VEHICLE_COUNT, ExtremaType.MAX)
        assertEquals("Radar vehicle count must reflect retained ride (12), not car tail (25)", 12.0, radarVehicles!!, 1e-3)

        val (radarLarge, _) = readExtremum(seeded.workoutId, SensorType.RADAR_LARGE_VEHICLE_COUNT, ExtremaType.MAX)
        assertEquals(2.0, radarLarge!!, 1e-3)

        val (radarApproach, _) = readExtremum(seeded.workoutId, SensorType.RADAR_APPROACH_SPEED_mps, ExtremaType.MAX)
        assertEquals(14.0, radarApproach!!, 1e-3)

        val (radarMinDist, _) = readExtremum(seeded.workoutId, SensorType.RADAR_PASSING_DISTANCE_m, ExtremaType.MIN)
        assertEquals("Radar min passing distance must reflect ride (1.8m), not car tail (0.6m)", 1.8, radarMinDist!!, 1e-3)

        val (wPrimeMin, _) = readExtremum(seeded.workoutId, SensorType.W_PRIME_BAL, ExtremaType.MIN)
        val (wPrimeEnd, _) = readExtremum(seeded.workoutId, SensorType.W_PRIME_BAL, ExtremaType.END)
        assertEquals(12_000.0, wPrimeMin!!, 1e-3)
        assertEquals("W'bal END must reflect retained end (14500J), not car tail (19000J)", 14_500.0, wPrimeEnd!!, 1e-3)

        val (pedalBalanceAvg, pedalCount) = readExtremum(seeded.workoutId, SensorType.PEDAL_POWER_BALANCE, ExtremaType.AVG)
        assertEquals(51.0, pedalBalanceAvg!!, 1e-3)
        assertEquals(120, pedalCount)

        val (liveHrDrift, _) = readExtremum(seeded.workoutId, SensorType.LIVE_HR_DRIFT, ExtremaType.END)
        assertEquals("Non-sample-column persisted extrema must never be wiped", 4.2, liveHrDrift!!, 1e-3)

        // 5. WorkoutRr.db pruned strictly past retained end timestamp (startEpochMs + 119_000L)
        val remainingRr = rrDb.getIntervalsForWorkout(seeded.workoutId)
        assertEquals(2, remainingRr.size)
        assertTrue(remainingRr.all { it.beatTimestampMs <= seeded.startEpochMs + 119_000L })

        // 6. triggerExport == false preserved ExportStatus.TRACKING (did NOT invalidate before ExportManager.workoutFinished)
        val exportStatus = exportStatusDb.getExportStatus(
            ExportInfo(seeded.baseFileName, FileFormat.FIT, ExportType.FILE)
        )
        assertEquals(ExportStatus.TRACKING, exportStatus)
    }

    @Test
    @Tst("TST-WKO-041.3")
    fun testCropWorkoutHeadTrim_lapOffsetReindexesWithoutMergingLaps_tstWko041_3() = runBlocking {
        val seeded = seedCyclingPlusCarTailWorkout("2025_11_20_180000_head")

        // Crop off Lap 1 (0..59), retaining Lap 2 (60..119) + Lap 3 (120..179)
        // startSample.lapNr == 2 -> lapOffset = 2 - 1 = 1 -> Lap 2 becomes 1, Lap 3 becomes 2!
        val result = workoutRepo.cropWorkout(
            workoutId = seeded.workoutId,
            startIndex = 60,
            endIndex = 179,
            triggerExport = false
        )
        assertTrue("Head crop must succeed: ${result.exceptionOrNull()}", result.isSuccess)

        val tableName = WorkoutSamplesDatabaseManager.getTableName(seeded.baseFileName)
        val distinctSampleLaps = mutableSetOf<Long>()
        samplesDb.database.rawQuery("SELECT ${SensorType.LAP_NR.name} FROM $tableName", null).use { c ->
            while (c.moveToNext()) distinctSampleLaps.add(c.getLong(0))
        }
        assertEquals(setOf(1L, 2L), distinctSampleLaps)
        assertEquals(listOf(1L, 2L), lapsDb.getLaps(seeded.workoutId).map { it.lapNr })
    }

    @Test
    @Tst("TST-WKO-041.3")
    fun testCropWorkout_insufficientStorageReturnsCropStorageExceptionAndPreservesDb_tstWko041_3() = runBlocking {
        val seeded = seedCyclingPlusCarTailWorkout("2025_11_20_180000_lowdisk")
        ShadowStatFs.registerStats(app.filesDir.path, 1, 1, 1)

        val result = workoutRepo.cropWorkout(
            workoutId = seeded.workoutId,
            startIndex = 0,
            endIndex = 119,
            triggerExport = false
        )
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is CropStorageException)

        // All 180 rows, 3 laps, 4 RR intervals, and ExportStatus remain untouched
        val tableName = WorkoutSamplesDatabaseManager.getTableName(seeded.baseFileName)
        var rowCount = 0
        samplesDb.database.rawQuery("SELECT COUNT(*) FROM $tableName", null).use { c ->
            if (c.moveToFirst()) rowCount = c.getInt(0)
        }
        assertEquals(180, rowCount)
        assertEquals(3, lapsDb.getLaps(seeded.workoutId).size)
        assertEquals(4, rrDb.getIntervalsForWorkout(seeded.workoutId).size)
        assertFalse(result.isSuccess)
    }

    @Test
    @Tst("TST-WKO-041.3")
    fun testCropWorkoutTailTrim_deletesExtremaForSensorsWithZeroRetainedSamples_tstWko041_3() = runBlocking {
        val seeded = seedCyclingPlusCarTailWorkout("2025_11_20_180000_tailonly")
        val tableName = WorkoutSamplesDatabaseManager.getTableName(seeded.baseFileName)
        // Simulate sensors active ONLY during the car-drive tail (rows > 120):
        // RADAR_PASSING_DISTANCE_m = NULL and CADENCE = 0.0 (positive-only) across the entire retained ride (1..120).
        samplesDb.database.execSQL(
            "UPDATE $tableName SET ${SensorType.RADAR_PASSING_DISTANCE_m.name} = NULL, " +
                "${SensorType.CADENCE.name} = 0.0 WHERE _id <= 120"
        )
        summariesDb.updateExtremaValue(seeded.workoutId, SensorType.CADENCE, ExtremaType.MAX, 92.0, null)

        val result = workoutRepo.cropWorkout(seeded.workoutId, startIndex = 0, endIndex = 119, triggerExport = false)
        assertTrue("Crop must succeed: ${result.exceptionOrNull()}", result.isSuccess)

        assertEquals(
            "Tail-only RADAR_PASSING_DISTANCE_m MIN must be deleted when retained window has 0 samples",
            null,
            readExtremum(seeded.workoutId, SensorType.RADAR_PASSING_DISTANCE_m, ExtremaType.MIN).first
        )
        assertEquals(
            "Tail-only CADENCE MAX must be deleted when retained window has 0 positive samples",
            null,
            readExtremum(seeded.workoutId, SensorType.CADENCE, ExtremaType.MAX).first
        )
        assertEquals(
            "Non-sample-column LIVE_HR_DRIFT must still survive intact",
            4.2,
            readExtremum(seeded.workoutId, SensorType.LIVE_HR_DRIFT, ExtremaType.END).first!!,
            1e-3
        )
    }

    @Test
    fun testParseUtcMillis_supportsIsoZuluMillisAndOffsets_ATT9911() {
        val expected = java.time.Instant.parse("2026-11-29T10:00:05Z").toEpochMilli()
        assertEquals(expected, WorkoutCropExtremaRecomputer.parseUtcMillis("2026-11-29 10:00:05"))
        assertEquals(expected, WorkoutCropExtremaRecomputer.parseUtcMillis("2026-11-29T10:00:05Z"))
        assertEquals(expected + 250L, WorkoutCropExtremaRecomputer.parseUtcMillis("2026-11-29T10:00:05.250Z"))
        assertEquals(expected + 250L, WorkoutCropExtremaRecomputer.parseUtcMillis("2026-11-29 10:00:05.250"))
        assertEquals(expected, WorkoutCropExtremaRecomputer.parseUtcMillis("2026-11-29T11:00:05+01:00"))
        assertEquals(expected, WorkoutCropExtremaRecomputer.parseUtcMillis("2026-11-29 11:00:05+01:00"))
    }

    private fun readExtremumPosition(workoutId: Long, sensor: SensorType, type: ExtremaType): LatLng? {
        summariesDb.database.query(
            WorkoutSummaries.TABLE_EXTREMA_VALUES,
            arrayOf(WorkoutSummaries.LATITUDE, WorkoutSummaries.LONGITUDE),
            "${WorkoutSummaries.WORKOUT_ID}=? AND ${WorkoutSummaries.SENSOR_TYPE}=? AND ${WorkoutSummaries.EXTREMA_TYPE}=?",
            arrayOf(workoutId.toString(), sensor.name, type.name),
            null,
            null,
            null
        ).use { c ->
            if (!c.moveToFirst() || c.isNull(0) || c.isNull(1)) return null
            return LatLng(c.getDouble(0), c.getDouble(1))
        }
    }

    @Test
    @Tst("TST-WKO-041.7")
    fun testComputeRetainedGeoExtrema_filtersNullAndNullIslandAndComputesStartEndApex_TST_WKO_041_7() {
        assertFalse(WorkoutCropExtremaRecomputer.isValidRetainedCoordinate(null))
        assertFalse(WorkoutCropExtremaRecomputer.isValidRetainedCoordinate(LatLng(0.0, 0.0)))
        assertFalse(WorkoutCropExtremaRecomputer.isValidRetainedCoordinate(LatLng(1e-6, -1e-6)))
        assertFalse(WorkoutCropExtremaRecomputer.isValidRetainedCoordinate(LatLng(Double.NaN, 11.5)))
        assertFalse(WorkoutCropExtremaRecomputer.isValidRetainedCoordinate(LatLng(48.1, Double.POSITIVE_INFINITY)))
        assertFalse(WorkoutCropExtremaRecomputer.isValidRetainedCoordinate(91.0, 11.5))
        assertFalse(WorkoutCropExtremaRecomputer.isValidRetainedCoordinate(48.1, 181.0))
        assertTrue(WorkoutCropExtremaRecomputer.isValidRetainedCoordinate(LatLng(48.1000, 11.5000)))

        val startPt = LatLng(48.1000, 11.5000)
        val apexPt = LatLng(48.1060, 11.5060)
        val endPt = LatLng(48.1010, 11.5010)
        val geo = WorkoutCropExtremaRecomputer.computeRetainedGeoExtrema(
            listOf(null, LatLng(0.0, 0.0), startPt, apexPt, endPt, LatLng(0.0, 0.0), null)
        )
        assertEquals(listOf(startPt, apexPt, endPt), geo.validLatLngs)
        assertEquals(startPt, geo.startLatLng)
        assertEquals(endPt, geo.endLatLng)
        assertEquals(apexPt, geo.apexLatLng)
        assertTrue("Apex displacement must exceed 500 m", (geo.maxDisplacementMeters ?: 0.0) > 500.0)
        assertTrue("Valid GPS crop must not clear GPS sensors", geo.clearedSensors.isEmpty())
        assertEquals(
            6,
            geo.extremaRecords.size
        )

        val emptyGeo = WorkoutCropExtremaRecomputer.computeRetainedGeoExtrema(
            listOf(null, LatLng(0.0, 0.0), null)
        )
        assertTrue(emptyGeo.validLatLngs.isEmpty())
        assertNull(emptyGeo.startLatLng)
        assertNull(emptyGeo.endLatLng)
        assertNull(emptyGeo.apexLatLng)
        assertEquals(
            setOf(SensorType.LATITUDE, SensorType.LONGITUDE, SensorType.LINE_DISTANCE_m),
            emptyGeo.clearedSensors
        )
    }

    @Test
    @Tst("TST-WKO-041.7")
    fun testCropWorkoutTailTrim_boundaryNullAndNullIslandRecomputeStartEndAndApex_TST_WKO_041_7() = runBlocking {
        val seeded = seedCyclingPlusCarTailWorkout("2025_11_20_180000_null_boundary")
        val tableName = WorkoutSamplesDatabaseManager.getTableName(seeded.baseFileName)
        val db = samplesDb.database

        // Replace retained rows 1..120 (indices 0..119) with:
        // - rows 1..5 (incl. sample 0): NULL GPS (no initial fix)
        // - row 6: Null-Island (0.0, 0.0)
        // - rows 7..116: 1 km out-and-back walk peaking at row 61 (48.1060, 11.5060), ending at row 116 (48.1010, 11.5010)
        // - rows 117..120 (incl. endIndex=119): NULL GPS
        // - rows 121..180 (car tail): far away at (48.2000, 11.6500)
        db.beginTransaction()
        try {
            for (rowId in 1..180) {
                val cv = ContentValues()
                when {
                    rowId in 1..5 || rowId in 117..120 -> {
                        cv.putNull(SensorType.LATITUDE.name)
                        cv.putNull(SensorType.LONGITUDE.name)
                    }
                    rowId == 6 -> {
                        cv.put(SensorType.LATITUDE.name, 0.0)
                        cv.put(SensorType.LONGITUDE.name, 0.0)
                    }
                    rowId in 7..61 -> {
                        val frac = (rowId - 7).toDouble() / 54.0
                        cv.put(SensorType.LATITUDE.name, 48.1000 + frac * 0.0060)
                        cv.put(SensorType.LONGITUDE.name, 11.5000 + frac * 0.0060)
                    }
                    rowId in 62..116 -> {
                        val frac = (rowId - 61).toDouble() / 55.0
                        cv.put(SensorType.LATITUDE.name, 48.1060 - frac * 0.0050)
                        cv.put(SensorType.LONGITUDE.name, 11.5060 - frac * 0.0050)
                    }
                    else -> {
                        val frac = (rowId - 120).toDouble() / 60.0
                        cv.put(SensorType.LATITUDE.name, 48.1010 + frac * 0.0990)
                        cv.put(SensorType.LONGITUDE.name, 11.5010 + frac * 0.1490)
                    }
                }
                db.update(tableName, cv, "_id=?", arrayOf(rowId.toString()))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        // Seed stale uncut car-tail START/END/APEX extrema (stranded at 48.2000, 11.6500)
        val carTailPt = LatLng(48.2000, 11.6500)
        summariesDb.updateExtremaValue(seeded.workoutId, SensorType.LATITUDE, ExtremaType.START, 48.1500, LatLng(48.1500, 11.6000))
        summariesDb.updateExtremaValue(seeded.workoutId, SensorType.LONGITUDE, ExtremaType.START, 11.6000, LatLng(48.1500, 11.6000))
        summariesDb.updateExtremaValue(seeded.workoutId, SensorType.LATITUDE, ExtremaType.END, carTailPt.latitude, carTailPt)
        summariesDb.updateExtremaValue(seeded.workoutId, SensorType.LONGITUDE, ExtremaType.END, carTailPt.longitude, carTailPt)
        summariesDb.updateExtremaValue(seeded.workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX, 14_500.0, carTailPt)
        summariesDb.updateExtremaValue(seeded.workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.END, 14_500.0, carTailPt)

        val result = workoutRepo.cropWorkout(seeded.workoutId, startIndex = 0, endIndex = 119, triggerExport = false)
        assertTrue("Crop with boundary-null GPS must succeed: ${result.exceptionOrNull()}", result.isSuccess)

        val expectedStart = LatLng(48.1000, 11.5000)
        val expectedApex = LatLng(48.1060, 11.5060)
        val expectedEnd = LatLng(48.1010, 11.5010)

        val actualStartPos = readExtremumPosition(seeded.workoutId, SensorType.LATITUDE, ExtremaType.START)
        val actualEndPos = readExtremumPosition(seeded.workoutId, SensorType.LATITUDE, ExtremaType.END)
        val actualApexPos = readExtremumPosition(seeded.workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX)
        val (actualMaxDisp, _) = readExtremum(seeded.workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX)
        val (actualEndDisp, _) = readExtremum(seeded.workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.END)

        assertNotNull("START must be resolved from first valid retained coordinate", actualStartPos)
        assertEquals(expectedStart.latitude, actualStartPos!!.latitude, 1e-5)
        assertEquals(expectedStart.longitude, actualStartPos.longitude, 1e-5)

        assertNotNull("END must be resolved from last valid retained coordinate", actualEndPos)
        assertEquals(expectedEnd.latitude, actualEndPos!!.latitude, 1e-5)
        assertEquals(expectedEnd.longitude, actualEndPos.longitude, 1e-5)

        assertNotNull("APEX must be recomputed from retained coordinates (never stranded on car tail)", actualApexPos)
        assertEquals(expectedApex.latitude, actualApexPos!!.latitude, 1e-5)
        assertEquals(expectedApex.longitude, actualApexPos.longitude, 1e-5)
        assertTrue("Trimmed MAX displacement must be ~800m, not car-tail 14500m (got $actualMaxDisp)", actualMaxDisp!! in 700.0..950.0)
        assertTrue("Trimmed END displacement must be ~135m (got $actualEndDisp)", actualEndDisp!! in 100.0..200.0)

        // Bounds in WorkoutSummaries must tightly enclose the 1 km retained walk with zero Null-Island or car-tail pollution
        summariesDb.database.query(
            WorkoutSummaries.TABLE,
            arrayOf(
                WorkoutSummaries.BOUND_MIN_LAT,
                WorkoutSummaries.BOUND_MIN_LNG,
                WorkoutSummaries.BOUND_MAX_LAT,
                WorkoutSummaries.BOUND_MAX_LNG
            ),
            "${WorkoutSummaries.C_ID}=?",
            arrayOf(seeded.workoutId.toString()),
            null, null, null
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(48.1000, c.getDouble(0), 1e-5)
            assertEquals(11.5000, c.getDouble(1), 1e-5)
            assertEquals(48.1060, c.getDouble(2), 1e-5)
            assertEquals(11.5060, c.getDouble(3), 1e-5)
        }
    }

    @Test
    @Tst("TST-WKO-041.7")
    fun testCropWorkoutTailTrim_zeroValidRetainedGpsClearsStaleExtremaBoundsAndPolyline_TST_WKO_041_7() = runBlocking {
        val seeded = seedCyclingPlusCarTailWorkout("2025_11_20_180000_nogps_retained")
        val tableName = WorkoutSamplesDatabaseManager.getTableName(seeded.baseFileName)
        // Retained rows 1..120 have NULL GPS; only trimmed car tail 121..180 had GPS
        samplesDb.database.execSQL(
            "UPDATE $tableName SET ${SensorType.LATITUDE.name} = NULL, ${SensorType.LONGITUDE.name} = NULL WHERE _id <= 120"
        )
        val carTailPt = LatLng(48.2000, 11.6500)
        summariesDb.updateExtremaValue(seeded.workoutId, SensorType.LATITUDE, ExtremaType.START, carTailPt.latitude, carTailPt)
        summariesDb.updateExtremaValue(seeded.workoutId, SensorType.LATITUDE, ExtremaType.END, carTailPt.latitude, carTailPt)
        summariesDb.updateExtremaValue(seeded.workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX, 9_500.0, carTailPt)
        summariesDb.database.update(
            WorkoutSummaries.TABLE,
            ContentValues().apply {
                put(WorkoutSummaries.MAP_POLYLINE, "stale_car_polyline")
                put(WorkoutSummaries.BOUND_MIN_LAT, 48.10)
                put(WorkoutSummaries.BOUND_MIN_LNG, 11.50)
                put(WorkoutSummaries.BOUND_MAX_LAT, 48.20)
                put(WorkoutSummaries.BOUND_MAX_LNG, 11.65)
            },
            "${WorkoutSummaries.C_ID}=?",
            arrayOf(seeded.workoutId.toString())
        )

        val result = workoutRepo.cropWorkout(seeded.workoutId, startIndex = 0, endIndex = 119, triggerExport = false)
        assertTrue("Crop with zero retained GPS must succeed: ${result.exceptionOrNull()}", result.isSuccess)

        assertNull("Stale START must be cleared", readExtremumPosition(seeded.workoutId, SensorType.LATITUDE, ExtremaType.START))
        assertNull("Stale END must be cleared", readExtremumPosition(seeded.workoutId, SensorType.LATITUDE, ExtremaType.END))
        assertNull("Stale APEX must be cleared", readExtremumPosition(seeded.workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX))

        summariesDb.database.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.MAP_POLYLINE, WorkoutSummaries.BOUND_MIN_LAT, WorkoutSummaries.BOUND_MAX_LAT),
            "${WorkoutSummaries.C_ID}=?",
            arrayOf(seeded.workoutId.toString()),
            null, null, null
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("", c.getString(0))
            assertTrue("BOUND_MIN_LAT must be NULL", c.isNull(1))
            assertTrue("BOUND_MAX_LAT must be NULL", c.isNull(2))
        }
    }

    @Test
    @Tst("TST-STB-039.2")
    fun testGetCropSamplePoints_filtersNullIslandAndNonFiniteCoordinates_TST_STB_039_2() = runBlocking {
        val seeded = seedCyclingPlusCarTailWorkout("2025_11_20_180000_null_island_crop_pts")
        val tableName = WorkoutSamplesDatabaseManager.getTableName(seeded.baseFileName)
        samplesDb.database.execSQL(
            "UPDATE $tableName SET ${SensorType.LATITUDE.name} = 0.0, ${SensorType.LONGITUDE.name} = 0.0 WHERE _id = 1"
        )
        samplesDb.database.execSQL(
            "UPDATE $tableName SET ${SensorType.LATITUDE.name} = 1e-6, ${SensorType.LONGITUDE.name} = -1e-6 WHERE _id = 2"
        )
        samplesDb.database.execSQL(
            "UPDATE $tableName SET ${SensorType.LATITUDE.name} = 95.0, ${SensorType.LONGITUDE.name} = 11.5 WHERE _id = 3"
        )

        val points = workoutRepo.getCropSamplePoints(seeded.workoutId)
        assertEquals(180, points.size)
        assertNull("Null-Island (0.0, 0.0) must be filtered to null", points[0].latLng)
        assertNull("Near-zero Null-Island (1e-6, -1e-6) must be filtered to null", points[1].latLng)
        assertNull("Out-of-range latitude must be filtered to null", points[2].latLng)
        assertNotNull("Valid coordinate must be preserved", points[3].latLng)
        assertEquals(48.1003, points[3].latLng!!.latitude, 1e-5)
    }

    @Test
    @Tst("TST-STB-039.2")
    fun testCropWorkoutPointToPoint_delegatesApexToWorkoutClusterEngineAndEscapesBackupJson_TST_STB_039_2() = runBlocking {
        // 1. Pure A -> B point-to-point verification (>= 150 m direct distance):
        //    Bipolar apex must be the midpoint, NOT the end point!
        val start = LatLng(48.1000, 11.5000)
        val mid = LatLng(48.1050, 11.5000)
        val end = LatLng(48.1100, 11.5000)
        val expectedApex = WorkoutClusterEngine.findApexFromPoints(start, listOf(start, mid, end), end)
        assertEquals(mid.latitude, expectedApex.latitude, 1e-6)

        val geo = WorkoutCropExtremaRecomputer.computeRetainedGeoExtrema(
            listOf(LatLng(0.0, 0.0), start, mid, end)
        )
        assertEquals("A->B crop apex must match WorkoutClusterEngine.findApexFromPoints (§2.4)", expectedApex, geo.apexLatLng)
        assertTrue("A->B apex must NOT collapse to end", kotlin.math.abs(geo.apexLatLng!!.latitude - end.latitude) > 1e-3)

        // 2. End-to-end cropWorkout on a point-to-point ride (~1.3 km straight line)
        val seeded = seedCyclingPlusCarTailWorkout("2025_11_20_180000_ab_route")
        val tableName = WorkoutSamplesDatabaseManager.getTableName(seeded.baseFileName)
        val db = samplesDb.database
        db.beginTransaction()
        try {
            for (rowId in 1..120) {
                val frac = (rowId - 1).toDouble() / 119.0
                val cv = ContentValues().apply {
                    put(SensorType.LATITUDE.name, 48.1000 + frac * 0.0120)
                    put(SensorType.LONGITUDE.name, 11.5000)
                }
                db.update(tableName, cv, "_id=?", arrayOf(rowId.toString()))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        val result = workoutRepo.cropWorkout(seeded.workoutId, startIndex = 0, endIndex = 119, triggerExport = false)
        assertTrue("Point-to-point crop must succeed: ${result.exceptionOrNull()}", result.isSuccess)
        val persistedApex = readExtremumPosition(seeded.workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX)
        assertNotNull(persistedApex)
        // Midpoint latitude is ~48.1060, NOT end latitude 48.1120!
        assertEquals(48.1060, persistedApex!!.latitude, 5e-4)

        // 3. JSONObject backup serialization escapes quotes, backslashes & newlines cleanly
        val specialBase = "ride_\"quote\"\\slash\nnewline"
        val jsonStr = WorkoutCropExtremaRecomputer.serializeCropBackupJson(42L, specialBase, 3, 99)
        val parsed = org.json.JSONObject(jsonStr)
        assertEquals(42L, parsed.getLong("workoutId"))
        assertEquals(specialBase, parsed.getString("fileBaseName"))
        assertEquals(3, parsed.getInt("startIndex"))
        assertEquals(99, parsed.getInt("endIndex"))
    }

    @Test
    @Tst("TST-STB-042.2")
    fun testComputeRetainedStats_filtersNullIslandAndNonFinitePhysiologyStreams_TST_STB_042_2() {
        val seeded = seedCyclingPlusCarTailWorkout("2025_11_20_180000_nan_inf")
        val tableName = WorkoutSamplesDatabaseManager.getTableName(seeded.baseFileName)
        val db = samplesDb.database

        // Inject Null-Island coordinates and IEEE +/-Infinity into SQLite sample rows
        db.execSQL(
            "UPDATE $tableName SET " +
                "${SensorType.LATITUDE.name} = 0.0, ${SensorType.LONGITUDE.name} = 0.0, " +
                "${SensorType.SPEED_mps.name} = 9e999, ${SensorType.HR.name} = -9e999, ${SensorType.POWER.name} = 9e999 " +
                "WHERE _id IN (5, 10)"
        )
        db.execSQL(
            "UPDATE $tableName SET " +
                "${SensorType.LATITUDE.name} = 9e999, ${SensorType.LONGITUDE.name} = 11.5, " +
                "${SensorType.SPEED_mps.name} = -9e999, ${SensorType.HR.name} = 9e999, ${SensorType.POWER.name} = -9e999 " +
                "WHERE _id = 15"
        )

        val stats = WorkoutCropExtremaRecomputer.computeRetainedStats(
            app,
            db,
            WorkoutCropExtremaRecomputer.RetainedCropRequest(
                tableName = tableName,
                workoutId = seeded.workoutId,
                startRowId = 1L,
                endRowId = 120L,
                retainedActiveTimeS = 119,
                bSportType = BSportType.BIKE
            )
        )

        assertTrue("All recomputed extrema values must be finite", stats.extremaRecords.all { it.value.isFinite() })
        val powerMax = stats.extremaRecords.firstOrNull {
            it.sensorType == SensorType.POWER && it.extremaType == ExtremaType.MAX
        }
        assertEquals(220.0, powerMax!!.value, 1e-3)
        val powerMinPos = stats.extremaRecords.firstOrNull {
            it.sensorType == SensorType.POWER && it.extremaType == ExtremaType.MIN
        }?.position
        assertTrue(
            "MIN/MAX extremum position must never be Null-Island (0.0, 0.0)",
            powerMinPos == null || WorkoutCropExtremaRecomputer.isValidRetainedCoordinate(powerMinPos)
        )

        // Also exercise Double.NaN directly via a mocked Cursor / SQLiteDatabase returning NaN
        val baseTimeMs = seeded.startEpochMs
        val matrixCursor = android.database.MatrixCursor(
            arrayOf(
                WorkoutSamplesDbHelper.TIME,
                SensorType.LATITUDE.name,
                SensorType.LONGITUDE.name,
                SensorType.SPEED_mps.name,
                SensorType.HR.name,
                SensorType.POWER.name,
                SensorType.CALORIES.name
            )
        ).apply {
            addRow(arrayOf<Any?>(utcFormat.format(Date(baseTimeMs)), 0.0, 0.0, Double.NaN, Double.NaN, Double.NaN, 10L))
            addRow(arrayOf<Any?>(utcFormat.format(Date(baseTimeMs + 1000L)), Double.NaN, 11.5, 8.0, 150.0, 220.0, 12L))
            addRow(arrayOf<Any?>(utcFormat.format(Date(baseTimeMs + 2000L)), 48.1002, 11.5002, Double.POSITIVE_INFINITY, 152.0, Double.NEGATIVE_INFINITY, 14L))
        }
        val mockDb = mockk<android.database.sqlite.SQLiteDatabase>()
        io.mockk.every {
            mockDb.query(any(), any(), any(), any(), any(), any(), any())
        } returns matrixCursor

        val nanStats = WorkoutCropExtremaRecomputer.computeRetainedStats(
            app,
            mockDb,
            WorkoutCropExtremaRecomputer.RetainedCropRequest(
                tableName = "dummy",
                workoutId = 999L,
                startRowId = 1L,
                endRowId = 3L,
                retainedActiveTimeS = 2,
                bSportType = BSportType.BIKE
            )
        )
        assertTrue("NaN/Inf rows must produce strictly finite extrema", nanStats.extremaRecords.all { it.value.isFinite() })
        val nanPowerMax = nanStats.extremaRecords.first {
            it.sensorType == SensorType.POWER && it.extremaType == ExtremaType.MAX
        }
        assertEquals(220.0, nanPowerMax.value, 1e-3)
        assertNull("NaN latitude row must yield null extremum position", nanPowerMax.position)
    }
}
