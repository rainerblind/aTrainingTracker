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
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.odometry.SmoothedAltitudeSlopePoint
import com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.FootPodCalibrationSessionCoordinator
import com.atrainingtracker.trainingtracker.testing.Tst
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
import org.robolectric.shadows.ShadowLog

/**
 * Behavioral verification of [FootPodPostWorkoutCalibrator] (`REQ-SEN-044.2`, `TST-SEN-044.2`):
 * ERTS track refinement, raw distance reconstruction across mid-workout online factor shifts,
 * idempotency, staleness guard, `Auto-Calibrate == OFF` respect, and strict `RUN_SPEED` column filtering.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FootPodPostWorkoutCalibratorTest {

    private lateinit var context: Context
    private lateinit var samplesDb: SQLiteDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        resetAllDbs()
        samplesDb = SQLiteDatabase.create(null)
    }

    @After
    fun tearDown() {
        if (samplesDb.isOpen) samplesDb.close()
        resetAllDbs()
    }

    private fun resetAllDbs() {
        FootPodPostWorkoutCalibrator.resetForTesting()
        FootPodCalibrationSessionCoordinator.resetForTesting()
        DevicesDatabaseManager.resetForTesting()
        EquipmentRepository.resetForTesting()
        EquipmentDbHelper.resetForTesting()
        ActiveDevicesDbHelper.resetForTesting()
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        listOf(
            DevicesDatabaseManager.DevicesDbHelper.DB_NAME,
            EquipmentDbHelper.DB_NAME,
            ActiveDevicesDbHelper.DB_NAME,
            WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.DB_NAME
        ).forEach { context.deleteDatabase(it) }
    }

    private fun insertWorkoutSummaryWithEquipment(equipmentId: Long, baseFileName: String): Long {
        val db = WorkoutSummariesDatabaseManager.getInstance(context).database
        val cv = ContentValues().apply {
            put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
            put(WorkoutSummaries.WORKOUT_NAME, "Run $baseFileName")
            put(WorkoutSummaries.TIME_START, "2026-12-13 10:00:00")
            put(WorkoutSummaries.SPORT_ID, 1L)
            put(WorkoutSummaries.B_SPORT, BSportType.RUN.name)
            put(WorkoutSummaries.EQUIPMENT_ID, equipmentId)
            put(WorkoutSummaries.FINISHED, 1)
        }
        return db.insert(WorkoutSummaries.TABLE, null, cv)
    }

    private data class SyntheticTrack(
        val tableName: String,
        val rawRows: List<ErtsPostWorkoutRecomputer.RawSampleRow>,
        val smoothedOdom: List<SmoothedOdometryPoint>,
        val smoothedAlt: List<SmoothedAltitudeSlopePoint>,
        val pauseMask: BooleanArray
    )

    private fun buildSyntheticRunSamples(
        deviceName: String?,
        trueFactor: Double,
        appliedFactorTimeline: (Int) -> Double,
        durationSec: Int = 360,
        startWallMs: Long = 1_760_000_000_000L
    ): SyntheticTrack {
        val tableName = "WorkoutSamples_test_fp"
        val distCol = deviceName?.let { "\"DISTANCE_m ($it)\" REAL" }
        val speedCol = deviceName?.let { "\"SPEED_mps ($it)\" REAL" }
        val cadCol = deviceName?.let { "\"CADENCE ($it)\" REAL" }
        val extraCols = listOfNotNull(distCol, speedCol, cadCol).joinToString(", ")
        val createSql = if (extraCols.isNotEmpty()) {
            "CREATE TABLE $tableName (_id INTEGER PRIMARY KEY AUTOINCREMENT, DISTANCE_m REAL, $extraCols)"
        } else {
            "CREATE TABLE $tableName (_id INTEGER PRIMARY KEY AUTOINCREMENT, DISTANCE_m REAL)"
        }
        samplesDb.execSQL("DROP TABLE IF EXISTS $tableName")
        samplesDb.execSQL(createSql)

        val metersPerDegLat = 111_132.0
        val speedMps = 3.6
        val rawRows = ArrayList<ErtsPostWorkoutRecomputer.RawSampleRow>(durationSec + 1)
        val odom = ArrayList<SmoothedOdometryPoint>(durationSec + 1)
        val alt = ArrayList<SmoothedAltitudeSlopePoint>(durationSec + 1)
        val pauseMask = BooleanArray(durationSec + 1)

        var lat = 48.1
        var lon = 11.5
        var calibratedPodDist = 0.0
        var gpsDist = 0.0

        samplesDb.beginTransaction()
        try {
            for (sec in 0..durationSec) {
                val ts = startWallMs + sec * 1_000L
                val appliedFactor = appliedFactorTimeline(sec)
                if (sec > 0) {
                    lat += speedMps / metersPerDegLat
                    gpsDist += speedMps
                    val deltaRaw = speedMps / trueFactor
                    calibratedPodDist += deltaRaw * appliedFactor
                }
                val cv = ContentValues().apply {
                    put("DISTANCE_m", gpsDist)
                    if (deviceName != null) {
                        put("\"DISTANCE_m ($deviceName)\"", calibratedPodDist)
                        put("\"SPEED_mps ($deviceName)\"", (speedMps / trueFactor) * appliedFactor)
                        put("\"CADENCE ($deviceName)\"", 174.0)
                    }
                }
                val rowId = samplesDb.insert(tableName, null, cv)
                rawRows.add(
                    ErtsPostWorkoutRecomputer.RawSampleRow(
                        rowId = rowId,
                        timestampMs = ts,
                        latitude = lat,
                        longitude = lon,
                        speedMps = speedMps,
                        bearingDeg = 0.0,
                        accuracyM = 8.0,
                        yawRateRadPerSec = 0.0,
                        rawAltitude = 500.0,
                        referenceAltitude = 500.0,
                        wheelSpeedMps = null,
                        rawDistanceM = gpsDist,
                        lapNr = 1L
                    )
                )
                odom.add(
                    SmoothedOdometryPoint(
                        timestampMs = ts,
                        eastMeters = 0.0,
                        northMeters = gpsDist,
                        speedMps = speedMps,
                        headingRad = 0.0,
                        gyroBiasRadPerSec = 0.0,
                        latitude = lat,
                        longitude = lon,
                        bearingDeg = 0.0,
                        deltaDistanceMeters = if (sec == 0) 0.0 else speedMps
                    )
                )
                alt.add(
                    SmoothedAltitudeSlopePoint(
                        timestampMs = ts,
                        altitudeM = 500.0,
                        slopePercent = 0.0,
                        verticalSpeedMps = 0.0,
                        ascentM = 0.0,
                        descentM = 0.0
                    )
                )
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }
        return SyntheticTrack(tableName, rawRows, odom, alt, pauseMask)
    }

    @Test
    @Tst("TST-SEN-044.2")
    fun postWorkoutErts_reconstructsRawAcrossMidWorkoutOnlineShift_andPersistsIdempotently() {
        val devicesDb = DevicesDatabaseManager.getInstance(context)
        val equipRepo = EquipmentRepository.getInstance(context)
        val activeDb = ActiveDevicesDbHelper.getInstance(context)

        val podId = devicesDb.insertNewBluetoothDeviceIntoDB(
            DeviceType.RUN_SPEED, "AA:BB:CC:DD:01:01", "Stryd Pod", "Stryd", 90, true
        )
        devicesDb.setCalibrationFactor(podId, 1.000)
        devicesDb.setFootPodAutoCalibrateEnabled(podId, true)

        val shoeId = equipRepo.addEquipment("Pegasus 41", 0, listOf(podId))
        val workoutId = 42L
        activeDb.addActiveDevice(workoutId, podId)

        val startMs = 1_760_000_000_000L
        // Mid-workout online calibration update at t = +180s shifting applied factor 1.00 -> 1.03
        equipRepo.recordFootPodCalibration(
            deviceId = podId,
            equipmentId = shoeId,
            calibrationFactor = 1.030,
            timestampMs = startMs + 180_000L,
            source = FootPodCalibrationSource.ONLINE_GNSS,
            workoutId = null,
            qualifiedDistanceMeters = 500.0,
            updateActiveFactor = true
        )

        val track = buildSyntheticRunSamples(
            deviceName = "Stryd Pod",
            trueFactor = 1.045,
            appliedFactorTimeline = { sec -> if (sec < 180) 1.000 else 1.030 },
            startWallMs = startMs
        )

        val updated = FootPodPostWorkoutCalibrator.calibratePostWorkout(
            context = context,
            workoutId = workoutId,
            samplesDb = samplesDb,
            tableName = track.tableName,
            rawRows = track.rawRows,
            smoothedOdometry = track.smoothedOdom,
            smoothedAltitude = track.smoothedAlt,
            pauseMask = track.pauseMask
        )
        assertEquals(1, updated)

        val shoeFactor = equipRepo.getFootPodShoeCalibrationFactor(podId, shoeId)
        assertNotNull(shoeFactor)
        assertEquals(1.045, shoeFactor!!.calibrationFactor, 0.005)
        assertEquals(FootPodCalibrationSource.POST_WORKOUT_ERTS, shoeFactor.source)
        assertTrue(equipRepo.hasPostWorkoutFootPodCalibration(podId, workoutId))

        // Sensor-level Devices.db fallback must NOT be clobbered when a shoe override is active
        assertEquals(1.000, devicesDb.getCalibrationFactor(podId), 1e-6)

        // Idempotency guard: second ERTS recompute must NOT insert a duplicate POST_WORKOUT_ERTS row
        val secondRun = FootPodPostWorkoutCalibrator.calibratePostWorkout(
            context = context,
            workoutId = workoutId,
            samplesDb = samplesDb,
            tableName = track.tableName,
            rawRows = track.rawRows,
            smoothedOdometry = track.smoothedOdom,
            smoothedAltitude = track.smoothedAlt,
            pauseMask = track.pauseMask
        )
        assertEquals(0, secondRun)
        val postWorkoutRows = equipRepo.getFootPodCalibrationHistoryForEquipment(shoeId)
            .filter { it.source == FootPodCalibrationSource.POST_WORKOUT_ERTS }
        assertEquals(1, postWorkoutRows.size)
    }

    @Test
    @Tst("TST-SEN-044.2")
    fun postWorkoutErts_respectsAutoCalibrateOff_stalenessGuard_andStrictRunSpeedColumnFilter() {
        val devicesDb = DevicesDatabaseManager.getInstance(context)
        val equipRepo = EquipmentRepository.getInstance(context)
        val activeDb = ActiveDevicesDbHelper.getInstance(context)

        // 1. Auto-Calibrate OFF -> skipped
        val podOff = devicesDb.insertNewBluetoothDeviceIntoDB(
            DeviceType.RUN_SPEED, "AA:BB:CC:DD:01:02", "Pod Off", "Stryd", 90, true
        )
        devicesDb.setFootPodAutoCalibrateEnabled(podOff, false)
        activeDb.addActiveDevice(101L, podOff)
        val trackOff = buildSyntheticRunSamples("Pod Off", trueFactor = 1.05, appliedFactorTimeline = { 1.0 })
        assertEquals(
            0,
            FootPodPostWorkoutCalibrator.calibratePostWorkout(
                context, 101L, samplesDb, trackOff.tableName, trackOff.rawRows,
                trackOff.smoothedOdom, trackOff.smoothedAlt, trackOff.pauseMask
            )
        )

        // 2. Missing device-attributed column (only canonical GPS DISTANCE_m present) -> skipped!
        val podNoCol = devicesDb.insertNewBluetoothDeviceIntoDB(
            DeviceType.RUN_SPEED, "AA:BB:CC:DD:01:03", "Missing Pod", "Stryd", 90, true
        )
        activeDb.addActiveDevice(102L, podNoCol)
        val trackNoCol = buildSyntheticRunSamples(null, trueFactor = 1.05, appliedFactorTimeline = { 1.0 })
        assertEquals(
            0,
            FootPodPostWorkoutCalibrator.calibratePostWorkout(
                context, 102L, samplesDb, trackNoCol.tableName, trackNoCol.rawRows,
                trackNoCol.smoothedOdom, trackNoCol.smoothedAlt, trackNoCol.pauseMask
            )
        )

        // 3. Staleness guard: newer manual override (updated_at_ms > workoutEndMs) must NOT be overwritten
        val podStale = devicesDb.insertNewBluetoothDeviceIntoDB(
            DeviceType.RUN_SPEED, "AA:BB:CC:DD:01:04", "Stale Pod", "Stryd", 90, true
        )
        val shoeId = equipRepo.addEquipment("Vaporfly", 0, listOf(podStale))
        activeDb.addActiveDevice(103L, podStale)
        val startMs = 1_760_000_000_000L
        val trackStale = buildSyntheticRunSamples(
            "Stale Pod", trueFactor = 1.05, appliedFactorTimeline = { 1.0 }, startWallMs = startMs
        )
        val newerManualTs = startMs + 900_000L // after workoutEndMs
        equipRepo.recordFootPodCalibration(
            deviceId = podStale,
            equipmentId = shoeId,
            calibrationFactor = 0.990,
            timestampMs = newerManualTs,
            source = FootPodCalibrationSource.MANUAL_OVERRIDE,
            workoutId = null,
            qualifiedDistanceMeters = null,
            updateActiveFactor = true
        )

        FootPodPostWorkoutCalibrator.calibratePostWorkout(
            context, 103L, samplesDb, trackStale.tableName, trackStale.rawRows,
            trackStale.smoothedOdom, trackStale.smoothedAlt, trackStale.pauseMask
        )
        // Active shoe factor must remain the newer manual override (0.990), NOT overwritten by older workout!
        assertEquals(0.990, equipRepo.getFootPodShoeCalibrationFactor(podStale, shoeId)!!.calibrationFactor, 1e-6)
    }

    @Test
    @Tst("TST-SEN-044.2")
    fun postWorkoutErts_afterOwnWorkoutOnlineFlush_updatesActiveShoeAndFallbackFactorAndBroadcasts() {
        val devicesDb = DevicesDatabaseManager.getInstance(context)
        val equipRepo = EquipmentRepository.getInstance(context)
        val activeDb = ActiveDevicesDbHelper.getInstance(context)
        val broadcasts = mutableListOf<Pair<Long, Double>>()
        FootPodPostWorkoutCalibrator.broadcastDispatcher = { _, intent ->
            if (intent.action == BANALService.CALIBRATION_FACTOR_CHANGED) {
                broadcasts.add(
                    intent.getLongExtra(BANALService.DEVICE_ID, -1L) to
                        intent.getDoubleExtra(BANALService.CALIBRATION_FACTOR, Double.NaN)
                )
            }
        }

        val startMs = 1_760_000_000_000L
        val trackDurationSec = 360
        val workoutEndMs = startMs + trackDurationSec * 1_000L

        // Case A: Shoe-scoped own-workout online flush (ts = now > workoutEndMs, same workoutId) MUST NOT block ERTS
        val podShoe = devicesDb.insertNewBluetoothDeviceIntoDB(
            DeviceType.RUN_SPEED, "AA:BB:CC:DD:01:10", "Flush Shoe Pod", "Stryd", 90, true
        )
        devicesDb.setCalibrationFactor(podShoe, 1.000)
        devicesDb.setFootPodAutoCalibrateEnabled(podShoe, true)
        val shoeId = equipRepo.addEquipment("Endorphin Speed", 0, listOf(podShoe))
        val workoutIdA = 201L
        activeDb.addActiveDevice(workoutIdA, podShoe)

        // Simulate PostWorkoutFinalizer flushConvergedOnWorkoutEnd 5s AFTER last sample row
        val flushTs = workoutEndMs + 5_000L
        equipRepo.recordFootPodCalibration(
            deviceId = podShoe,
            equipmentId = shoeId,
            calibrationFactor = 1.012,
            timestampMs = flushTs,
            source = FootPodCalibrationSource.ONLINE_GNSS,
            workoutId = workoutIdA,
            qualifiedDistanceMeters = 900.0,
            updateActiveFactor = true
        )

        val trackA = buildSyntheticRunSamples(
            deviceName = "Flush Shoe Pod",
            trueFactor = 1.045,
            appliedFactorTimeline = { 1.000 },
            durationSec = trackDurationSec,
            startWallMs = startMs
        )
        assertEquals(
            1,
            FootPodPostWorkoutCalibrator.calibratePostWorkout(
                context, workoutIdA, samplesDb, trackA.tableName, trackA.rawRows,
                trackA.smoothedOdom, trackA.smoothedAlt, trackA.pauseMask
            )
        )
        val updatedShoe = equipRepo.getFootPodShoeCalibrationFactor(podShoe, shoeId)
        assertNotNull(updatedShoe)
        assertEquals(1.045, updatedShoe!!.calibrationFactor, 0.005)
        assertEquals(FootPodCalibrationSource.POST_WORKOUT_ERTS, updatedShoe.source)
        assertTrue(
            "ERTS after own-workout online flush MUST broadcast refined factor",
            broadcasts.any { it.first == podShoe && kotlin.math.abs(it.second - 1.045) < 0.005 }
        )
        // History ordering: POST_WORKOUT_ERTS is strictly the final active point after ONLINE_GNSS flush
        val shoeHistory = equipRepo.getFootPodCalibrationHistoryForEquipment(shoeId)
        assertEquals(FootPodCalibrationSource.POST_WORKOUT_ERTS, shoeHistory.last().source)

        // Case B: Sensor fallback scope (0 shoes linked) own-workout online flush MUST NOT block ERTS
        broadcasts.clear()
        val podFallback = devicesDb.insertNewBluetoothDeviceIntoDB(
            DeviceType.RUN_SPEED, "AA:BB:CC:DD:01:11", "Flush Fallback Pod", "Stryd", 90, true
        )
        devicesDb.setCalibrationFactor(podFallback, 1.000)
        devicesDb.setFootPodAutoCalibrateEnabled(podFallback, true)
        val workoutIdB = 202L
        activeDb.addActiveDevice(workoutIdB, podFallback)
        // Pre-workout baseline in fallback history
        equipRepo.recordFootPodCalibration(
            deviceId = podFallback,
            equipmentId = null,
            calibrationFactor = 1.000,
            timestampMs = startMs - 60_000L,
            source = FootPodCalibrationSource.MANUAL_RESET,
            workoutId = null,
            qualifiedDistanceMeters = null,
            updateActiveFactor = false
        )
        // Own-workout flush at ts > workoutEndMs updates Devices.db to 1.015
        devicesDb.setCalibrationFactor(podFallback, 1.015)
        equipRepo.recordFootPodCalibration(
            deviceId = podFallback,
            equipmentId = null,
            calibrationFactor = 1.015,
            timestampMs = flushTs,
            source = FootPodCalibrationSource.ONLINE_GNSS,
            workoutId = workoutIdB,
            qualifiedDistanceMeters = 800.0,
            updateActiveFactor = false
        )
        val trackB = buildSyntheticRunSamples(
            deviceName = "Flush Fallback Pod",
            trueFactor = 1.050,
            appliedFactorTimeline = { 1.000 },
            durationSec = trackDurationSec,
            startWallMs = startMs
        )
        assertEquals(
            1,
            FootPodPostWorkoutCalibrator.calibratePostWorkout(
                context, workoutIdB, samplesDb, trackB.tableName, trackB.rawRows,
                trackB.smoothedOdom, trackB.smoothedAlt, trackB.pauseMask
            )
        )
        assertEquals(1.050, devicesDb.getCalibrationFactor(podFallback), 0.005)
        assertTrue(
            "Fallback ERTS after own-workout online flush MUST broadcast refined factor",
            broadcasts.any { it.first == podFallback && kotlin.math.abs(it.second - 1.050) < 0.005 }
        )

        // Case C: Online flush from a DIFFERENT newer workout (workoutId != current) STILL triggers stale guard
        broadcasts.clear()
        val podOther = devicesDb.insertNewBluetoothDeviceIntoDB(
            DeviceType.RUN_SPEED, "AA:BB:CC:DD:01:12", "Other Workout Pod", "Stryd", 90, true
        )
        devicesDb.setCalibrationFactor(podOther, 1.000)
        val shoeOther = equipRepo.addEquipment("Triumph 22", 0, listOf(podOther))
        val olderWorkoutId = 203L
        val newerWorkoutId = 204L
        activeDb.addActiveDevice(olderWorkoutId, podOther)
        equipRepo.recordFootPodCalibration(
            deviceId = podOther,
            equipmentId = shoeOther,
            calibrationFactor = 0.975,
            timestampMs = workoutEndMs + 3_600_000L,
            source = FootPodCalibrationSource.ONLINE_GNSS,
            workoutId = newerWorkoutId,
            qualifiedDistanceMeters = 1000.0,
            updateActiveFactor = true
        )
        val trackC = buildSyntheticRunSamples(
            deviceName = "Other Workout Pod",
            trueFactor = 1.050,
            appliedFactorTimeline = { 1.000 },
            durationSec = trackDurationSec,
            startWallMs = startMs
        )
        FootPodPostWorkoutCalibrator.calibratePostWorkout(
            context, olderWorkoutId, samplesDb, trackC.tableName, trackC.rawRows,
            trackC.smoothedOdom, trackC.smoothedAlt, trackC.pauseMask
        )
        assertEquals(0.975, equipRepo.getFootPodShoeCalibrationFactor(podOther, shoeOther)!!.calibrationFactor, 1e-6)
        assertTrue("Stale recompute must NOT broadcast", broadcasts.isEmpty())
    }

    @Test
    @Tst("TST-SEN-044.2")
    fun postWorkoutErts_multiLinkedShoes_andDifferingWorkoutShoe_reconstructsRawFromLiveScopeTimeline() {
        val devicesDb = DevicesDatabaseManager.getInstance(context)
        val equipRepo = EquipmentRepository.getInstance(context)
        val activeDb = ActiveDevicesDbHelper.getInstance(context)
        val startMs = 1_760_000_000_000L

        // Scenario 1: Pod has 2 linked active RUN shoes -> live applied sensor fallback (1.000),
        // while WorkoutSummaries.EQUIPMENT_ID is Shoe B whose prior history was 1.080.
        // True physical factor is 1.045. Reconstructing with Shoe B's 1.080 would wrongly yield ~1.129!
        val podMulti = devicesDb.insertNewBluetoothDeviceIntoDB(
            DeviceType.RUN_SPEED, "AA:BB:CC:DD:01:20", "Multi Shoe Pod", "Stryd", 90, true
        )
        devicesDb.setCalibrationFactor(podMulti, 1.000)
        devicesDb.setFootPodAutoCalibrateEnabled(podMulti, true)
        val shoeA = equipRepo.addEquipment("Daily Trainer A", 0, listOf(podMulti))
        val shoeB = equipRepo.addEquipment("Race Shoe B", 0, listOf(podMulti))
        equipRepo.recordFootPodCalibration(
            deviceId = podMulti,
            equipmentId = shoeA,
            calibrationFactor = 0.940,
            timestampMs = startMs - 86_400_000L,
            source = FootPodCalibrationSource.MANUAL_OVERRIDE,
            workoutId = null,
            qualifiedDistanceMeters = null,
            updateActiveFactor = true
        )
        equipRepo.recordFootPodCalibration(
            deviceId = podMulti,
            equipmentId = shoeB,
            calibrationFactor = 1.080,
            timestampMs = startMs - 86_400_000L,
            source = FootPodCalibrationSource.MANUAL_OVERRIDE,
            workoutId = null,
            qualifiedDistanceMeters = null,
            updateActiveFactor = true
        )
        val workoutMultiId = insertWorkoutSummaryWithEquipment(shoeB, "multi_shoe_run")
        activeDb.addActiveDevice(workoutMultiId, podMulti)

        val trackMulti = buildSyntheticRunSamples(
            deviceName = "Multi Shoe Pod",
            trueFactor = 1.045,
            appliedFactorTimeline = { 1.000 }, // live scope was sensor fallback because 2 shoes were linked
            startWallMs = startMs
        )
        assertEquals(
            1,
            FootPodPostWorkoutCalibrator.calibratePostWorkout(
                context, workoutMultiId, samplesDb, trackMulti.tableName, trackMulti.rawRows,
                trackMulti.smoothedOdom, trackMulti.smoothedAlt, trackMulti.pauseMask
            )
        )
        val refinedShoeB = equipRepo.getFootPodShoeCalibrationFactor(podMulti, shoeB)
        assertNotNull(refinedShoeB)
        assertEquals(
            "Refined factor for Shoe B must match true physical factor (1.045), un-scaled by live fallback (1.000)",
            1.045,
            refinedShoeB!!.calibrationFactor,
            0.005
        )
        assertEquals(FootPodCalibrationSource.POST_WORKOUT_ERTS, refinedShoeB.source)
        assertEquals(1.000, devicesDb.getCalibrationFactor(podMulti), 1e-6)
        assertEquals(0.940, equipRepo.getFootPodShoeCalibrationFactor(podMulti, shoeA)!!.calibrationFactor, 1e-6)

        // Scenario 2: Pod uniquely linked to Shoe C (live applied = 1.030), while WorkoutSummaries.EQUIPMENT_ID
        // is differing unlinked Shoe D (prior factor = 0.950). True physical factor is 1.050.
        val podDiff = devicesDb.insertNewBluetoothDeviceIntoDB(
            DeviceType.RUN_SPEED, "AA:BB:CC:DD:01:21", "Diff Shoe Pod", "Stryd", 90, true
        )
        devicesDb.setCalibrationFactor(podDiff, 1.000)
        devicesDb.setFootPodAutoCalibrateEnabled(podDiff, true)
        val shoeC = equipRepo.addEquipment("Linked Shoe C", 0, listOf(podDiff))
        val shoeD = equipRepo.addEquipment("Workout Shoe D", 0, emptyList())
        equipRepo.recordFootPodCalibration(
            deviceId = podDiff,
            equipmentId = shoeC,
            calibrationFactor = 1.030,
            timestampMs = startMs - 86_400_000L,
            source = FootPodCalibrationSource.ONLINE_GNSS,
            workoutId = null,
            qualifiedDistanceMeters = 1200.0,
            updateActiveFactor = true
        )
        equipRepo.recordFootPodCalibration(
            deviceId = podDiff,
            equipmentId = shoeD,
            calibrationFactor = 0.950,
            timestampMs = startMs - 86_400_000L,
            source = FootPodCalibrationSource.MANUAL_OVERRIDE,
            workoutId = null,
            qualifiedDistanceMeters = null,
            updateActiveFactor = true
        )
        val workoutDiffId = insertWorkoutSummaryWithEquipment(shoeD, "diff_shoe_run")
        activeDb.addActiveDevice(workoutDiffId, podDiff)

        val trackDiff = buildSyntheticRunSamples(
            deviceName = "Diff Shoe Pod",
            trueFactor = 1.050,
            appliedFactorTimeline = { 1.030 }, // live scope was unique linked Shoe C (1.030)
            startWallMs = startMs
        )
        assertEquals(
            1,
            FootPodPostWorkoutCalibrator.calibratePostWorkout(
                context, workoutDiffId, samplesDb, trackDiff.tableName, trackDiff.rawRows,
                trackDiff.smoothedOdom, trackDiff.smoothedAlt, trackDiff.pauseMask
            )
        )
        val refinedShoeD = equipRepo.getFootPodShoeCalibrationFactor(podDiff, shoeD)
        assertNotNull(refinedShoeD)
        assertEquals(
            "Refined factor for Shoe D must match true physical factor (1.050), un-scaled by live Shoe C (1.030)",
            1.050,
            refinedShoeD!!.calibrationFactor,
            0.005
        )
        assertEquals(FootPodCalibrationSource.POST_WORKOUT_ERTS, refinedShoeD.source)
        // Unique linked Shoe C must remain untouched at 1.030
        assertEquals(1.030, equipRepo.getFootPodShoeCalibrationFactor(podDiff, shoeC)!!.calibrationFactor, 1e-6)
    }

    @Test
    @Tst("TST-SEN-047.3")
    fun postWorkoutErts_20261214TrailProfile_convergesUnderWaistYawSwayPersistsSauconyTrailAndLogsDiagnostics() {
        val devicesDb = DevicesDatabaseManager.getInstance(context)
        val equipRepo = EquipmentRepository.getInstance(context)
        val activeDb = ActiveDevicesDbHelper.getInstance(context)

        val podId = devicesDb.insertNewAntDeviceIntoDB(DeviceType.RUN_SPEED, "Run Pod 1", 3434, true, "Garmin", 90)
        devicesDb.setCalibrationFactor(podId, 1.000)
        devicesDb.setFootPodAutoCalibrateEnabled(podId, true)
        val sauconyTrailId = equipRepo.addEquipment("Saucony Trail", 0, listOf(podId))
        val workoutId = insertWorkoutSummaryWithEquipment(sauconyTrailId, "2026-12-14_164520")
        activeDb.addActiveDevice(workoutId, podId)

        // Build 2026-12-14_164520-profile trail run (600 s):
        // - ~35% seconds with |WORLD_YAW_RATE| >= 4.0 deg/s (5..24 deg/s pelvic sway on straight trails!)
        // - ~40% seconds with |slope| > 3.5% (rolling +/-6.5% hills)
        // - Real switchbacks (15 deg/s ERTS trajectory turns) that MUST be rejected
        // - Clean ERTS / Run Pod ratio = 1.024
        val tableName = "WorkoutSamples_20261214_trail"
        samplesDb.execSQL(
            "CREATE TABLE $tableName (_id INTEGER PRIMARY KEY AUTOINCREMENT, DISTANCE_m REAL, " +
                "\"DISTANCE_m (Run Pod 1)\" REAL, \"SPEED_mps (Run Pod 1)\" REAL, \"CADENCE (Run Pod 1)\" REAL)"
        )
        val startMs = 1_765_727_120_000L
        val durationSec = 600
        val speedMps = 3.2
        val trueFactor = 1.024
        val metersPerDegLat = 111_132.0
        val rawRows = ArrayList<ErtsPostWorkoutRecomputer.RawSampleRow>(durationSec + 1)
        val odom = ArrayList<SmoothedOdometryPoint>(durationSec + 1)
        val alt = ArrayList<SmoothedAltitudeSlopePoint>(durationSec + 1)
        val pauseMask = BooleanArray(durationSec + 1)

        var lat = 48.1000
        var altM = 500.0
        var gpsDist = 0.0
        var podDist = 0.0
        var bearingDeg = 0.0
        var highBodyYawSteps = 0
        var steepSlopeSteps = 0

        samplesDb.beginTransaction()
        try {
            for (sec in 0..durationSec) {
                val ts = startMs + sec * 1_000L
                val isSwitchback = sec in 120..135 || sec in 360..375
                val isSteepHill = (sec in 40..119) || (sec in 240..319) || (sec in 440..519)
                val slopePct = if (isSteepHill) (if (sec % 2 == 0) 6.5 else -6.0) else 1.2
                if (kotlin.math.abs(slopePct) > 3.5) steepSlopeSteps++

                if (isSwitchback) {
                    bearingDeg = (bearingDeg + 15.0) % 360.0
                }
                // 35%+ of seconds exceed 4.0 deg/s in body-mounted WORLD_YAW_RATE even on straight trails
                val bodyYawDegPerSec = when {
                    sec % 3 == 0 -> 8.5
                    sec % 7 == 0 -> -14.0
                    else -> 2.4
                }
                if (kotlin.math.abs(bodyYawDegPerSec) >= 4.0) highBodyYawSteps++

                if (sec > 0) {
                    val dh = speedMps * (slopePct / 100.0)
                    altM += dh
                    lat += speedMps / metersPerDegLat
                    val step3d = kotlin.math.sqrt(speedMps * speedMps + dh * dh)
                    gpsDist += step3d
                    podDist += step3d / trueFactor
                }
                val cv = ContentValues().apply {
                    put("DISTANCE_m", gpsDist)
                    put("\"DISTANCE_m (Run Pod 1)\"", podDist)
                    put("\"SPEED_mps (Run Pod 1)\"", speedMps / trueFactor)
                    put("\"CADENCE (Run Pod 1)\"", 170.0)
                }
                val rowId = samplesDb.insert(tableName, null, cv)
                rawRows.add(
                    ErtsPostWorkoutRecomputer.RawSampleRow(
                        rowId, ts, lat, 11.5, speedMps, bearingDeg, 6.0, Math.toRadians(bodyYawDegPerSec),
                        altM, altM, null, gpsDist, 1L
                    )
                )
                odom.add(
                    SmoothedOdometryPoint(
                        ts, 0.0, gpsDist, speedMps, Math.toRadians(bearingDeg), 0.0,
                        lat, 11.5, bearingDeg, if (sec == 0) 0.0 else speedMps
                    )
                )
                alt.add(SmoothedAltitudeSlopePoint(ts, altM, slopePct, 0.0, 0.0, 0.0))
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }
        assertTrue("Profile must have >= 31% body yaw >= 4 deg/s", highBodyYawSteps.toDouble() / durationSec >= 0.31)
        assertTrue("Profile must have >= 39% steep slope > 3.5%", steepSlopeSteps.toDouble() / durationSec >= 0.39)

        // 1. Verify Pass-2 in-memory estimation converges on the waist-belt trail run
        ShadowLog.clear()
        val series = FootPodPostWorkoutCalibrator.readDeviceAttributedSeries(samplesDb, tableName, "Run Pod 1", rawRows.size)!!
        val inMemory = FootPodPostWorkoutCalibrator.estimateRefinedFactorInMemory(
            context, workoutId, podId, series, rawRows, odom, alt, pauseMask
        )
        assertNotNull("Pass-2 in-memory estimation must converge despite 35% body yaw >= 4 deg/s", inMemory)
        assertEquals(1.024, inMemory!!.refinedFactor, 0.005)
        assertTrue(inMemory.qualifiedDistanceMeters >= 400.0)
        assertFalse(inMemory.isStale)
        val pass2DebugLogs = ShadowLog.getLogsForTag("FootPodPostWorkoutCal").filter { it.type == Log.DEBUG }
        assertTrue(
            "Pass-2 estimation must emit structured Log.d summary",
            pass2DebugLogs.any { it.msg.contains("Pass-2 estimate converged") && it.msg.contains("factor=1.02") }
        )

        // 2. Verify full post-workout persistence to FootPodCalibrationFactors & FootPodCalibrationHistory + Log.i
        ShadowLog.clear()
        val updated = FootPodPostWorkoutCalibrator.calibratePostWorkout(
            context, workoutId, samplesDb, tableName, rawRows, odom, alt, pauseMask
        )
        assertEquals(1, updated)
        val sauconyFactor = equipRepo.getFootPodShoeCalibrationFactor(podId, sauconyTrailId)
        assertNotNull("Saucony Trail factor must be persisted in FootPodCalibrationFactors", sauconyFactor)
        assertEquals(1.024, sauconyFactor!!.calibrationFactor, 0.005)
        assertEquals(FootPodCalibrationSource.POST_WORKOUT_ERTS, sauconyFactor.source)

        val sauconyHistory = equipRepo.getFootPodCalibrationHistoryForEquipment(sauconyTrailId)
        assertTrue(
            "Saucony Trail history row must be persisted in FootPodCalibrationHistory",
            sauconyHistory.any {
                it.source == FootPodCalibrationSource.POST_WORKOUT_ERTS &&
                    it.workoutId == workoutId &&
                    (it.qualifiedDistanceMeters ?: 0.0) >= 400.0
            }
        )
        val convergedInfoLogs = ShadowLog.getLogsForTag("FootPodPostWorkoutCal").filter { it.type == Log.INFO }
        assertTrue(
            "Converged post-workout calibration must emit structured Locale.US Log.i summary",
            convergedInfoLogs.any {
                it.msg.contains("Post-workout converged") &&
                    it.msg.contains("name=Run Pod 1") &&
                    it.msg.contains("updates=") &&
                    it.msg.contains("qualifiedDistM=") &&
                    it.msg.contains("factor=1.02") &&
                    it.msg.contains("rejSlope=") &&
                    it.msg.contains("rejYaw=")
            }
        )

        // 3. Verify non-converged twisty run emits structured Log.i summary with reason & rejYaw > 0
        val podTwisty = devicesDb.insertNewAntDeviceIntoDB(DeviceType.RUN_SPEED, "Twisty Pod", 3435, true, "Garmin", 90)
        devicesDb.setFootPodAutoCalibrateEnabled(podTwisty, true)
        val workoutTwistyId = insertWorkoutSummaryWithEquipment(sauconyTrailId, "twisty_non_converged")
        activeDb.addActiveDevice(workoutTwistyId, podTwisty)
        val twistyTrack = buildSyntheticRunSamples("Twisty Pod", trueFactor = 1.03, appliedFactorTimeline = { 1.0 }, durationSec = 180)
        val twistyOdom = twistyTrack.smoothedOdom.mapIndexed { idx, pt ->
            pt.copy(bearingDeg = (idx * 12.0) % 360.0) // sustained 12 deg/s real trail turns
        }
        ShadowLog.clear()
        assertEquals(
            0,
            FootPodPostWorkoutCalibrator.calibratePostWorkout(
                context, workoutTwistyId, samplesDb, twistyTrack.tableName,
                twistyTrack.rawRows, twistyOdom, twistyTrack.smoothedAlt, twistyTrack.pauseMask
            )
        )
        val nonConvergedLogs = ShadowLog.getLogsForTag("FootPodPostWorkoutCal").filter { it.type == Log.INFO }
        assertTrue(
            "Non-converged run must emit Log.i with explicit reason and rejYaw count",
            nonConvergedLogs.any {
                it.msg.contains("Post-workout non-converged") &&
                    it.msg.contains("reason=insufficient_updates") &&
                    it.msg.contains("rejYaw=") &&
                    !it.msg.contains("rejYaw=0")
            }
        )
        assertNull(
            "Twisty run must not converge in Pass-2 either",
            FootPodPostWorkoutCalibrator.estimateRefinedFactorInMemory(
                context, workoutTwistyId, podTwisty,
                FootPodPostWorkoutCalibrator.readDeviceAttributedSeries(
                    samplesDb, twistyTrack.tableName, "Twisty Pod", twistyTrack.rawRows.size
                )!!,
                twistyTrack.rawRows, twistyOdom, twistyTrack.smoothedAlt, twistyTrack.pauseMask
            )
        )
    }

    @Test
    @Tst("TST-SEN-044.2")
    fun postWorkoutErts_convergedPriorStabilityAndColdResetFastConvergence_tstSen044_2() {
        val devicesDb = DevicesDatabaseManager.getInstance(context)
        val equipRepo = EquipmentRepository.getInstance(context)
        val activeDb = ActiveDevicesDbHelper.getInstance(context)
        val startMs = 1_767_006_961_000L // 2026-12-29_121601

        // 1. Direct Bayesian prior deduplication & single-session step cap (+/-0.015) verification
        val history = listOf(
            FootPodCalibrationRecord(1L, 7L, 11L, startMs - 200_000L, 1.018, FootPodCalibrationSource.ONLINE_GNSS, null, 2_000.0),
            FootPodCalibrationRecord(2L, 7L, 11L, startMs - 100_000L, 1.0207, FootPodCalibrationSource.POST_WORKOUT_ERTS, 8509L, 3_780.8)
        )
        val prior = FootPodPostWorkoutCalibrator.resolveConvergedPrior(history, startMs, 8577L)
        assertNotNull(prior)
        assertEquals(1.0207, prior!!.factor, 1e-6)
        assertEquals("Shadowed online row must not double-count workout 8509 distance", 3_780.8, prior.priorQualifiedDistanceMeters, 1e-3)
        val fusedAdversarial = FootPodPostWorkoutCalibrator.fuseSessionWithPrior(0.950, 5e-5, 4_600.0, prior)
        assertEquals("Converged prior must cap single-session step at -0.015", 1.0207 - 0.015, fusedAdversarial, 1e-6)
        val fusedMild = FootPodPostWorkoutCalibrator.fuseSessionWithPrior(1.005, 5e-5, 3_000.0, prior)
        assertTrue("Mild 1.005 session blends smoothly to ~1.015 (was $fusedMild)", fusedMild in 1.010..1.019)

        // 2. End-to-end post-workout ERTS on Saucony Trail with converged prior 1.0207 + GNSS dropout + 25 m canopy
        val podId = devicesDb.insertNewAntDeviceIntoDB(DeviceType.RUN_SPEED, "Run Pod 1", 60847, true, "Garmin", 90)
        devicesDb.setCalibrationFactor(podId, 1.0207)
        devicesDb.setFootPodAutoCalibrateEnabled(podId, true)
        val sauconyId = equipRepo.addEquipment("Saucony Trail", 0, listOf(podId))
        equipRepo.recordFootPodCalibration(
            deviceId = podId, equipmentId = sauconyId, calibrationFactor = 1.0207,
            timestampMs = startMs - 86_400_000L, source = FootPodCalibrationSource.POST_WORKOUT_ERTS,
            workoutId = 8509L, qualifiedDistanceMeters = 3_780.8, updateActiveFactor = true
        )
        val workoutId = insertWorkoutSummaryWithEquipment(sauconyId, "2026-12-29_121601")
        activeDb.addActiveDevice(workoutId, podId)

        // Synthetic run with true ratio 0.978 on clean segments + dropout (lat=null) + poor 25 m canopy rows
        val track = buildSyntheticRunSamples(
            deviceName = "Run Pod 1", trueFactor = 0.978, appliedFactorTimeline = { 1.0207 },
            durationSec = 420, startWallMs = startMs
        )
        val rawWithDropouts = track.rawRows.mapIndexed { idx, row ->
            when {
                idx in 150..180 -> row.copy(latitude = null, longitude = null, accuracyM = null) // GNSS tunnel dropout
                idx in 220..260 -> row.copy(accuracyM = 25.0) // Poor heavy canopy (> 15 m)
                else -> row
            }
        }
        val updated = FootPodPostWorkoutCalibrator.calibratePostWorkout(
            context, workoutId, samplesDb, track.tableName, rawWithDropouts,
            track.smoothedOdom, track.smoothedAlt, track.pauseMask
        )
        assertEquals(1, updated)
        val persistedFactor = equipRepo.getFootPodShoeCalibrationFactor(podId, sauconyId)!!.calibrationFactor
        assertTrue(
            "Converged shoe prior must prevent single-session swing < 0.985 (was $persistedFactor)",
            persistedFactor in 1.005..1.021
        )

        // 3. GNSS-dropout-only & > 15 m canopy-only tracks must NOT converge or update calibration (G2)
        val podCanopy = devicesDb.insertNewAntDeviceIntoDB(DeviceType.RUN_SPEED, "Canopy Pod", 60848, true, "Garmin", 90)
        devicesDb.setFootPodAutoCalibrateEnabled(podCanopy, true)
        val canopyWid = insertWorkoutSummaryWithEquipment(sauconyId, "canopy_dropout_only")
        activeDb.addActiveDevice(canopyWid, podCanopy)
        val canopyTrack = buildSyntheticRunSamples("Canopy Pod", trueFactor = 1.05, appliedFactorTimeline = { 1.0 }, durationSec = 240)
        val allBadRows = canopyTrack.rawRows.mapIndexed { i, r ->
            if (i < 120) r.copy(latitude = null, longitude = null, accuracyM = null) else r.copy(accuracyM = 25.0)
        }
        assertEquals(
            "Pure GNSS-dropout + >15 m canopy track must yield 0 calibration updates",
            0,
            FootPodPostWorkoutCalibrator.calibratePostWorkout(
                context, canopyWid, samplesDb, canopyTrack.tableName, allBadRows,
                canopyTrack.smoothedOdom, canopyTrack.smoothedAlt, canopyTrack.pauseMask
            )
        )

        // 4. MANUAL_RESET clears converged prior so next cold-start run converges uncapped in >= 400 m
        equipRepo.recordFootPodCalibration(
            deviceId = podId, equipmentId = sauconyId, calibrationFactor = 1.000,
            timestampMs = startMs + 3_600_000L, source = FootPodCalibrationSource.MANUAL_RESET,
            workoutId = null, qualifiedDistanceMeters = null, updateActiveFactor = true
        )
        val resetWid = insertWorkoutSummaryWithEquipment(sauconyId, "post_manual_reset_run")
        activeDb.addActiveDevice(resetWid, podId)
        val resetTrack = buildSyntheticRunSamples(
            deviceName = "Run Pod 1", trueFactor = 1.055, appliedFactorTimeline = { 1.000 },
            durationSec = 300, startWallMs = startMs + 7_200_000L
        )
        assertEquals(
            1,
            FootPodPostWorkoutCalibrator.calibratePostWorkout(
                context, resetWid, samplesDb, resetTrack.tableName, resetTrack.rawRows,
                resetTrack.smoothedOdom, resetTrack.smoothedAlt, resetTrack.pauseMask
            )
        )
        assertEquals(
            "After MANUAL_RESET, shoe must retain uncapped cold-start convergence to 1.055",
            1.055,
            equipRepo.getFootPodShoeCalibrationFactor(podId, sauconyId)!!.calibrationFactor,
            0.005
        )
    }
}
