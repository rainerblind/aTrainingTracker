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

package com.atrainingtracker.trainingtracker.repositories

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.location.Location
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.ClockTickSnapshot
import com.atrainingtracker.banalservice.devices.DeviceManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.MyDevice
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.odometry.RawFootPodDistanceProvider
import com.atrainingtracker.banalservice.odometry.SmoothedAltitudeSlopePoint
import com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.SensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.tpms.ItpmsLocationBridge
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.ActiveDevicesDbHelper
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.ErtsPostWorkoutRecomputer
import com.atrainingtracker.trainingtracker.database.FootPodCalibrationSource
import com.atrainingtracker.trainingtracker.database.FootPodPostWorkoutCalibrator
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import kotlin.math.abs

/**
 * Behavioral unit & integration verification of [FootPodCalibrationSessionCoordinator],
 * [ItpmsLocationBridge] foot pod pre-wheel routing, and the [PostWorkoutFinalizer] flush ->
 * [FootPodPostWorkoutCalibrator] ERTS interplay (`REQ-SEN-044.2`, `TST-SEN-044.2`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FootPodCalibrationSessionCoordinatorTest {

    private lateinit var context: Context
    private lateinit var samplesDb: SQLiteDatabase
    private val broadcasts = mutableListOf<Pair<Long, Double>>()
    private var wallClockMs = 1_760_000_000_000L

    private class FakeRunSpeedPod(
        context: Context,
        private val podId: Long,
        var rawDistanceMeters: Double = 0.0,
        var cadenceSpm: Double = 174.0,
        var activeFactor: Double = 1.0
    ) : MyDevice(context, mockk(relaxed = true), DeviceType.RUN_SPEED), RawFootPodDistanceProvider {
        private val cadenceSensor: MySensor<Double> = mockk(relaxed = true) {
            every { value } answers { cadenceSpm }
        }

        override fun getDeviceId(): Long = podId
        override fun addSensors() = Unit
        override fun shutDown() = Unit
        override fun getSensor(sensorType: SensorType): MySensor<*>? =
            if (sensorType == SensorType.CADENCE) cadenceSensor else null

        override fun getRawCumulativeDistanceMeters(): Double = rawDistanceMeters
        override fun getActiveCalibrationFactor(): Double = activeFactor
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        resetAll()
        samplesDb = SQLiteDatabase.create(null)
    }

    @After
    fun tearDown() {
        if (samplesDb.isOpen) samplesDb.close()
        resetAll()
        unmockkAll()
    }

    private fun resetAll() {
        broadcasts.clear()
        wallClockMs = 1_760_000_000_000L
        ItpmsLocationBridge.resetForTesting()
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

    private fun configureCoordinator(): FootPodCalibrationSessionCoordinator {
        val coordinator = FootPodCalibrationSessionCoordinator.getInstance(context)
        coordinator.ioDispatcher = UnconfinedTestDispatcher()
        coordinator.clockMsProvider = { wallClockMs }
        coordinator.broadcastDispatcher = { _, intent: Intent ->
            if (intent.action == BANALService.CALIBRATION_FACTOR_CHANGED) {
                broadcasts.add(
                    intent.getLongExtra(BANALService.DEVICE_ID, -1L) to
                        intent.getDoubleExtra(BANALService.CALIBRATION_FACTOR, Double.NaN)
                )
            }
        }
        return coordinator
    }

    private fun feedStraightRun(
        coordinator: FootPodCalibrationSessionCoordinator,
        pod: FakeRunSpeedPod,
        trueFactor: Double,
        durationSec: Int,
        speedMps: Double = 3.6,
        accuracyM: Double = 3.0,
        startMonoMs: Long = 10_000L,
        startLat: Double = 48.1000
    ): Double {
        val metersPerDegLat = 111_132.0
        var lat = startLat
        val lon = 11.5000
        for (sec in 0..durationSec) {
            if (sec > 0) {
                lat += speedMps / metersPerDegLat
                pod.rawDistanceMeters += speedMps / trueFactor
            }
            wallClockMs += 1_000L
            coordinator.onRawGnssSample(
                runSpeedDevices = listOf(pod),
                latitude = lat,
                longitude = lon,
                accuracyMeters = accuracyM,
                speedMps = speedMps,
                altitudeMeters = 500.0,
                yawRateRadPerSec = 0.0,
                bearingDeg = 0.0,
                timestampMonoMs = startMonoMs + sec * 1_000L
            )
        }
        return lat
    }

    @Test
    @Tst("TST-SEN-044.2")
    fun onRawGnssSample_hydratesConvergesPersistsOnlineGnssAndBroadcasts_forUniqueShoeScope() {
        val devicesDb = DevicesDatabaseManager.getInstance(context)
        val equipRepo = EquipmentRepository.getInstance(context)
        val coordinator = configureCoordinator()

        val podId = devicesDb.insertNewBluetoothDeviceIntoDB(
            DeviceType.RUN_SPEED, "AA:BB:CC:DD:04:01", "Stryd Live Shoe", "Stryd", 90, true
        )
        devicesDb.setCalibrationFactor(podId, 1.000)
        devicesDb.setFootPodAutoCalibrateEnabled(podId, true)
        val shoeId = equipRepo.addEquipment("Pegasus Live", 0, listOf(podId))
        val pod = FakeRunSpeedPod(context, podId)

        // First sample hydrates asynchronously (immediate on UnconfinedTestDispatcher); subsequent run converges
        feedStraightRun(coordinator, pod, trueFactor = 1.045, durationSec = 300)

        val shoeFactor = equipRepo.getFootPodShoeCalibrationFactor(podId, shoeId)
        assertNotNull("Converged online GNSS must persist active shoe factor", shoeFactor)
        assertEquals(1.045, shoeFactor!!.calibrationFactor, 0.005)
        assertEquals(FootPodCalibrationSource.ONLINE_GNSS, shoeFactor.source)

        val history = equipRepo.getFootPodCalibrationHistoryForEquipment(shoeId)
        assertTrue("ONLINE_GNSS history row must be recorded for shoe", history.any { it.source == FootPodCalibrationSource.ONLINE_GNSS })

        assertTrue(
            "CALIBRATION_FACTOR_CHANGED broadcast must be dispatched with converged factor",
            broadcasts.any { it.first == podId && abs(it.second - 1.045) < 0.005 }
        )
        // Sensor-level Devices.db fallback must NOT be clobbered when unique shoe scope is active
        assertEquals(1.000, devicesDb.getCalibrationFactor(podId), 1e-6)
    }

    @Test
    @Tst("TST-SEN-044.2")
    fun onRawGnssSample_withZeroOrMultipleShoes_persistsToSensorFallbackAndNullEquipmentHistory() {
        val devicesDb = DevicesDatabaseManager.getInstance(context)
        val equipRepo = EquipmentRepository.getInstance(context)
        val coordinator = configureCoordinator()

        // Pod with 2 linked active RUN shoes -> ambiguous multi-shoe falls back to sensor Devices.db scope
        val podId = devicesDb.insertNewBluetoothDeviceIntoDB(
            DeviceType.RUN_SPEED, "AA:BB:CC:DD:04:02", "Stryd Multi Live", "Stryd", 90, true
        )
        devicesDb.setCalibrationFactor(podId, 1.000)
        devicesDb.setFootPodAutoCalibrateEnabled(podId, true)
        val shoeA = equipRepo.addEquipment("Shoe One", 0, listOf(podId))
        val shoeB = equipRepo.addEquipment("Shoe Two", 0, listOf(podId))
        val pod = FakeRunSpeedPod(context, podId)

        feedStraightRun(coordinator, pod, trueFactor = 0.955, durationSec = 300)

        assertEquals(0.955, devicesDb.getCalibrationFactor(podId), 0.005)
        assertNull(equipRepo.getFootPodShoeCalibrationFactor(podId, shoeA))
        assertNull(equipRepo.getFootPodShoeCalibrationFactor(podId, shoeB))

        val fallbackHistory = equipRepo.getFootPodFallbackHistoryForDevice(podId)
        assertTrue(fallbackHistory.any { it.equipmentId == null && it.source == FootPodCalibrationSource.ONLINE_GNSS })
        assertTrue(broadcasts.any { it.first == podId && abs(it.second - 0.955) < 0.005 })
    }

    @Test
    @Tst("TST-SEN-044.2")
    fun onRawGnssSample_autoCalibrateOff_blocksAllOnlinePersistenceAndFlush() {
        val devicesDb = DevicesDatabaseManager.getInstance(context)
        val equipRepo = EquipmentRepository.getInstance(context)
        val coordinator = configureCoordinator()

        val podId = devicesDb.insertNewBluetoothDeviceIntoDB(
            DeviceType.RUN_SPEED, "AA:BB:CC:DD:04:03", "Stryd Off Live", "Stryd", 90, true
        )
        devicesDb.setCalibrationFactor(podId, 1.000)
        devicesDb.setFootPodAutoCalibrateEnabled(podId, false)
        val shoeId = equipRepo.addEquipment("Manual Shoe", 0, listOf(podId))
        val pod = FakeRunSpeedPod(context, podId)

        feedStraightRun(coordinator, pod, trueFactor = 1.060, durationSec = 300)

        assertNull(equipRepo.getFootPodShoeCalibrationFactor(podId, shoeId))
        assertTrue(equipRepo.getFootPodCalibrationHistoryForDevice(podId).isEmpty())
        assertEquals(1.000, devicesDb.getCalibrationFactor(podId), 1e-6)
        assertEquals(0, coordinator.flushConvergedOnWorkoutEnd(workoutId = 55L, workoutEquipmentId = shoeId))
        assertTrue(
            "Auto-Calibrate OFF must never broadcast an online factor update",
            broadcasts.none { it.first == podId && abs(it.second - 1.060) < 0.02 }
        )
    }

    @Test
    @Tst("TST-SEN-044.2")
    fun onNonTrackingMode_pausedBreaksSegment_readyClearsDeviceStatesAndRehydrates() {
        val devicesDb = DevicesDatabaseManager.getInstance(context)
        val equipRepo = EquipmentRepository.getInstance(context)
        val coordinator = configureCoordinator()

        val podId = devicesDb.insertNewBluetoothDeviceIntoDB(
            DeviceType.RUN_SPEED, "AA:BB:CC:DD:04:04", "Stryd Lifecycle", "Stryd", 90, true
        )
        devicesDb.setCalibrationFactor(podId, 1.000)
        devicesDb.setFootPodAutoCalibrateEnabled(podId, true)
        val shoeId = equipRepo.addEquipment("Lifecycle Shoe", 0, listOf(podId))
        val pod = FakeRunSpeedPod(context, podId)

        // Hydrate and feed 36m (< 45m threshold) with bad ratio, then PAUSED breaks the pending segment
        val latAfterShort = feedStraightRun(
            coordinator, pod, trueFactor = 1.250, durationSec = 10, startMonoMs = 10_000L
        )
        coordinator.onNonTrackingMode(TrackingMode.PAUSED)

        // Now run with trueFactor = 1.003 (small delta in [1e-4, 0.005): converges without mid-run persist!)
        feedStraightRun(
            coordinator, pod, trueFactor = 1.003, durationSec = 300, startMonoMs = 30_000L, startLat = latAfterShort
        )
        // Because PAUSED discarded the 1.250 segment, no mid-run persist happened
        assertNull(equipRepo.getFootPodShoeCalibrationFactor(podId, shoeId))

        // READY clears deviceStates -> subsequent flushConvergedOnWorkoutEnd must return 0!
        coordinator.onNonTrackingMode(TrackingMode.READY)
        assertEquals(
            "onNonTrackingMode(READY) must clear deviceStates so workout-end flush finds nothing",
            0,
            coordinator.flushConvergedOnWorkoutEnd(workoutId = 88L, workoutEquipmentId = shoeId)
        )

        // Disable Auto-Calibrate in DB and verify next sample after READY triggers fresh hydration
        devicesDb.setFootPodAutoCalibrateEnabled(podId, false)
        feedStraightRun(coordinator, pod, trueFactor = 1.060, durationSec = 300, startMonoMs = 400_000L)
        assertNull("Re-hydrated state after READY must respect Auto-Calibrate = OFF", equipRepo.getFootPodShoeCalibrationFactor(podId, shoeId))
    }

    @Test
    @Tst("TST-SEN-044.2")
    fun flushConvergedOnWorkoutEnd_thenPostWorkoutErts_refinesActiveShoeAndFallbackWithoutStaleDrop() {
        val devicesDb = DevicesDatabaseManager.getInstance(context)
        val equipRepo = EquipmentRepository.getInstance(context)
        val activeDb = ActiveDevicesDbHelper.getInstance(context)
        val coordinator = configureCoordinator()
        val ertsBroadcasts = mutableListOf<Pair<Long, Double>>()
        FootPodPostWorkoutCalibrator.broadcastDispatcher = { _, intent ->
            if (intent.action == BANALService.CALIBRATION_FACTOR_CHANGED) {
                ertsBroadcasts.add(
                    intent.getLongExtra(BANALService.DEVICE_ID, -1L) to
                        intent.getDoubleExtra(BANALService.CALIBRATION_FACTOR, Double.NaN)
                )
            }
        }

        // 1. Live run on fallback scope (0 shoes, fresh Devices.db = 1.000, empty history)
        // True live online ratio = 1.003 -> converges with unpersisted delta in [1e-4, 0.005)
        val podId = devicesDb.insertNewBluetoothDeviceIntoDB(
            DeviceType.RUN_SPEED, "AA:BB:CC:DD:04:05", "Stryd Flush ERTS", "Stryd", 90, true
        )
        devicesDb.setCalibrationFactor(podId, 1.000)
        devicesDb.setFootPodAutoCalibrateEnabled(podId, true)
        val pod = FakeRunSpeedPod(context, podId)
        val workoutStartMs = 1_760_000_000_000L
        wallClockMs = workoutStartMs
        feedStraightRun(coordinator, pod, trueFactor = 1.003, durationSec = 300)
        val workoutEndMs = workoutStartMs + 300_000L

        // Simulate PostWorkoutFinalizer flush at ts = now > workoutEndMs (updates Devices.db from 1.000 -> ~1.003)
        val workoutId = 301L
        activeDb.addActiveDevice(workoutId, podId)
        val flushTs = workoutEndMs + 3_000L
        val flushedCount = coordinator.flushConvergedOnWorkoutEnd(
            workoutId = workoutId,
            workoutEquipmentId = null,
            timestampMs = flushTs
        )
        assertEquals(1, flushedCount)
        assertEquals(1.003, devicesDb.getCalibrationFactor(podId), 0.002)
        assertEquals(1.000, coordinator.getWorkoutInitialLiveFactor(workoutId, podId)!!, 1e-6)

        // 2. Now ERTS post-workout runs with clean smoothed track (true factor = 1.040, live applied = 1.000)
        val tableName = "WorkoutSamples_flush_erts"
        samplesDb.execSQL(
            "CREATE TABLE $tableName (_id INTEGER PRIMARY KEY AUTOINCREMENT, DISTANCE_m REAL, " +
                "\"DISTANCE_m (Stryd Flush ERTS)\" REAL, \"SPEED_mps (Stryd Flush ERTS)\" REAL, \"CADENCE (Stryd Flush ERTS)\" REAL)"
        )
        val metersPerDegLat = 111_132.0
        val speedMps = 3.6
        val durationSec = 300
        val rawRows = ArrayList<ErtsPostWorkoutRecomputer.RawSampleRow>(durationSec + 1)
        val odom = ArrayList<SmoothedOdometryPoint>(durationSec + 1)
        val alt = ArrayList<SmoothedAltitudeSlopePoint>(durationSec + 1)
        var lat = 48.1
        var gpsDist = 0.0
        var podDist = 0.0
        for (sec in 0..durationSec) {
            val ts = workoutStartMs + sec * 1_000L
            if (sec > 0) {
                lat += speedMps / metersPerDegLat
                gpsDist += speedMps
                podDist += (speedMps / 1.040) * 1.000 // live applied factor was 1.000
            }
            val cv = ContentValues().apply {
                put("DISTANCE_m", gpsDist)
                put("\"DISTANCE_m (Stryd Flush ERTS)\"", podDist)
                put("\"SPEED_mps (Stryd Flush ERTS)\"", speedMps / 1.040)
                put("\"CADENCE (Stryd Flush ERTS)\"", 174.0)
            }
            val rowId = samplesDb.insert(tableName, null, cv)
            rawRows.add(
                ErtsPostWorkoutRecomputer.RawSampleRow(
                    rowId, ts, lat, 11.5, speedMps, 0.0, 6.0, 0.0, 500.0, 500.0, null, gpsDist, 1L
                )
            )
            odom.add(
                SmoothedOdometryPoint(
                    ts, 0.0, gpsDist, speedMps, 0.0, 0.0, lat, 11.5, 0.0, if (sec == 0) 0.0 else speedMps
                )
            )
            alt.add(SmoothedAltitudeSlopePoint(ts, 500.0, 0.0, 0.0, 0.0, 0.0))
        }

        val ertsUpdated = FootPodPostWorkoutCalibrator.calibratePostWorkout(
            context = context,
            workoutId = workoutId,
            samplesDb = samplesDb,
            tableName = tableName,
            rawRows = rawRows,
            smoothedOdometry = odom,
            smoothedAltitude = alt,
            pauseMask = BooleanArray(durationSec + 1)
        )
        assertEquals(1, ertsUpdated)
        assertEquals(
            "ERTS after own-workout online flush must refine Devices.db to true 1.040 (not drop or double-scale)",
            1.040,
            devicesDb.getCalibrationFactor(podId),
            0.005
        )
        assertTrue(ertsBroadcasts.any { it.first == podId && abs(it.second - 1.040) < 0.005 })
        val fallbackHistory = equipRepo.getFootPodFallbackHistoryForDevice(podId)
        assertEquals(2, fallbackHistory.size)
        assertEquals(FootPodCalibrationSource.ONLINE_GNSS, fallbackHistory[0].source)
        assertEquals(FootPodCalibrationSource.POST_WORKOUT_ERTS, fallbackHistory[1].source)
    }

    @Test
    @Tst("TST-SEN-044.2")
    fun itpmsLocationBridge_routesFootPodBeforeWheelEarlyReturn_andRespectsTrackingAndIndoorGuards() {
        val devicesDb = DevicesDatabaseManager.getInstance(context)
        val equipRepo = EquipmentRepository.getInstance(context)
        val coordinator = configureCoordinator()

        val podId = devicesDb.insertNewBluetoothDeviceIntoDB(
            DeviceType.RUN_SPEED, "AA:BB:CC:DD:04:06", "Stryd Bridge", "Stryd", 90, true
        )
        devicesDb.setCalibrationFactor(podId, 1.000)
        devicesDb.setFootPodAutoCalibrateEnabled(podId, true)
        val shoeId = equipRepo.addEquipment("Bridge Shoe", 0, listOf(podId))
        val pod = FakeRunSpeedPod(context, podId)

        var currentMode = TrackingMode.TRACKING
        var indoorMode = false
        val mockDm = mockk<DeviceManager>(relaxed = true) {
            // Only RUN_SPEED pod active, ZERO bike wheel devices!
            every { activeDevicesIncludingSpeedAndLocationDevices } returns listOf(pod)
        }
        mockkStatic(BANALService::class)
        mockkStatic(TrainingApplication::class)
        every { BANALService.getDeviceManager() } returns mockDm
        every { BANALService.isStaticIndoorMode() } answers { indoorMode }
        every { BANALService.getServiceContext() } returns context
        every { TrainingApplication.getTrackingMode() } answers { currentMode }

        var monoMs = 50_000L
        ItpmsLocationBridge.monotonicClockMsProvider = { monoMs }

        fun makeGnssLocation(lat: Double, lon: Double, speedMps: Float, elapsedMs: Long): Location =
            Location("gps").apply {
                latitude = lat
                longitude = lon
                accuracy = 3.0f
                speed = speedMps
                altitude = 500.0
                // Omit bearing intentionally to verify nullable bearing course-fallback path
                elapsedRealtimeNanos = elapsedMs * 1_000_000L
            }

        // 1. Indoor mode == true must NOT feed samples to coordinator
        indoorMode = true
        var lat = 48.2000
        for (sec in 0..20) {
            monoMs = 50_000L + sec * 1_000L
            pod.rawDistanceMeters += 3.6 / 1.050
            lat += 3.6 / 111_132.0
            ItpmsLocationBridge.onRawGnssLocation(context, makeGnssLocation(lat, 11.5, 3.6f, monoMs))
        }
        assertNull(equipRepo.getFootPodShoeCalibrationFactor(podId, shoeId))

        // 2. Outdoor TRACKING with zero bike wheels must route to FootPodCalibrationSessionCoordinator & converge!
        indoorMode = false
        for (sec in 0..300) {
            monoMs = 100_000L + sec * 1_000L
            if (sec > 0) {
                lat += 3.6 / 111_132.0
                pod.rawDistanceMeters += 3.6 / 1.050
            }
            wallClockMs += 1_000L
            ItpmsLocationBridge.onRawGnssLocation(context, makeGnssLocation(lat, 11.5, 3.6f, monoMs))
        }
        val converged = equipRepo.getFootPodShoeCalibrationFactor(podId, shoeId)
        assertNotNull("ItpmsLocationBridge must dispatch RUN_SPEED GNSS even with 0 bike wheels", converged)
        assertEquals(1.050, converged!!.calibrationFactor, 0.005)
        assertEquals(FootPodCalibrationSource.ONLINE_GNSS, converged.source)

        // 3. onClockTick with READY forwards to coordinator.onNonTrackingMode(READY), clearing deviceStates
        currentMode = TrackingMode.READY
        val mockService = mockk<BANALService>(relaxed = true)
        val mockSnapshot = mockk<ClockTickSnapshot>(relaxed = true) {
            every { tickElapsedRealtimeMs } returns monoMs + 1_000L
        }
        ItpmsLocationBridge.onClockTick(mockService, mockSnapshot)
        assertEquals(0, coordinator.flushConvergedOnWorkoutEnd(workoutId = 404L, workoutEquipmentId = shoeId))
    }

    @Test
    @Tst("TST-SEN-047.2")
    fun onlineBodyMountedCarriageModes_suppressImuYawSwayAndPersist_whileBikeHandlebarEnforcesImuYaw() {
        // 1. Verify PhoneCarriageMode.isRigidChassisMount() contract across all 9 enum constants
        assertTrue(PhoneCarriageMode.BIKE_HANDLEBAR.isRigidChassisMount())
        for (mode in PhoneCarriageMode.entries) {
            if (mode != PhoneCarriageMode.BIKE_HANDLEBAR) {
                assertFalse("$mode must NOT be classified as a rigid chassis mount", mode.isRigidChassisMount())
            }
        }

        val devicesDb = DevicesDatabaseManager.getInstance(context)
        val equipRepo = EquipmentRepository.getInstance(context)
        val metersPerDegLat = 111_132.0

        // 2. All body-mounted & pre-convergence modes must converge despite 3..10 deg/s waist/body IMU yaw sway
        val bodyModes = listOf(
            PhoneCarriageMode.RUN_WAIST_HIP,
            PhoneCarriageMode.RUN_BICEP_ARM,
            PhoneCarriageMode.RUN_HANDHELD,
            PhoneCarriageMode.BIKE_FRONT_POCKET,
            PhoneCarriageMode.UNKNOWN
        )
        bodyModes.forEachIndexed { idx, mode ->
            val coordinator = configureCoordinator()
            val podId = devicesDb.insertNewBluetoothDeviceIntoDB(
                DeviceType.RUN_SPEED, "AA:BB:CC:DD:47:0$idx", "BodyPod $mode", "Garmin", 90, true
            )
            devicesDb.setCalibrationFactor(podId, 1.000)
            devicesDb.setFootPodAutoCalibrateEnabled(podId, true)
            val shoeId = equipRepo.addEquipment("Trail Shoe $mode", 0, listOf(podId))
            val pod = FakeRunSpeedPod(context, podId)

            var lat = 48.1000
            for (sec in 0..360) {
                if (sec > 0) {
                    lat += 3.6 / metersPerDegLat
                    pod.rawDistanceMeters += 3.6 / 1.045
                }
                wallClockMs += 1_000L
                // Realistic 3..10 deg/s stride pelvic sway (well above 4 deg/s gate)
                val swayDegPerSec = if (sec % 2 == 0) 7.5 else -6.5
                coordinator.onRawGnssSample(
                    runSpeedDevices = listOf(pod), latitude = lat, longitude = 11.5, accuracyMeters = 3.0,
                    speedMps = 3.6, altitudeMeters = 500.0, yawRateRadPerSec = Math.toRadians(swayDegPerSec),
                    bearingDeg = 0.0, timestampMonoMs = 10_000L + sec * 1_000L, carriageMode = mode
                )
            }
            val factor = equipRepo.getFootPodShoeCalibrationFactor(podId, shoeId)
            assertNotNull("$mode must suppress body IMU yaw sway and persist ONLINE_GNSS factor", factor)
            assertEquals(1.045, factor!!.calibrationFactor, 0.005)
            assertEquals(FootPodCalibrationSource.ONLINE_GNSS, factor.source)
            assertTrue(
                "$mode must record ONLINE_GNSS row in FootPodCalibrationHistory",
                equipRepo.getFootPodCalibrationHistoryForEquipment(shoeId).any {
                    it.source == FootPodCalibrationSource.ONLINE_GNSS
                }
            )
            FootPodCalibrationSessionCoordinator.resetForTesting()
        }

        // 3. Rigid BIKE_HANDLEBAR mount MUST still enforce IMU yaw rate gate and block persistence under 7.5 deg/s yaw
        val handlebarCoord = configureCoordinator()
        val hbPodId = devicesDb.insertNewBluetoothDeviceIntoDB(
            DeviceType.RUN_SPEED, "AA:BB:CC:DD:47:99", "HandlebarPod", "Garmin", 90, true
        )
        devicesDb.setCalibrationFactor(hbPodId, 1.000)
        devicesDb.setFootPodAutoCalibrateEnabled(hbPodId, true)
        val hbShoeId = equipRepo.addEquipment("Handlebar Shoe", 0, listOf(hbPodId))
        val hbPod = FakeRunSpeedPod(context, hbPodId)

        var lat = 48.1000
        for (sec in 0..360) {
            if (sec > 0) {
                lat += 3.6 / metersPerDegLat
                hbPod.rawDistanceMeters += 3.6 / 1.045
            }
            wallClockMs += 1_000L
            handlebarCoord.onRawGnssSample(
                runSpeedDevices = listOf(hbPod), latitude = lat, longitude = 11.5, accuracyMeters = 3.0,
                speedMps = 3.6, altitudeMeters = 500.0, yawRateRadPerSec = Math.toRadians(7.5),
                bearingDeg = 0.0, timestampMonoMs = 10_000L + sec * 1_000L,
                carriageMode = PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }
        assertNull(
            "Rigid BIKE_HANDLEBAR must retain IMU yaw gate and reject 7.5 deg/s yaw",
            equipRepo.getFootPodShoeCalibrationFactor(hbPodId, hbShoeId)
        )
        assertTrue(equipRepo.getFootPodCalibrationHistoryForEquipment(hbShoeId).isEmpty())
    }

    @Test
    @Tst("TST-SEN-047.2")
    fun itpmsLocationBridge_readsLiveCarriageModeSensor_suppressesWaistYawAndEnforcesHandlebarYaw() {
        val devicesDb = DevicesDatabaseManager.getInstance(context)
        val equipRepo = EquipmentRepository.getInstance(context)
        configureCoordinator()

        val podId = devicesDb.insertNewBluetoothDeviceIntoDB(
            DeviceType.RUN_SPEED, "AA:BB:CC:DD:47:50", "Run Pod 1", "Garmin", 90, true
        )
        devicesDb.setCalibrationFactor(podId, 1.000)
        devicesDb.setFootPodAutoCalibrateEnabled(podId, true)
        val shoeId = equipRepo.addEquipment("Saucony Trail", 0, listOf(podId))
        val pod = FakeRunSpeedPod(context, podId)

        var activeCarriageCode = PhoneCarriageMode.RUN_WAIST_HIP.code
        val yawData = mockk<SensorData<Double>>(relaxed = true) {
            every { value } returns Math.toRadians(8.0) // 8 deg/s body pelvic sway (> 4 deg/s!)
        }
        val carriageData = mockk<SensorData<Int>>(relaxed = true) {
            every { value } answers { activeCarriageCode }
        }
        val mockDm = mockk<DeviceManager>(relaxed = true) {
            every { activeDevicesIncludingSpeedAndLocationDevices } returns listOf(pod)
        }
        mockkStatic(BANALService::class)
        mockkStatic(TrainingApplication::class)
        every { BANALService.getDeviceManager() } returns mockDm
        every { BANALService.isStaticIndoorMode() } returns false
        every { BANALService.getServiceContext() } returns context
        every { BANALService.getActiveSensorData(SensorType.WORLD_YAW_RATE_radps) } returns yawData
        every { BANALService.getActiveSensorData(SensorType.ACTIVITY_AND_CARRIAGE_MODE) } returns carriageData
        every { TrainingApplication.getTrackingMode() } returns TrackingMode.TRACKING

        var monoMs = 50_000L
        ItpmsLocationBridge.monotonicClockMsProvider = { monoMs }
        fun makeLoc(lat: Double, elapsedMs: Long): Location = Location("gps").apply {
            latitude = lat; longitude = 11.5; accuracy = 3.0f; speed = 3.6f; bearing = 0.0f
            altitude = 500.0; elapsedRealtimeNanos = elapsedMs * 1_000_000L
        }

        // First: BIKE_HANDLEBAR with 8 deg/s IMU yaw must NOT converge or persist
        activeCarriageCode = PhoneCarriageMode.BIKE_HANDLEBAR.code
        var lat = 48.2000
        for (sec in 0..360) {
            monoMs = 50_000L + sec * 1_000L
            if (sec > 0) { lat += 3.6 / 111_132.0; pod.rawDistanceMeters += 3.6 / 1.035 }
            wallClockMs += 1_000L
            ItpmsLocationBridge.onRawGnssLocation(context, makeLoc(lat, monoMs))
        }
        assertNull(
            "Bridge with BIKE_HANDLEBAR carriage mode must enforce IMU yaw gate",
            equipRepo.getFootPodShoeCalibrationFactor(podId, shoeId)
        )

        // Second: RUN_WAIST_HIP with same 8 deg/s IMU yaw must suppress body yaw and persist ONLINE_GNSS
        activeCarriageCode = PhoneCarriageMode.RUN_WAIST_HIP.code
        for (sec in 0..360) {
            monoMs = 500_000L + sec * 1_000L
            if (sec > 0) { lat += 3.6 / 111_132.0; pod.rawDistanceMeters += 3.6 / 1.035 }
            wallClockMs += 1_000L
            ItpmsLocationBridge.onRawGnssLocation(context, makeLoc(lat, monoMs))
        }
        val persisted = equipRepo.getFootPodShoeCalibrationFactor(podId, shoeId)
        assertNotNull("Bridge with RUN_WAIST_HIP carriage mode must suppress IMU yaw and persist", persisted)
        assertEquals(1.035, persisted!!.calibrationFactor, 0.005)
        assertEquals(FootPodCalibrationSource.ONLINE_GNSS, persisted.source)
    }
}
