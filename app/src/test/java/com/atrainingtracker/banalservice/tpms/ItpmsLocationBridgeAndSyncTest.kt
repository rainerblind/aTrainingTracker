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

package com.atrainingtracker.banalservice.tpms

import android.content.Context
import android.location.Location
import android.util.Log
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.devices.ClockTickSnapshot
import com.atrainingtracker.banalservice.devices.DeviceManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.MyDevice
import com.atrainingtracker.banalservice.devices.MyRemoteDevice
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.SensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import java.util.Random
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Behavioral unit & real-ride async replay tests for [WheelDistanceSynchronizer] and
 * [ItpmsLocationBridge] (`REQ-SEN-040.1`–`.3`, `TST-SEN-040.1`–`.3`, `ATT-10034`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ItpmsLocationBridgeAndSyncTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var mockContext: Context

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread(): Boolean = true
        })
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        mockContext = mockk(relaxed = true)
        every { mockContext.applicationContext } returns mockContext

        ItpmsLocationBridge.resetForTesting()
        BANALServiceRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)
        BANALServiceRepository.setDispatcherForTesting(testDispatcher)
    }

    @After
    fun tearDown() {
        ItpmsLocationBridge.resetForTesting()
        BANALServiceRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)
        ArchTaskExecutor.getInstance().setDelegate(null)
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun mockLocation(
        lat: Double, lon: Double, acc: Float, bearing: Float, speed: Float, elapsedMs: Long
    ): Location = mockk(relaxed = true) {
        every { latitude } returns lat
        every { longitude } returns lon
        every { hasAccuracy() } returns true
        every { accuracy } returns acc
        every { hasBearing() } returns true
        every { getBearing() } returns bearing
        every { hasSpeed() } returns true
        every { getSpeed() } returns speed
        every { hasAltitude() } returns true
        every { altitude } returns 500.0
        every { elapsedRealtimeNanos } returns elapsedMs * 1_000_000L
    }

    private fun mockWheelDevice(
        deviceId: Long,
        type: DeviceType,
        calibrationMeters: Double = 2.100,
        distanceValue: Double? = 0.0,
        speedValue: Double? = 8.0
    ): MyRemoteDevice {
        val dev = mockk<MyRemoteDevice>(relaxed = true)
        val distSensor = mockk<MySensor<Double>>(relaxed = true)
        val spdSensor = mockk<MySensor<Double>>(relaxed = true)
        every { distSensor.value } returns distanceValue
        every { spdSensor.value } returns speedValue
        every { dev.deviceId } returns deviceId
        every { dev.deviceType } returns type
        every { dev.calibrationFactor } returns calibrationMeters
        every { dev.getSensor(SensorType.DISTANCE_m) } returns if (distanceValue != null) distSensor else null
        every { dev.getSensor(SensorType.SPEED_mps) } returns if (speedValue != null) spdSensor else null
        return dev
    }

    // REQ-SEN-040.2 / TST-SEN-040.2
    @Test
    @Tst("TST-SEN-040.2")
    fun testWheelDistanceSynchronizer_bracketedInterpolationNoExtrapolationAndBackwardJumpReset_tstSen040_2() {
        val sync = WheelDistanceSynchronizer()
        val sensorId = 501L

        assertFalse(sync.recordWheelDistance(sensorId, 10.0, 1_000L))
        assertNull("Single sample must not extrapolate", sync.interpolateAt(sensorId, 1_500L))
        assertEquals(10.0, sync.interpolateAt(sensorId, 1_000L)!!, 1e-9)

        assertFalse(sync.recordWheelDistance(sensorId, 18.0, 2_000L))
        assertEquals(14.0, sync.interpolateAt(sensorId, 1_500L)!!, 1e-6)
        assertEquals(12.0, sync.interpolateAt(sensorId, 1_250L)!!, 1e-6)
        assertNull("Target past latest timestamp must never extrapolate", sync.interpolateAt(sensorId, 2_001L))
        assertNull("Target before earliest timestamp must never extrapolate", sync.interpolateAt(sensorId, 999L))

        // Gap <= 5000 ms (3500 ms CYCPLUS burst) interpolates cleanly; gap > 5000 ms must reject interpolation
        assertFalse(sync.recordWheelDistance(sensorId, 50.0, 5_500L))
        assertEquals(31.7142857, sync.interpolateAt(sensorId, 3_500L)!!, 1e-4)
        assertFalse(sync.recordWheelDistance(sensorId, 90.0, 11_000L))
        assertNull("Span > 5000 ms must reject interpolation", sync.interpolateAt(sensorId, 8_000L))

        // Backward distance jump (accumulator reset) must clear previous slot and return true
        assertTrue("Backward distance jump must trigger reset", sync.recordWheelDistance(sensorId, 2.0, 12_000L))
        assertNull("Post-reset slot has single point and cannot interpolate older target", sync.interpolateAt(sensorId, 11_500L))
        assertEquals(2.0, sync.interpolateAt(sensorId, 12_000L)!!, 1e-9)

        sync.removeSensor(sensorId)
        assertNull(sync.interpolateAt(sensorId, 12_000L))
    }

    // REQ-SEN-040.3 / TST-SEN-040.3
    @Test
    @Tst("TST-SEN-040.3")
    fun testItpmsLocationBridge_bikePowerWheelCapableIncludedAndCrankOnlyExcluded_tstSen040_3() {
        val bikeSpeed = mockWheelDevice(10L, DeviceType.BIKE_SPEED, distanceValue = 12.0)
        val bikeSc = mockWheelDevice(11L, DeviceType.BIKE_SPEED_AND_CADENCE, distanceValue = 12.0)
        val wheelPower = mockWheelDevice(12L, DeviceType.BIKE_POWER, distanceValue = 12.0)
        val crankPower = mockWheelDevice(13L, DeviceType.BIKE_POWER, distanceValue = null)
        val hrm = mockWheelDevice(14L, DeviceType.HRM, distanceValue = 12.0)
        val attFused = mockk<MyDevice>(relaxed = true) { every { deviceType } returns DeviceType.ATT_FUSED }

        assertTrue("BIKE_SPEED must be eligible", ItpmsLocationBridge.isItpmsWheelDevice(bikeSpeed))
        assertTrue("BIKE_SPEED_AND_CADENCE must be eligible", ItpmsLocationBridge.isItpmsWheelDevice(bikeSc))
        assertTrue("Wheel-capable BIKE_POWER with numeric DISTANCE_m must be eligible", ItpmsLocationBridge.isItpmsWheelDevice(wheelPower))
        assertFalse("Crank-only BIKE_POWER without DISTANCE_m must be excluded", ItpmsLocationBridge.isItpmsWheelDevice(crankPower))
        assertFalse("HRM must be excluded", ItpmsLocationBridge.isItpmsWheelDevice(hrm))
        assertFalse("ATT_FUSED must be excluded", ItpmsLocationBridge.isItpmsWheelDevice(attFused))
        assertFalse("null device must be excluded", ItpmsLocationBridge.isItpmsWheelDevice(null))
    }

    // REQ-SEN-040.2 / TST-SEN-040.2
    @Test
    @Tst("TST-SEN-040.2")
    fun testItpmsLocationBridge_zeroColdInstantiationOnReadyOrEmptyWheelTicks_tstSen040_2() {
        val mockService = mockk<BANALService>(relaxed = true)
        val mockDm = mockk<DeviceManager>(relaxed = true)
        val snapshot = ClockTickSnapshot(1L, 1, 0, 0, 1, false, "12:00:00", "2026-12-03T12:00:00Z", 10_000L, 10_000L)

        mockkStatic(BANALService::class)
        mockkStatic(TrainingApplication::class)
        every { BANALService.getDeviceManager() } returns mockDm
        every { TrainingApplication.getTrackingMode() } returns TrackingMode.READY
        every { mockDm.activeDevicesIncludingSpeedAndLocationDevices } returns emptyList()

        assertNull(BANALServiceRepository.getExistingInstanceOrNull())
        ItpmsLocationBridge.onClockTick(mockService, snapshot)
        assertNull("READY tick must NEVER cold-instantiate BANALServiceRepository", BANALServiceRepository.getExistingInstanceOrNull())

        every { TrainingApplication.getTrackingMode() } returns TrackingMode.TRACKING
        ItpmsLocationBridge.onClockTick(mockService, snapshot)
        assertNull("TRACKING tick with zero wheel devices must NEVER cold-instantiate repository", BANALServiceRepository.getExistingInstanceOrNull())
    }

    // REQ-SEN-040.1, REQ-SEN-040.2 / TST-SEN-040.1, TST-SEN-040.2
    @Test
    @Tst("TST-SEN-040.1")
    fun testRealRideAsyncTelemetryReplay_pixel10PhaseJitterConvergesWithoutAnchorDropSpikes_tstSen040_1() {
        // Real-ride async replay modeled on Pixel 10 2026-12-03_060509.csv:
        // 2,351 m straight ride (~300 s @ 7.8 m/s), true tire circ = 2.155 m (calib = 2.100 m),
        // median raw GNSS acc = 5.61 m (4.2..9.4 m), +/-100..500 ms BLE vs GNSS phase jitter,
        // periodic 1-tick BLE stalls, +/-4.5 deg raw GPS bearing jitter, clean gyro < 0.8 deg/s,
        // AND duplicate GPS + AttFused pre-EKF raw Location forwarding (must deduplicate cleanly!).
        val sensorId = 701L
        val trueCirc = 2.155
        val wheelCalib = 2.100
        val speedMps = 7.8
        val metersPerDegLat = 111_194.92664455873
        val rng = Random(20261203L)

        var nowMonoMs = 100_000L
        ItpmsLocationBridge.monotonicClockMsProvider = { nowMonoMs }

        var liveWheelDist = 0.0
        val wheelDevice = mockk<MyRemoteDevice>(relaxed = true)
        val distSensor = mockk<MySensor<Double>>(relaxed = true)
        every { distSensor.value } answers { liveWheelDist }
        every { wheelDevice.deviceId } returns sensorId
        every { wheelDevice.deviceType } returns DeviceType.BIKE_SPEED
        every { wheelDevice.calibrationFactor } returns wheelCalib
        every { wheelDevice.getSensor(SensorType.DISTANCE_m) } returns distSensor

        val mockDm = mockk<DeviceManager>(relaxed = true)
        every { mockDm.activeDevicesIncludingSpeedAndLocationDevices } returns listOf(wheelDevice)
        every { mockDm.databaseIdsOfActiveRemoteDevices } returns listOf(sensorId)

        val yawSensorData = mockk<SensorData<Double>>(relaxed = true)
        every { yawSensorData.value } returns Math.toRadians(0.5) // clean straight-line gyro (< 3 deg/s)

        mockkStatic(BANALService::class)
        mockkStatic(TrainingApplication::class)
        every { BANALService.getDeviceManager() } returns mockDm
        every { BANALService.isStaticIndoorMode() } returns false
        every { BANALService.getServiceContext() } returns mockContext
        every { BANALService.getActiveSensorData(SensorType.WORLD_YAW_RATE_radps) } returns yawSensorData
        every { TrainingApplication.getTrackingMode() } returns TrackingMode.TRACKING

        val repo = BANALServiceRepository.getInstance(mockContext)
        repo.configureItpmsForTesting(loader = { 0.0 }, ioDispatcher = testDispatcher)

        val listener = ItpmsLocationBridge.createWheelMeasurementListener()
        var currentLat = 48.1000
        val startMonoMs = 100_000L

        // Helper mapping true elapsed seconds -> true distance & wheel reported distance
        fun wheelReportedDistAt(tSec: Double): Double = (tSec * speedMps / trueCirc) * wheelCalib
        fun latAt(tSec: Double): Double = currentLat + (tSec * speedMps) / metersPerDegLat

        // Seed initial wheel sample at t = -0.35 s so first GNSS fix at t = 0.0 s is bracketed once t = 0.65 s arrives
        nowMonoMs = startMonoMs - 350L
        liveWheelDist = 0.0
        listener.onWheelDistance(sensorId, liveWheelDist, 999_999_999L) // wall clock intentionally different!

        for (sec in 0..320) {
            // 1. GNSS fix epoch around sec (jitter +/- 120 ms), with raw GPS accuracy 4.2..9.4 m (median ~5.6 m)
            val gnssEpochMs = startMonoMs + sec * 1_000L + (rng.nextInt(241) - 120)
            val tGnssSec = (gnssEpochMs - startMonoMs) / 1000.0
            val acc = (5.61 + rng.nextGaussian() * 1.4).coerceIn(4.2, 9.4).toFloat()
            val noisyBearing = (rng.nextGaussian() * 4.5).toFloat() // +/-4.5 deg raw GPS jitter
            nowMonoMs = gnssEpochMs + 150L // typical Android GPS delivery latency

            val rawLoc = mockLocation(
                lat = latAt(tGnssSec),
                lon = 11.5000,
                acc = acc,
                bearing = noisyBearing,
                speed = speedMps.toFloat(),
                elapsedMs = gnssEpochMs
            )
            // Forward BOTH from SpeedAndLocationDevice (GPS) AND AttFusedHorizontalController (must dedup!)
            ItpmsLocationBridge.onRawGnssLocation(mockContext, rawLoc)
            ItpmsLocationBridge.onRawGnssLocation(mockContext, rawLoc)

            // 2. BLE wheel arrival with +/-100..450 ms phase offset; skip every 19th packet to simulate BLE stall
            if (sec % 19 != 5) {
                val bleArrivalMs = startMonoMs + sec * 1_000L + 300L + (rng.nextInt(301) - 150)
                val tBleSec = ((bleArrivalMs - startMonoMs) / 1000.0).coerceAtLeast(0.0)
                nowMonoMs = bleArrivalMs
                liveWheelDist = wheelReportedDistAt(tBleSec)
                listener.onWheelDistance(sensorId, liveWheelDist, 1_700_000_000_000L + bleArrivalMs)
            }
        }

        val est = repo.perDeviceItpmsEstimators[sensorId]
        assertNotNull("Estimator must be created via event-driven raw GNSS bridge without MainActivity binding", est)
        assertTrue(
            "Real-ride async GPS+BLE replay (median acc 5.61 m, phase jitter + BLE stalls) must lock startCircumferenceMeters (blocks=${est!!.calibrationBlockCount}, relCI=${est.calibrationCiRelativeHalfWidth})",
            est.isStartLocked
        )
        val relError = abs(est.startCircumferenceMeters - trueCirc) / trueCirc
        assertTrue(
            "Converged circumference ${est.startCircumferenceMeters} m must match true $trueCirc m within 0.20% (err=$relError)",
            relError <= 0.002
        )
    }

    // REQ-SEN-040.2 / TST-SEN-040.2: Strict-FIFO 6-fix/4.5s pending queue, 5s span & disconnect pruning without survivor stall
    @Test
    @Tst("TST-SEN-040.2")
    fun testMultiFixPendingQueueAndFiveSecondSpan_bracketsBurstDelayedFrontRearSensors_tstSen040_2() {
        val frontId = 31L
        val rearId = 30L
        var nowMonoMs = 10_000L
        ItpmsLocationBridge.monotonicClockMsProvider = { nowMonoMs }

        val frontDev = mockWheelDevice(frontId, DeviceType.BIKE_SPEED, calibrationMeters = 2.136, distanceValue = 0.0)
        val rearDev = mockWheelDevice(rearId, DeviceType.BIKE_SPEED, calibrationMeters = 2.136, distanceValue = 0.0)
        val mockDm = mockk<DeviceManager>(relaxed = true)
        every { mockDm.activeDevicesIncludingSpeedAndLocationDevices } returns listOf(frontDev, rearDev)
        every { mockDm.databaseIdsOfActiveRemoteDevices } returns listOf(frontId, rearId)

        mockkStatic(BANALService::class)
        mockkStatic(TrainingApplication::class)
        every { BANALService.getDeviceManager() } returns mockDm
        every { BANALService.isStaticIndoorMode() } returns false
        every { BANALService.getServiceContext() } returns mockContext
        every { BANALService.getActiveSensorData(SensorType.WORLD_YAW_RATE_radps) } returns null
        every { TrainingApplication.getTrackingMode() } returns TrackingMode.TRACKING

        val dispatched = mutableListOf<Pair<Long, Map<Long, Double>>>()
        val mockRepo = mockk<BANALServiceRepository>(relaxed = true)
        every {
            mockRepo.onRawGnssItpmsSample(any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            dispatched.add(arg<Long>(8) to arg<Map<Long, Double>>(1).toMap())
        }
        BANALServiceRepository.resetForTesting(mockRepo)

        // Seed both sensors at t=10_000 ms
        ItpmsLocationBridge.onWheelDistanceSample(frontId, 0.0, 10_000L)
        ItpmsLocationBridge.onWheelDistanceSample(rearId, 0.0, 10_000L)

        // Enqueue 3 GNSS fixes (11s, 12s, 13s) while front streams promptly but rear has a 3.5 s CYCPLUS burst gap!
        for (sec in 1..3) {
            nowMonoMs = 10_000L + sec * 1_000L
            ItpmsLocationBridge.onRawGnssLocation(
                mockContext,
                mockLocation(48.1 + sec * 0.0001, 11.5, 5.0f, 0f, 8.0f, nowMonoMs)
            )
            nowMonoMs += 200L
            ItpmsLocationBridge.onWheelDistanceSample(frontId, sec * 8.0, nowMonoMs)
        }
        assertTrue("Queued fixes must wait for delayed rear sensor rather than dropping/reordering", dispatched.isEmpty())

        // Rear burst arrives at t=13.5 s (span 3.5 s <= 5.0 s) -> ALL 3 queued fixes drain in strict FIFO chronological order with BOTH wheels!
        nowMonoMs = 13_500L
        ItpmsLocationBridge.onWheelDistanceSample(rearId, 28.0, 13_500L)
        assertEquals(listOf(11_000L, 12_000L, 13_000L), dispatched.map { it.first })
        assertTrue("Every drained fix must contain BOTH front & rear interpolated distances", dispatched.all { it.second.size == 2 })

        // Disconnect pruning: enqueue G14 & G15 with front bracketed at 15.2 s, then disconnect rear -> G14 & G15 drain IMMEDIATELY (no 4.5 s stall!)
        dispatched.clear()
        nowMonoMs = 14_000L
        ItpmsLocationBridge.onRawGnssLocation(mockContext, mockLocation(48.1004, 11.5, 5.0f, 0f, 8.0f, 14_000L))
        nowMonoMs = 15_000L
        ItpmsLocationBridge.onRawGnssLocation(mockContext, mockLocation(48.1005, 11.5, 5.0f, 0f, 8.0f, 15_000L))
        nowMonoMs = 15_200L
        ItpmsLocationBridge.onWheelDistanceSample(frontId, 40.0, 15_200L)
        assertTrue("Before rear disconnect, fixes wait on rear", dispatched.isEmpty())

        every { mockDm.activeDevicesIncludingSpeedAndLocationDevices } returns listOf(frontDev)
        ItpmsLocationBridge.onWheelSensorDisconnected(rearId)
        assertEquals("Pruning disconnected rear must drain surviving front fixes immediately in FIFO order", listOf(14_000L, 15_000L), dispatched.map { it.first })
        assertTrue(dispatched.all { it.second.containsKey(frontId) })
    }

    // REQ-SEN-040.1, .2, .6, .7 / TST-SEN-040.1: Real Pixel 10 att10630 GPS + reconstructed BLE CSC wheelEventTime 5-ride carry-over & 2026-12-19 handlebar burst replay
    @Test
    @Tst("TST-SEN-040.1")
    fun testRealPixel10Att10630AndHandlebarBurstReplay_convergesAndEliminatesFrontRearSlip_tstSen040_1() {
        val frontId = 31L
        val rearId = 30L
        val eqId = 13L
        val cal = 2.136

        // Part A: Authentic Pixel 10 att10630_2026-12-16_060629_compact.csv.gz GPS + reconstructed BLE CSC 1/1024 s wheelEventTime packets (5-ride carry-over)
        val rawStream = requireNotNull(
            javaClass.classLoader?.getResourceAsStream("fixtures/att10630_2026-12-16_060629_compact.csv.gz")
        ) { "Missing real Pixel 10 fixture att10630_2026-12-16_060629_compact.csv.gz" }
        val csvRows = java.util.zip.GZIPInputStream(rawStream).bufferedReader().useLines { lines ->
            val iter = lines.iterator()
            val header = iter.next().split(",")
            val idx = header.withIndex().associate { it.value.trim() to it.index }
            iter.asSequence().map { it.split(",") }.filter { cols ->
                cols.size >= header.size &&
                    cols[idx["lat"]!!].isNotBlank() &&
                    cols[idx["wfdist"]!!].isNotBlank() &&
                    cols[idx["wrdist"]!!].isNotBlank()
            }.map { cols ->
                mapOf(
                    "tt" to cols[idx["tt"]!!].toDouble(),
                    "lat" to cols[idx["lat"]!!].toDouble(),
                    "lon" to cols[idx["lon"]!!].toDouble(),
                    "acc" to cols[idx["acc"]!!].toDouble(),
                    "gspd" to cols[idx["gspd"]!!].toDouble(),
                    "gbrg" to cols[idx["gbrg"]!!].toDouble(),
                    "wfdist" to cols[idx["wfdist"]!!].toDouble(),
                    "wrdist" to cols[idx["wrdist"]!!].toDouble()
                )
            }.toList()
        }
        assertTrue("att10630 fixture must contain > 250 dual-wheel rows", csvRows.size > 250)

        var nowMonoMs = 100_000L
        ItpmsLocationBridge.monotonicClockMsProvider = { nowMonoMs }

        var liveFrontDist = 0.0
        var liveRearDist = 0.0
        val frontDev = mockWheelDevice(frontId, DeviceType.BIKE_SPEED, calibrationMeters = cal, distanceValue = 0.0)
        val rearDev = mockWheelDevice(rearId, DeviceType.BIKE_SPEED, calibrationMeters = cal, distanceValue = 0.0)
        val frontSensor = frontDev.getSensor(SensorType.DISTANCE_m)!!
        val rearSensor = rearDev.getSensor(SensorType.DISTANCE_m)!!
        every { frontSensor.value } answers { liveFrontDist }
        every { rearSensor.value } answers { liveRearDist }

        val mockDm = mockk<DeviceManager>(relaxed = true)
        every { mockDm.activeDevicesIncludingSpeedAndLocationDevices } returns listOf(frontDev, rearDev)
        every { mockDm.databaseIdsOfActiveRemoteDevices } returns listOf(frontId, rearId)

        mockkStatic(BANALService::class)
        mockkStatic(TrainingApplication::class)
        every { BANALService.getDeviceManager() } returns mockDm
        every { BANALService.isStaticIndoorMode() } returns false
        every { BANALService.getServiceContext() } returns mockContext
        every { BANALService.getActiveSensorData(SensorType.WORLD_YAW_RATE_radps) } returns null
        every { TrainingApplication.getTrackingMode() } returns TrackingMode.TRACKING

        val writtenBaselines = mutableMapOf<Long, Double>()
        val persistedHistory = mutableListOf<Triple<Long, com.atrainingtracker.trainingtracker.database.WheelPosition, Int>>()
        val bikeEq = com.atrainingtracker.trainingtracker.database.EquipmentDbHelper.EquipmentData(
            eqId, "Endurance", com.atrainingtracker.banalservice.BSportType.BIKE, 0, null, null, false
        )
        val mockEqRepo = mockk<EquipmentRepository>(relaxed = true)
        every { mockEqRepo.equipmentList } returns listOf(bikeEq)
        every { mockEqRepo.getDeviceIdsForEquipment(eqId) } returns listOf(frontId, rearId)
        every { mockEqRepo.getDeviceWheelPositionsForEquipment(eqId) } returns mapOf(
            frontId to com.atrainingtracker.trainingtracker.database.WheelPosition.FRONT,
            rearId to com.atrainingtracker.trainingtracker.database.WheelPosition.REAR
        )
        every { mockEqRepo.getWheelPosition(eqId, frontId) } returns com.atrainingtracker.trainingtracker.database.WheelPosition.FRONT
        every { mockEqRepo.getWheelPosition(eqId, rearId) } returns com.atrainingtracker.trainingtracker.database.WheelPosition.REAR
        every { mockEqRepo.addCircumferenceHistory(any(), any(), any(), any(), any()) } answers {
            persistedHistory.add(Triple(firstArg(), thirdArg(), arg(3)))
            persistedHistory.size.toLong()
        }
        EquipmentRepository.resetForTesting(mockEqRepo)

        val carryOver = mutableMapOf<Pair<Long, Long>, List<IndirectTpmsEstimator.CalibrationBlock>>()
        val repo = BANALServiceRepository.getInstance(mockContext)
        repo.configureItpmsForTesting(
            loader = { writtenBaselines[it] ?: 0.0 },
            ioDispatcher = testDispatcher,
            rawReader = { writtenBaselines[it] ?: 0.0 },
            writer = { id, m -> writtenBaselines[id] = m },
            historyReader = { emptyList() },
            carryOverReader = { d, e, _ -> carryOver[d to e].orEmpty() },
            carryOverWriter = { d, e, blocks, _ -> carryOver[d to e] = blocks },
            carryOverPairClearer = { d, e -> carryOver.remove(d to e) }
        )
        repo.simulateActiveEquipmentResolvedForTesting(eqId, listOf(frontId, rearId))

        // Deduplicate stale 1-Hz CSV logger GPS repeats (matching Android LocationManager fresh-fix delivery)
        val freshFixes = ArrayList<Map<String, Double>>(csvRows.size)
        for (row in csvRows) {
            val prev = freshFixes.lastOrNull()
            if (prev == null || row["lat"] != prev["lat"] || row["lon"] != prev["lon"]) freshFixes.add(row)
        }
        val trueFrontCirc = 2.142
        val trueRearCirc = 2.130

        // Replay 5 short commutes along real Pixel 10 att10630 GPS trajectory with reconstructed BLE CSC 1/1024 s wheelEventTime packets + 2.8 s CYCPLUS bursts
        var rideBaseMonoMs = 100_000L
        for (ride in 1..5) {
            ItpmsLocationBridge.resetSessionState()
            repo.onItpmsTrackingStartedForTesting()
            testDispatcher.scheduler.advanceUntilIdle()

            val cscFront = com.atrainingtracker.banalservice.devices.bluetooth_le.CscRevolutionTracker(1024)
            val cscRear = com.atrainingtracker.banalservice.devices.bluetooth_le.CscRevolutionTracker(1024)
            val listener = ItpmsLocationBridge.createWheelMeasurementListener()
            val t0 = freshFixes.first()["tt"]!!
            var truePathMeters = 0.0
            var prevFRevs = 0L; var prevRRevs = 0L
            liveFrontDist = 0.0; liveRearDist = 0.0

            // Seed initial BLE CSC baselines at true physical t0
            nowMonoMs = rideBaseMonoMs
            cscFront.processWheel(0L, 0L, cal, nowMonoMs)
            cscRear.processWheel(0L, 0L, cal, nowMonoMs)
            listener.onWheelDistance(frontId, 0.0, nowMonoMs, nowMonoMs)
            listener.onWheelDistance(rearId, 0.0, nowMonoMs, nowMonoMs)

            for ((rowIdx, row) in freshFixes.withIndex()) {
                val relSec = row["tt"]!! - t0
                val gnssTsMs = rideBaseMonoMs + (relSec * 1_000.0).toLong()
                if (rowIdx > 0) {
                    val prev = freshFixes[rowIdx - 1]
                    val dtPrev = row["tt"]!! - prev["tt"]!!
                    val stepMeters = com.atrainingtracker.trainingtracker.routes.GeoUtils.haversineDistanceMeters(
                        prev["lat"]!!, prev["lon"]!!, row["lat"]!!, row["lon"]!!
                    )
                    if (dtPrev in 0.5..7.0 && stepMeters.isFinite() && stepMeters in 0.0..45.0) {
                        truePathMeters += stepMeters
                    }
                }
                nowMonoMs = maxOf(nowMonoMs, gnssTsMs + 100L)
                ItpmsLocationBridge.onRawGnssLocation(
                    mockContext,
                    mockLocation(
                        lat = row["lat"]!!, lon = row["lon"]!!,
                        acc = row["acc"]!!.toFloat(), bearing = row["gbrg"]!!.toFloat(),
                        speed = row["gspd"]!!.toFloat(), elapsedMs = gnssTsMs
                    )
                )
                // Reconstruct physical wheel revolutions + 1/1024 s hardware wheelEventTime with authentic 2.8 s CYCPLUS BLE burst jitter
                val fRevs = kotlin.math.floor(truePathMeters / trueFrontCirc).toLong().coerceAtLeast(prevFRevs)
                val rRevs = kotlin.math.floor(truePathMeters / trueRearCirc).toLong().coerceAtLeast(prevRRevs)
                val hwTick = ((relSec * 1024.0).toLong()) and 0xFFFFL
                val bleDelayMs = if (rowIdx % 17 == 5) 2_800L else 120L
                val arrivalMonoMs = maxOf(nowMonoMs, gnssTsMs + bleDelayMs)
                if (fRevs > prevFRevs) {
                    nowMonoMs = arrivalMonoMs
                    val u = cscFront.processWheel(fRevs, hwTick, cal, nowMonoMs)
                    if (u.status == com.atrainingtracker.banalservice.devices.bluetooth_le.CscRevolutionTracker.WheelStatus.COMPUTED) {
                        liveFrontDist += u.deltaDistanceMeters
                        listener.onWheelDistance(frontId, liveFrontDist, nowMonoMs, u.eventTimestampMonoMs)
                    }
                    prevFRevs = fRevs
                }
                if (rRevs > prevRRevs) {
                    nowMonoMs = arrivalMonoMs
                    val u = cscRear.processWheel(rRevs, hwTick, cal, nowMonoMs)
                    if (u.status == com.atrainingtracker.banalservice.devices.bluetooth_le.CscRevolutionTracker.WheelStatus.COMPUTED) {
                        liveRearDist += u.deltaDistanceMeters
                        listener.onWheelDistance(rearId, liveRearDist, nowMonoMs, u.eventTimestampMonoMs)
                    }
                    prevRRevs = rRevs
                }
            }
            repo.clearBreadcrumbs()
            repo.persistConvergedCircumferences(equipmentId = eqId, timestampMs = rideBaseMonoMs + 600_000L)
            rideBaseMonoMs += 1_000_000L
            if (writtenBaselines.containsKey(frontId) && writtenBaselines.containsKey(rearId)) break
        }

        val diag = "written=$writtenBaselines carryOver=${carryOver.mapValues { it.value.size }} " +
            "frontBlocks=${carryOver[frontId to eqId]?.map { "%.4f".format(it.circumferenceMeters) }}"
        assertTrue("Front wheel must converge and persist baseline across att10630 carry-over rides ($diag)", writtenBaselines.containsKey(frontId))
        assertTrue("Rear wheel must converge and persist baseline across att10630 carry-over rides ($diag)", writtenBaselines.containsKey(rearId))
        assertTrue(
            "Front persisted baseline ${writtenBaselines[frontId]} must be within 0.6% of $trueFrontCirc",
            abs(writtenBaselines[frontId]!! - trueFrontCirc) / trueFrontCirc < 0.006
        )
        assertTrue(
            "Rear persisted baseline ${writtenBaselines[rearId]} must be within 0.6% of $trueRearCirc",
            abs(writtenBaselines[rearId]!! - trueRearCirc) / trueRearCirc < 0.006
        )
        assertTrue("WheelCircumferenceHistory must receive FRONT row", persistedHistory.any { it.second == com.atrainingtracker.trainingtracker.database.WheelPosition.FRONT })
        assertTrue("WheelCircumferenceHistory must receive REAR row", persistedHistory.any { it.second == com.atrainingtracker.trainingtracker.database.WheelPosition.REAR })

        // Part B: Modeled 2026-12-19_085437 handlebar ride (+/-5 deg/s yaw weave, noisy GNSS position jitter, staggered 3 s CYCPLUS bursts, acc ~ 6.1 m)
        val yawSensorData = mockk<SensorData<Double>>(relaxed = true)
        var currentYawRadps = 0.0
        every { yawSensorData.value } answers { currentYawRadps }
        every { BANALService.getActiveSensorData(SensorType.WORLD_YAW_RATE_radps) } returns yawSensorData

        ItpmsLocationBridge.resetSessionState()
        val frontOnlyEst = IndirectTpmsEstimator(baselineCircumferenceMeters = 0.0)
        val rearOnlyEst = IndirectTpmsEstimator(baselineCircumferenceMeters = 0.0)
        repo.perDeviceItpmsEstimators[frontId] = frontOnlyEst
        repo.perDeviceItpmsEstimators[rearId] = rearOnlyEst

        val cscF = com.atrainingtracker.banalservice.devices.bluetooth_le.CscRevolutionTracker(1024)
        val cscR = com.atrainingtracker.banalservice.devices.bluetooth_le.CscRevolutionTracker(1024)
        val bridgeListener = ItpmsLocationBridge.createWheelMeasurementListener()
        val rng = Random(20261219L)
        val speedMps = 6.8
        val metersPerDegLat = 111_194.92664455873
        val startMs = 9_000_000L
        var fCum = 0L; var rCum = 0L
        liveFrontDist = 0.0; liveRearDist = 0.0
        nowMonoMs = startMs
        cscF.processWheel(0L, 0L, cal, nowMonoMs); cscR.processWheel(0L, 0L, cal, nowMonoMs)
        bridgeListener.onWheelDistance(frontId, 0.0, nowMonoMs, nowMonoMs)
        bridgeListener.onWheelDistance(rearId, 0.0, nowMonoMs, nowMonoMs)

        for (sec in 1..600) {
            val tMs = startMs + sec * 1_000L
            currentYawRadps = Math.toRadians(if (sec % 2 == 0) 5.0 else -5.0)
            nowMonoMs = maxOf(nowMonoMs, tMs + 100L)
            val acc = (6.10 + rng.nextGaussian() * 0.8).coerceIn(4.5, 8.5).toFloat()
            val gnssPosJitterM = rng.nextGaussian() * 0.45
            ItpmsLocationBridge.onRawGnssLocation(
                mockContext,
                mockLocation(48.65 + (sec * speedMps + gnssPosJitterM) / metersPerDegLat, 9.05, acc, 0f, speedMps.toFloat(), tMs)
            )
            // Staggered 3 s CYCPLUS bursts on front (mod 19) and rear (mod 23) with authentic hardware event time t_N = N*cal/v
            val frontBurstHold = (sec % 19) in 5..7
            val rearBurstHold = (sec % 23) in 9..11
            if (!frontBurstHold) {
                val targetRevs = kotlin.math.floor((sec * speedMps) / cal).toLong()
                if (targetRevs > fCum) {
                    val hwTimeSec = (targetRevs * cal) / speedMps
                    val hwTick = kotlin.math.round(hwTimeSec * 1024.0).toLong() and 0xFFFFL
                    nowMonoMs = maxOf(nowMonoMs, tMs + if ((sec % 19) == 8) 1_900L else 150L)
                    val u = cscF.processWheel(targetRevs, hwTick, cal, nowMonoMs)
                    if (u.status == com.atrainingtracker.banalservice.devices.bluetooth_le.CscRevolutionTracker.WheelStatus.COMPUTED) {
                        liveFrontDist += u.deltaDistanceMeters
                        bridgeListener.onWheelDistance(frontId, liveFrontDist, nowMonoMs, u.eventTimestampMonoMs)
                    }
                    fCum = targetRevs
                }
            }
            if (!rearBurstHold) {
                val targetRevs = kotlin.math.floor((sec * speedMps) / cal).toLong()
                if (targetRevs > rCum) {
                    val hwTimeSec = (targetRevs * cal) / speedMps
                    val hwTick = kotlin.math.round(hwTimeSec * 1024.0).toLong() and 0xFFFFL
                    nowMonoMs = maxOf(nowMonoMs, tMs + if ((sec % 23) == 12) 2_200L else 180L)
                    val u = cscR.processWheel(targetRevs, hwTick, cal, nowMonoMs)
                    if (u.status == com.atrainingtracker.banalservice.devices.bluetooth_le.CscRevolutionTracker.WheelStatus.COMPUTED) {
                        liveRearDist += u.deltaDistanceMeters
                        bridgeListener.onWheelDistance(rearId, liveRearDist, nowMonoMs, u.eventTimestampMonoMs)
                    }
                    rCum = targetRevs
                }
            }
        }
        assertTrue(
            "Handlebar weave + CYCPLUS burst front sensor must lock (blocks=${frontOnlyEst.calibrationBlockCount}, r95=${frontOnlyEst.calibrationCiRelativeHalfWidth})",
            frontOnlyEst.isStartLocked
        )
        assertTrue(
            "Handlebar weave + CYCPLUS burst rear sensor must lock (blocks=${rearOnlyEst.calibrationBlockCount}, r95=${rearOnlyEst.calibrationCiRelativeHalfWidth})",
            rearOnlyEst.isStartLocked
        )
        val frontRearDiffMm = abs(frontOnlyEst.startCircumferenceMeters - rearOnlyEst.startCircumferenceMeters) * 1000.0
        assertTrue("Front vs rear disagreement ($frontRearDiffMm mm) must be < 15 mm", frontRearDiffMm < 15.0)
        assertTrue(abs(frontOnlyEst.startCircumferenceMeters - cal) / cal < 0.0035)
        assertTrue(abs(rearOnlyEst.startCircumferenceMeters - cal) / cal < 0.0035)
    }
}
