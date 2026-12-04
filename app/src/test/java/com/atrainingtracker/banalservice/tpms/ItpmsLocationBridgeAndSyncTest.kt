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

        // Gap > 3000 ms must reject interpolation
        assertFalse(sync.recordWheelDistance(sensorId, 50.0, 5_500L))
        assertNull("Span > 3000 ms must reject interpolation", sync.interpolateAt(sensorId, 3_500L))

        // Backward distance jump (accumulator reset) must clear previous slot and return true
        assertTrue("Backward distance jump must trigger reset", sync.recordWheelDistance(sensorId, 2.0, 6_000L))
        assertNull("Post-reset slot has single point and cannot interpolate older target", sync.interpolateAt(sensorId, 5_750L))
        assertEquals(2.0, sync.interpolateAt(sensorId, 6_000L)!!, 1e-9)

        sync.removeSensor(sensorId)
        assertNull(sync.interpolateAt(sensorId, 6_000L))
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
}
