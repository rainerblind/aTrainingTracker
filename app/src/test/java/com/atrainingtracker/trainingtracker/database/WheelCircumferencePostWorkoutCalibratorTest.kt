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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.database

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.tpms.DualWheelTpmsEstimator
import com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator
import com.atrainingtracker.banalservice.tpms.ItpmsCalibrationCarryOverStore
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.ItpmsSessionCoordinator
import com.atrainingtracker.trainingtracker.testing.Tst
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import java.util.concurrent.ConcurrentHashMap
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.cos

/**
 * Robolectric SQLite integration tests for [WheelCircumferencePostWorkoutCalibrator] and
 * [ErtsPostWorkoutRecomputer] Step 6 wiring (`REQ-SEN-049.2`, `REQ-SEN-049.3`, `TST-SEN-049.2`,
 * `TST-SEN-049.3`, `ATT-10762`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WheelCircumferencePostWorkoutCalibratorTest {

    private lateinit var context: Context

    private companion object {
        const val START_LAT = 48.65675
        const val START_LON = 9.05433
        const val METERS_PER_DEG_LAT = 111_132.0
        const val BASE_TS_MS = 1_766_100_000_000L
        const val TRUE_FRONT_CIRC_M = 2.136
        const val TRUE_REAR_CIRC_M = 2.128
        const val NOMINAL_CAL_M = 2.105
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        resetAllDbs()
    }

    @After
    fun tearDown() {
        resetAllDbs()
    }

    private fun resetAllDbs() {
        DeviceDataRepository.resetForTesting(null)
        DevicesDatabaseManager.resetForTesting()
        EquipmentRepository.resetForTesting()
        EquipmentDbHelper.resetForTesting()
        ActiveDevicesDbHelper.resetForTesting()
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        context.getSharedPreferences(ItpmsCalibrationCarryOverStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        listOf(
            DevicesDatabaseManager.DevicesDbHelper.DB_NAME,
            EquipmentDbHelper.DB_NAME,
            ActiveDevicesDbHelper.DB_NAME,
            WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.DB_NAME,
            WorkoutSamplesDbHelper.DB_NAME
        ).forEach { context.deleteDatabase(it) }
    }

    private fun insertWheelDevice(
        name: String,
        deviceType: DeviceType = DeviceType.BIKE_SPEED,
        nominalCalFactor: Double = NOMINAL_CAL_M,
        baselineCircumference: Double = 0.0,
        macSuffix: String
    ): Long {
        val db = DevicesDatabaseManager.getInstance(context).database
        val cv = ContentValues().apply {
            put(DevicesDatabaseManager.DevicesDbHelper.PROTOCOL, Protocol.BLUETOOTH_LE.name)
            put(DevicesDatabaseManager.DevicesDbHelper.DEVICE_TYPE, deviceType.name)
            put(DevicesDatabaseManager.DevicesDbHelper.NAME, name)
            put(DevicesDatabaseManager.DevicesDbHelper.BT_ADDRESS, "AA:BB:CC:DD:EE:$macSuffix")
            put(DevicesDatabaseManager.DevicesDbHelper.PAIRED, 1)
            put(DevicesDatabaseManager.DevicesDbHelper.CALIBRATION_FACTOR, nominalCalFactor)
            put(DevicesDatabaseManager.DevicesDbHelper.BASELINE_CIRCUMFERENCE, baselineCircumference)
        }
        return db.insert(DevicesDatabaseManager.DevicesDbHelper.DEVICES, null, cv)
    }

    private fun insertBike(name: String, links: Map<Long, WheelPosition>): Long {
        val repo = EquipmentRepository.getInstance(context)
        return repo.addEquipment(name, EquipmentDbHelper.ROAD, links.keys.toList(), links)
    }

    private fun insertWorkoutSummary(
        baseFileName: String,
        equipmentId: Long?,
        trainer: Int = 0,
        timeTotalSec: Int = 260,
        sport: BSportType = BSportType.BIKE
    ): Long {
        val db = WorkoutSummariesDatabaseManager.getInstance(context).database
        val cv = ContentValues().apply {
            put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
            put(WorkoutSummaries.WORKOUT_NAME, "Ride $baseFileName")
            put(WorkoutSummaries.TIME_START, "2026-12-19 08:54:37")
            put(WorkoutSummaries.SPORT_ID, 2L)
            put(WorkoutSummaries.B_SPORT, sport.name)
            if (equipmentId != null) put(WorkoutSummaries.EQUIPMENT_ID, equipmentId)
            put(WorkoutSummaries.TRAINER, trainer)
            put(WorkoutSummaries.TIME_TOTAL_s, timeTotalSec)
            put(WorkoutSummaries.TIME_ACTIVE_s, timeTotalSec)
            put(WorkoutSummaries.FINISHED, 1)
        }
        return db.insert(WorkoutSummaries.TABLE, null, cv)
    }

    private fun linkActiveDevices(workoutId: Long, vararg deviceIds: Long) {
        val db = ActiveDevicesDbHelper.getInstance(context).writableDatabase
        for (id in deviceIds) {
            db.insert(
                ActiveDevicesDbHelper.ActiveDevices.TABLE,
                null,
                ContentValues().apply {
                    put(ActiveDevicesDbHelper.ActiveDevices.WORKOUT_ID, workoutId)
                    put(ActiveDevicesDbHelper.ActiveDevices.DEVICE_DB_ID, id)
                }
            )
        }
    }

    private fun createSamplesTableWithTrack(
        baseFileName: String,
        durationSec: Int,
        startMs: Long = BASE_TS_MS,
        speedMps: Double = 6.5,
        hasGps: Boolean = true,
        wheelSeries: Map<String, Pair<Double, Double>> // devName -> (trueCircM, nominalCalM)
    ): Pair<List<ErtsPostWorkoutRecomputer.RawSampleRow>, List<SmoothedOdometryPoint>> {
        val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(context)
        val samplesDb = samplesMgr.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDb.execSQL("DROP TABLE IF EXISTS $tableName")
        samplesMgr.createNewTable(
            baseFileName,
            listOf(
                SensorType.TIME_TOTAL, SensorType.TIME_ACTIVE, SensorType.LATITUDE, SensorType.LONGITUDE,
                SensorType.SPEED_mps, SensorType.PACE_spm, SensorType.BEARING, SensorType.ACCURACY,
                SensorType.DISTANCE_m, SensorType.ALTITUDE, SensorType.SLOPE, SensorType.VERTICAL_SPEED,
                SensorType.ASCENT, SensorType.DESCENT
            )
        )
        for (devName in wheelSeries.keys) {
            samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"DISTANCE_m ($devName)\" REAL")
        }
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val rawRows = mutableListOf<ErtsPostWorkoutRecomputer.RawSampleRow>()
        val smoothed = mutableListOf<SmoothedOdometryPoint>()
        var distM = 0.0
        for (s in 0 until durationSec) {
            if (s > 0) distM += speedMps
            val tsMs = startMs + s * 1_000L
            val lat = if (hasGps) START_LAT else null
            val lon = if (hasGps) START_LON + distM / (METERS_PER_DEG_LAT * cos(Math.toRadians(START_LAT))) else null
            val cv = ContentValues().apply {
                put(WorkoutSamplesDbHelper.TIME, sdf.format(Date(tsMs)))
                put("TIME_TOTAL", s.toLong())
                put("TIME_ACTIVE", s.toLong())
                if (lat != null) put("LATITUDE", lat)
                if (lon != null) put("LONGITUDE", lon)
                put("SPEED_mps", speedMps)
                put("BEARING", 90.0)
                put("ACCURACY", 4.0)
                put("DISTANCE_m", distM)
                for ((devName, circPair) in wheelSeries) {
                    val (trueCirc, nomCal) = circPair
                    put("\"DISTANCE_m ($devName)\"", (distM / trueCirc) * nomCal)
                }
            }
            val rowId = samplesDb.insertOrThrow(tableName, null, cv)
            rawRows.add(
                ErtsPostWorkoutRecomputer.RawSampleRow(
                    rowId = rowId, timestampMs = tsMs, latitude = lat, longitude = lon,
                    speedMps = speedMps, bearingDeg = 90.0, accuracyM = 4.0, yawRateRadPerSec = 0.0,
                    rawAltitude = null, referenceAltitude = null, referenceIsGps = false,
                    wheelSpeedMps = null, rawDistanceM = distM, lapNr = 1L,
                    hasCanonicalGnssFix = hasGps
                )
            )
            smoothed.add(
                SmoothedOdometryPoint(
                    timestampMs = tsMs, eastMeters = distM, northMeters = 0.0, speedMps = speedMps,
                    headingRad = Math.PI / 2.0, gyroBiasRadPerSec = 0.0,
                    latitude = lat ?: Double.NaN, longitude = lon ?: Double.NaN, bearingDeg = 90.0,
                    deltaDistanceMeters = if (s > 0) speedMps else 0.0
                )
            )
        }
        return rawRows to smoothed
    }

    @Test
    @Tst("TST-SEN-049.2")
    fun testErtsHook_persistsFrontRearHistoryAndDeduplicatesLiveTailTrimCrossBikeOrRerun_tstSen049_2() = runTest {
        val frontId = insertWheelDevice("endurance front", DeviceType.BIKE_SPEED, NOMINAL_CAL_M, 0.0, "01")
        val rearId = insertWheelDevice("endurance rear", DeviceType.BIKE_SPEED_AND_CADENCE, NOMINAL_CAL_M, 0.0, "02")
        val crankPowerId = insertWheelDevice("Stages Crank", DeviceType.BIKE_POWER, 1.0, 0.0, "03")
        val wheelPowerId = insertWheelDevice("Powertap Hub", DeviceType.BIKE_POWER, NOMINAL_CAL_M, 0.0, "04")

        val bike1Id = insertBike("Endurance", mapOf(frontId to WheelPosition.FRONT, rearId to WheelPosition.REAR))
        val bike2Id = insertBike("Gravel", mapOf(wheelPowerId to WheelPosition.REAR))

        // 1. End-to-end ErtsPostWorkoutRecomputer.recomputeWorkout() persists FRONT & REAR (and skips crank-only power)
        val base1 = "2026-12-19_085437"
        val workout1 = insertWorkoutSummary(base1, bike1Id, timeTotalSec = 260)
        linkActiveDevices(workout1, frontId, rearId, crankPowerId)
        createSamplesTableWithTrack(
            baseFileName = base1,
            durationSec = 260,
            wheelSeries = mapOf(
                "endurance front" to (TRUE_FRONT_CIRC_M to NOMINAL_CAL_M),
                "endurance rear" to (TRUE_REAR_CIRC_M to NOMINAL_CAL_M)
            )
        )
        val samplesDb = WorkoutSamplesDatabaseManager.getInstance(context).database
        val table1 = WorkoutSamplesDatabaseManager.getTableName(base1)
        val frontBefore = WheelCircumferencePostWorkoutCalibrator
            .readDeviceAttributedWheelDistanceSeries(samplesDb, table1, "endurance front", 260)

        assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, workout1))

        val eqRepo = EquipmentRepository.getInstance(context)
        val history1 = eqRepo.getCircumferenceHistory(bike1Id)
        assertEquals("Both FRONT and REAR must persist via ERTS hook", 2, history1.size)
        val frontRec = history1.first { it.wheelPosition == WheelPosition.FRONT }
        val rearRec = history1.first { it.wheelPosition == WheelPosition.REAR }
        assertEquals(WheelCircumferenceRecord.SOURCE_POST_WORKOUT_ERTS, frontRec.source)
        assertEquals(WheelCircumferenceRecord.SOURCE_POST_WORKOUT_ERTS, rearRec.source)
        assertTrue("FRONT circMm=${frontRec.circumferenceMm} near 2136", abs(frontRec.circumferenceMm - 2136) <= 10)
        assertTrue("REAR circMm=${rearRec.circumferenceMm} near 2128", abs(rearRec.circumferenceMm - 2128) <= 10)

        // Raw device-attributed column immutability (REQ-FIL-017.3)
        val frontAfter = WheelCircumferencePostWorkoutCalibrator
            .readDeviceAttributedWheelDistanceSeries(samplesDb, table1, "endurance front", 260)
        assertEquals("Raw DISTANCE_m (<dev>) must remain byte-for-byte immutable", frontBefore, frontAfter)

        // 2. Re-running ERTS on workout1 MUST be 100% idempotent (zero duplicate rows)
        assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, workout1))
        assertEquals("ERTS re-run must not duplicate history rows", 2, eqRepo.getCircumferenceHistory(bike1Id).size)

        // 3. Live iTPMS SOURCE_GNSS_AUTO after > 2 min pre-stop pause / car-drive tail-trim (TIME_TOTAL_s = 600 vs 260 trimmed rows)
        val base2 = "2026-12-19_100000"
        val start2 = BASE_TS_MS + 3_600_000L
        val workout2 = insertWorkoutSummary(base2, bike1Id, timeTotalSec = 600) // 10 min total before trim
        linkActiveDevices(workout2, frontId)
        val (raw2, sm2) = createSamplesTableWithTrack(
            baseFileName = base2,
            durationSec = 260,
            startMs = start2,
            wheelSeries = mapOf("endurance front" to (TRUE_FRONT_CIRC_M to NOMINAL_CAL_M))
        )
        // Live iTPMS persisted at start2 + 605 s (well beyond trimmed end start2 + 259 s + 120 s, but inside effectiveEnd + 120 s!)
        eqRepo.addCircumferenceHistory(bike1Id, start2 + 605_000L, WheelPosition.FRONT, 2137, WheelCircumferenceRecord.SOURCE_GNSS_AUTO)
        val insertedOnLiveDup = WheelCircumferencePostWorkoutCalibrator.calibratePostWorkout(
            context, workout2, samplesDb, WorkoutSamplesDatabaseManager.getTableName(base2),
            raw2, sm2, null, BooleanArray(raw2.size)
        )
        assertEquals("Must deduplicate live GNSS_AUTO across > 2 min tail-trim window", 0, insertedOnLiveDup)

        // 4. Cross-bike live dedup: wheelPowerId linked to both retiredBikeId (workout EQUIPMENT_ID) and active bike2Id
        //    (uniqueLinkedBikeId); live GNSS_AUTO already persisted on bike2Id -> must not duplicate on retiredBikeId.
        val retiredBikeId = insertBike("RetiredGravel", mapOf(wheelPowerId to WheelPosition.REAR))
        eqRepo.setEquipmentRetired(retiredBikeId, true)
        val base3 = "2026-12-19_120000"
        val start3 = BASE_TS_MS + 7_200_000L
        val workout3 = insertWorkoutSummary(base3, retiredBikeId, timeTotalSec = 260)
        linkActiveDevices(workout3, wheelPowerId)
        val (raw3, sm3) = createSamplesTableWithTrack(
            baseFileName = base3,
            durationSec = 260,
            startMs = start3,
            wheelSeries = mapOf("Powertap Hub" to (TRUE_REAR_CIRC_M to NOMINAL_CAL_M))
        )
        eqRepo.addCircumferenceHistory(bike2Id, start3 + 265_000L, WheelPosition.REAR, 2129, WheelCircumferenceRecord.SOURCE_GNSS_AUTO)
        val insertedCrossBike = WheelCircumferencePostWorkoutCalibrator.calibratePostWorkout(
            context, workout3, samplesDb, WorkoutSamplesDatabaseManager.getTableName(base3),
            raw3, sm3, null, BooleanArray(raw3.size)
        )
        assertEquals("Must not duplicate when live GNSS_AUTO already persisted on linked bike2", 0, insertedCrossBike)
        assertTrue(eqRepo.getCircumferenceHistory(retiredBikeId).isEmpty())

        // 5. Distinct back-to-back ride on bike2 with wheel-distance BIKE_POWER persists cleanly
        val base4 = "2026-12-19_130000"
        val start4 = BASE_TS_MS + 10_800_000L
        val workout4 = insertWorkoutSummary(base4, null, timeTotalSec = 260) // null EQUIPMENT_ID falls back to bike2Id
        linkActiveDevices(workout4, wheelPowerId)
        val (raw4, sm4) = createSamplesTableWithTrack(
            baseFileName = base4,
            durationSec = 260,
            startMs = start4,
            wheelSeries = mapOf("Powertap Hub" to (TRUE_REAR_CIRC_M to NOMINAL_CAL_M))
        )
        val insertedPower = WheelCircumferencePostWorkoutCalibrator.calibratePostWorkout(
            context, workout4, samplesDb, WorkoutSamplesDatabaseManager.getTableName(base4),
            raw4, sm4, null, BooleanArray(raw4.size)
        )
        assertEquals("Distinct ride with wheel-distance BIKE_POWER must persist via fallback bike2", 1, insertedPower)
        assertEquals(2, eqRepo.getCircumferenceHistory(bike2Id).size)
    }

    @Test
    @Tst("TST-SEN-049.2")
    fun testIndoorGpsLessAndUnlinkedWorkouts_insertZeroRows_tstSen049_2() {
        val frontId = insertWheelDevice("endurance front", DeviceType.BIKE_SPEED, NOMINAL_CAL_M, 0.0, "11")
        val unlinkedId = insertWheelDevice("spare sensor", DeviceType.BIKE_SPEED, NOMINAL_CAL_M, 0.0, "12")
        val bikeId = insertBike("Endurance", mapOf(frontId to WheelPosition.FRONT))
        val eqRepo = EquipmentRepository.getInstance(context)
        val shoeId = eqRepo.addEquipment("Running Shoe", 0, emptyList())
        val samplesDb = WorkoutSamplesDatabaseManager.getInstance(context).database

        // 1. Indoor / trainer ride (TRAINER == 1) -> 0 rows
        val wTrainer = insertWorkoutSummary("2026-12-19_trainer", bikeId, trainer = 1)
        linkActiveDevices(wTrainer, frontId)
        val (rawT, smT) = createSamplesTableWithTrack(
            "2026-12-19_trainer", 260, wheelSeries = mapOf("endurance front" to (TRUE_FRONT_CIRC_M to NOMINAL_CAL_M))
        )
        assertEquals(
            0,
            WheelCircumferencePostWorkoutCalibrator.calibratePostWorkout(
                context, wTrainer, samplesDb, WorkoutSamplesDatabaseManager.getTableName("2026-12-19_trainer"),
                rawT, smT, null, BooleanArray(rawT.size)
            )
        )

        // 2. GPS-less ride -> 0 rows
        val wNoGps = insertWorkoutSummary("2026-12-19_nogps", bikeId, trainer = 0)
        linkActiveDevices(wNoGps, frontId)
        val (rawG, smG) = createSamplesTableWithTrack(
            "2026-12-19_nogps", 260, hasGps = false,
            wheelSeries = mapOf("endurance front" to (TRUE_FRONT_CIRC_M to NOMINAL_CAL_M))
        )
        assertEquals(
            0,
            WheelCircumferencePostWorkoutCalibrator.calibratePostWorkout(
                context, wNoGps, samplesDb, WorkoutSamplesDatabaseManager.getTableName("2026-12-19_nogps"),
                rawG, smG, null, BooleanArray(rawG.size)
            )
        )

        // 3. Unlinked wheel sensor on shoe / null bike -> 0 rows
        val wUnlinked = insertWorkoutSummary("2026-12-19_unlinked", shoeId, trainer = 0)
        linkActiveDevices(wUnlinked, unlinkedId)
        val (rawU, smU) = createSamplesTableWithTrack(
            "2026-12-19_unlinked", 260, wheelSeries = mapOf("spare sensor" to (TRUE_FRONT_CIRC_M to NOMINAL_CAL_M))
        )
        assertEquals(
            0,
            WheelCircumferencePostWorkoutCalibrator.calibratePostWorkout(
                context, wUnlinked, samplesDb, WorkoutSamplesDatabaseManager.getTableName("2026-12-19_unlinked"),
                rawU, smU, null, BooleanArray(rawU.size)
            )
        )

        // 4. Sensor linked ONLY to bike B on a workout whose EQUIPMENT_ID is bike A -> 0 rows (never writes UNSPECIFIED on A)
        val bikeBOnlySensorId = insertWheelDevice("gravel rear", DeviceType.BIKE_SPEED, NOMINAL_CAL_M, 0.0, "13")
        val bikeBId = insertBike("GravelB", mapOf(bikeBOnlySensorId to WheelPosition.REAR))
        val wForeign = insertWorkoutSummary("2026-12-19_foreign_sensor", bikeId, trainer = 0)
        linkActiveDevices(wForeign, bikeBOnlySensorId, unlinkedId)
        val (rawF, smF) = createSamplesTableWithTrack(
            "2026-12-19_foreign_sensor", 260,
            wheelSeries = mapOf(
                "gravel rear" to (TRUE_REAR_CIRC_M to NOMINAL_CAL_M),
                "spare sensor" to (TRUE_FRONT_CIRC_M to NOMINAL_CAL_M)
            )
        )
        assertEquals(
            "Sensor not linked to workout bike A must write 0 rows (no UNSPECIFIED pollution)",
            0,
            WheelCircumferencePostWorkoutCalibrator.calibratePostWorkout(
                context, wForeign, samplesDb, WorkoutSamplesDatabaseManager.getTableName("2026-12-19_foreign_sensor"),
                rawF, smF, null, BooleanArray(rawF.size)
            )
        )

        assertTrue("Indoor/GPS-less/unlinked/foreign rides must insert 0 rows on bike A", eqRepo.getCircumferenceHistory(bikeId).isEmpty())
        assertTrue("Foreign sensor ride on bike A must insert 0 rows on bike B", eqRepo.getCircumferenceHistory(bikeBId).isEmpty())
        assertTrue(eqRepo.getCircumferenceHistory(shoeId).isEmpty())
    }

    @Test
    @Tst("TST-SEN-049.3")
    fun testBaselineInitialization_enforcesTightConfidencePreservesNominalAndGuardsCarryOver_tstSen049_3() = runTest {
        val pendingZeroId = insertWheelDevice("front_zero", DeviceType.BIKE_SPEED, NOMINAL_CAL_M, 0.0, "21")
        val pendingResetId = insertWheelDevice(
            "rear_reset", DeviceType.BIKE_SPEED, NOMINAL_CAL_M, DeviceDataRepository.BASELINE_PENDING_RECALIBRATION, "22"
        )
        val existingBaselineId = insertWheelDevice("already_cal", DeviceType.BIKE_SPEED, NOMINAL_CAL_M, 2.150, "23")
        val bike1Id = insertBike("Bike1", mapOf(pendingZeroId to WheelPosition.FRONT, pendingResetId to WheelPosition.REAR))
        val bike2Id = insertBike("Bike2", mapOf(existingBaselineId to WheelPosition.FRONT))
        val devicesDb = DevicesDatabaseManager.getInstance(context)
        val samplesDb = WorkoutSamplesDatabaseManager.getInstance(context).database

        // Seed carry-over for pendingZeroId (same ride -> should clear) and pendingResetId (NEWER ride -> must preserve!)
        val dummyBlock = listOf(IndirectTpmsEstimator.CalibrationBlock(2.135, 1.0))
        ItpmsCalibrationCarryOverStore.save(context, pendingZeroId, bike1Id, dummyBlock, BASE_TS_MS + 250_000L)
        ItpmsCalibrationCarryOverStore.save(context, pendingResetId, bike1Id, dummyBlock, BASE_TS_MS + 900_000L)

        // Listen for baselineCircumferenceChanged emissions
        val emittedIds = mutableListOf<Long>()
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            DeviceDataRepository.baselineCircumferenceChanged.take(2).collect { emittedIds.add(it) }
        }

        // 1. Short 3-block (~780 m) ride on pendingZeroId: persists history, but MUST NOT initialize baseline (< 4 blocks / < 1000 m)
        //    AND subsequent ItpmsSessionCoordinator baseline load reading real SQLite history MUST keep baseline pending (0.0)!
        val wShort = insertWorkoutSummary("2026-12-19_short3blk", bike1Id, timeTotalSec = 135)
        linkActiveDevices(wShort, pendingZeroId)
        val (rawS, smS) = createSamplesTableWithTrack(
            "2026-12-19_short3blk", 135, startMs = BASE_TS_MS - 1_000_000L, speedMps = 6.0,
            wheelSeries = mapOf("front_zero" to (TRUE_FRONT_CIRC_M to NOMINAL_CAL_M))
        )
        assertEquals(
            1,
            WheelCircumferencePostWorkoutCalibrator.calibratePostWorkout(
                context, wShort, samplesDb, WorkoutSamplesDatabaseManager.getTableName("2026-12-19_short3blk"),
                rawS, smS, null, BooleanArray(rawS.size)
            )
        )
        assertEquals("Short < 1000 m ride must NOT initialize baseline", 0.0, devicesDb.getBaselineCircumference(pendingZeroId), 1e-9)
        val shortHistory = EquipmentRepository.getInstance(context).getCircumferenceHistoryForDevice(pendingZeroId)
        assertEquals(1, shortHistory.size)
        assertEquals(WheelCircumferenceRecord.SOURCE_POST_WORKOUT_ERTS, shortHistory.single().source)

        val testDispatcher = StandardTestDispatcher(testScheduler)
        val coordScope = CoroutineScope(testDispatcher + SupervisorJob())
        val perDevEst = ConcurrentHashMap<Long, IndirectTpmsEstimator>()
        perDevEst[pendingZeroId] = IndirectTpmsEstimator(0.0)
        val coordinator = ItpmsSessionCoordinator(
            appContext = context,
            repositoryScope = coordScope,
            itpmsEstimator = IndirectTpmsEstimator(0.0),
            perDeviceItpmsEstimators = perDevEst,
            dualWheelTpmsEstimator = DualWheelTpmsEstimator(),
            activeDeviceIdsProvider = { listOf(pendingZeroId) }
        ).apply {
            configureForTesting(ioDispatcher = testDispatcher)
        }
        coordinator.refreshBaselineForDevice(pendingZeroId)
        advanceUntilIdle()
        assertEquals(
            "End-to-end iTPMS baseline load MUST NOT backfill history-only POST_WORKOUT_ERTS row into Devices4",
            0.0,
            devicesDb.getBaselineCircumference(pendingZeroId),
            1e-9
        )
        assertEquals(0.0, perDevEst[pendingZeroId]!!.baselineCircumferenceMeters, 1e-9)

        // 2. Qualifying >= 4-block (~1.69 km) ride initializes both 0.0 and -1.0 pending baselines, preserves nominal calibrationFactor
        val wFull = insertWorkoutSummary("2026-12-19_full", bike1Id, timeTotalSec = 260)
        linkActiveDevices(wFull, pendingZeroId, pendingResetId)
        val (rawF, smF) = createSamplesTableWithTrack(
            "2026-12-19_full", 260, startMs = BASE_TS_MS, speedMps = 6.5,
            wheelSeries = mapOf(
                "front_zero" to (TRUE_FRONT_CIRC_M to NOMINAL_CAL_M),
                "rear_reset" to (TRUE_REAR_CIRC_M to NOMINAL_CAL_M)
            )
        )
        assertEquals(
            2,
            WheelCircumferencePostWorkoutCalibrator.calibratePostWorkout(
                context, wFull, samplesDb, WorkoutSamplesDatabaseManager.getTableName("2026-12-19_full"),
                rawF, smF, null, BooleanArray(rawF.size)
            )
        )
        collectJob.cancel()

        assertTrue(abs(devicesDb.getBaselineCircumference(pendingZeroId) - TRUE_FRONT_CIRC_M) <= 0.010)
        assertTrue(abs(devicesDb.getBaselineCircumference(pendingResetId) - TRUE_REAR_CIRC_M) <= 0.010)
        assertEquals("Nominal calibrationFactor must NEVER be mutated (REQ-SEN-033)", NOMINAL_CAL_M, devicesDb.getCalibrationFactor(pendingZeroId), 1e-9)
        assertEquals("Nominal calibrationFactor must NEVER be mutated (REQ-SEN-033)", NOMINAL_CAL_M, devicesDb.getCalibrationFactor(pendingResetId), 1e-9)
        assertTrue("baselineCircumferenceChanged must emit for initialized devices", emittedIds.containsAll(listOf(pendingZeroId, pendingResetId)))

        // Carry-over hygiene: own-ride carry-over cleared, while newer carry-over (BASE_TS_MS + 900s) preserved!
        assertTrue(
            "Same-ride carry-over must be cleared",
            ItpmsCalibrationCarryOverStore.load(context, pendingZeroId, bike1Id, BASE_TS_MS + 300_000L).isEmpty()
        )
        assertEquals(
            "Newer carry-over blocks from subsequent ride MUST be preserved by clearIfNotNewerThan",
            1,
            ItpmsCalibrationCarryOverStore.load(context, pendingResetId, bike1Id, BASE_TS_MS + 950_000L).size
        )

        // 3. Existing positive baseline > 0.0 must NEVER be overwritten
        val wExist = insertWorkoutSummary("2026-12-19_exist", bike2Id, timeTotalSec = 260)
        linkActiveDevices(wExist, existingBaselineId)
        val (rawE, smE) = createSamplesTableWithTrack(
            "2026-12-19_exist", 260, startMs = BASE_TS_MS, speedMps = 6.5,
            wheelSeries = mapOf("already_cal" to (TRUE_FRONT_CIRC_M to NOMINAL_CAL_M))
        )
        assertEquals(
            1,
            WheelCircumferencePostWorkoutCalibrator.calibratePostWorkout(
                context, wExist, samplesDb, WorkoutSamplesDatabaseManager.getTableName("2026-12-19_exist"),
                rawE, smE, null, BooleanArray(rawE.size)
            )
        )
        assertEquals("Existing positive baseline must never be overwritten", 2.150, devicesDb.getBaselineCircumference(existingBaselineId), 1e-9)

        // 4. Stale historical re-ERTS (newer history row exists > liveDedupUpperMs) must NOT initialize pending baseline
        val staleDevId = insertWheelDevice("stale_dev", DeviceType.BIKE_SPEED, NOMINAL_CAL_M, 0.0, "24")
        val bike3Id = insertBike("Bike3", mapOf(staleDevId to WheelPosition.FRONT))
        EquipmentRepository.getInstance(context).addCircumferenceHistory(
            bike3Id, BASE_TS_MS + 10_000_000L, WheelPosition.FRONT, 2145, WheelCircumferenceRecord.SOURCE_GNSS_AUTO
        )
        val wStale = insertWorkoutSummary("2026-12-19_stale", bike3Id, timeTotalSec = 260)
        linkActiveDevices(wStale, staleDevId)
        val (rawSt, smSt) = createSamplesTableWithTrack(
            "2026-12-19_stale", 260, startMs = BASE_TS_MS, speedMps = 6.5,
            wheelSeries = mapOf("stale_dev" to (TRUE_FRONT_CIRC_M to NOMINAL_CAL_M))
        )
        assertEquals(
            1,
            WheelCircumferencePostWorkoutCalibrator.calibratePostWorkout(
                context, wStale, samplesDb, WorkoutSamplesDatabaseManager.getTableName("2026-12-19_stale"),
                rawSt, smSt, null, BooleanArray(rawSt.size)
            )
        )
        assertEquals("Stale historical re-ERTS must NOT overwrite pending baseline", 0.0, devicesDb.getBaselineCircumference(staleDevId), 1e-9)
    }
}
