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

package com.atrainingtracker.banalservice.devices

import android.content.Context
import android.content.Intent
import android.location.Location
import android.os.Handler
import android.util.Log
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.sensor.MyDoubleAccumulatorSensor
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests verifying geodesic displacement velocity plausibility gating
 * against multipath teleportation spikes (REQ-TRK-041.1, TST-TRK-041.1, ATT-4843).
 */
class SpeedAndLocationDeviceDisplacementTest {

    private lateinit var mockContext: Context
    private lateinit var mockSensorManager: MySensorManager
    private lateinit var mockDevicesDbManager: DevicesDatabaseManager
    private lateinit var mockHandler: Handler
    private lateinit var device: TestSpeedAndLocationDevice

    class TestSpeedAndLocationDevice(
        context: Context,
        sensorManager: MySensorManager,
        deviceType: DeviceType = DeviceType.SPEED_AND_LOCATION_GPS,
        private val trustFusedSpeed: Boolean = false
    ) : SpeedAndLocationDevice(context, sensorManager, deviceType) {
        override fun trustsFusedLocationSpeed(): Boolean = trustFusedSpeed
        fun getSpeedSensor(): MySensor<Double> = mSpeedSensor
        fun getDistanceSensor(): MyDoubleAccumulatorSensor = mDistanceSensor
        fun getLapDistanceSensor(): MyDoubleAccumulatorSensor = mLapDistanceSensor
        fun resetForNewWorkout() = onAccumulatorsReset()
    }

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0

        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Double>()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<String>()) } answers { self as Intent }

        mockkStatic(DevicesDatabaseManager::class)
        mockDevicesDbManager = mockk(relaxed = true)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDbManager
        every { mockDevicesDbManager.getSpeedAndLocationGPSDeviceId() } returns 101L

        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.getGpsAccuracyThreshold(any()) } returns 200.0f

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false

        mockContext = mockk(relaxed = true)
        every { mockContext.packageName } returns "com.atrainingtracker"
        mockSensorManager = mockk(relaxed = true)
        mockHandler = mockk(relaxed = true)

        device = TestSpeedAndLocationDevice(mockContext, mockSensorManager)
        device.setWatchdogHandler(mockHandler)
    }

    @After
    fun tearDown() {
        try {
            unmockkAll()
        } catch (_: ConcurrentModificationException) {
            // Guard against MockK internal concurrency disposal race
        }
    }

    private fun createLocation(
        lat: Double,
        lon: Double,
        timeMs: Long,
        speed: Float = 0.0f,
        accuracy: Float = 5.0f,
        hasSpeedFlag: Boolean = false
    ): Location {
        val loc = mockk<Location>(relaxed = true)
        every { loc.latitude } returns lat
        every { loc.longitude } returns lon
        every { loc.time } returns timeMs
        every { loc.hasSpeed() } returns hasSpeedFlag
        every { loc.speed } returns speed
        every { loc.accuracy } returns accuracy
        every { loc.bearing } returns 0.0f
        every { loc.altitude } returns 500.0
        every { loc.provider } returns "gps"
        return loc
    }

    @Test
    fun testTeleportationSpike_isRejectedFromDistanceAccumulation() {
        // Fix 1 at t=1000ms
        val loc1 = createLocation(lat = 50.73199, lon = 13.74682, timeMs = 1000L)
        device.onNewLocation(loc1)

        // Initial distance should be 0.0
        assertEquals(0.0, device.getDistanceSensor().value ?: 0.0, 0.001)

        // Fix 2: 1000ms later, huge cell tower multipath jump of 4245.6m (v = 4245.6 m/s > 70.0 m/s)
        val loc2 = createLocation(lat = 50.70461, lon = 13.78871, timeMs = 2000L)
        every { loc1.distanceTo(loc2) } returns 4245.6f
        device.onNewLocation(loc2)

        // Implausible jump must NOT increment distance accumulators
        assertEquals(0.0, device.getDistanceSensor().value ?: 0.0, 0.001)
        assertEquals(0.0, device.getLapDistanceSensor().value ?: 0.0, 0.001)

        // Fix 3: 1000ms later, normal movement of 15.0m (v = 15.0 m/s <= 70.0 m/s)
        val loc3 = createLocation(lat = 50.70470, lon = 13.78880, timeMs = 3000L)
        every { loc2.distanceTo(loc3) } returns 15.0f
        device.onNewLocation(loc3)

        // Only legitimate distance (15.0m) should be accumulated
        assertEquals(15.0, device.getDistanceSensor().value ?: 0.0, 0.001)
        assertEquals(15.0, device.getLapDistanceSensor().value ?: 0.0, 0.001)
    }

    @Test
    fun testPlausibleHighSpeed_isAccumulated() {
        val loc1 = createLocation(lat = 48.0, lon = 11.0, timeMs = 1000L)
        device.onNewLocation(loc1)

        // 1000ms later, moving at 65.0 m/s (234 km/h <= 252 km/h limit)
        val loc2 = createLocation(lat = 48.0005, lon = 11.0005, timeMs = 2000L)
        every { loc1.distanceTo(loc2) } returns 65.0f
        device.onNewLocation(loc2)

        assertEquals(65.0, device.getDistanceSensor().value ?: 0.0, 0.001)
        assertEquals(65.0, device.getLapDistanceSensor().value ?: 0.0, 0.001)
    }

    @Test
    fun testSubSecondTeleportationSpike_isRejected() {
        val loc1 = createLocation(lat = 48.0, lon = 11.0, timeMs = 1000L)
        device.onNewLocation(loc1)

        // Fix arrives 500ms later with distance delta 100m (v = 200 m/s > 70.0 m/s)
        val loc2 = createLocation(lat = 48.0005, lon = 11.0005, timeMs = 1500L)
        every { loc1.distanceTo(loc2) } returns 100.0f
        device.onNewLocation(loc2)

        assertEquals(0.0, device.getDistanceSensor().value ?: 0.0, 0.001)
    }

    @Test
    fun testPauseOrLongInterval_dtOver30Seconds_accumulatesNormally() {
        val loc1 = createLocation(lat = 48.0, lon = 11.0, timeMs = 1000L)
        device.onNewLocation(loc1)

        // Fix arrives 60 seconds later with 50m distance (dt_ms >= 30000)
        val loc2 = createLocation(lat = 48.0005, lon = 11.0005, timeMs = 61000L)
        every { loc1.distanceTo(loc2) } returns 50.0f
        device.onNewLocation(loc2)

        assertEquals(50.0, device.getDistanceSensor().value ?: 0.0, 0.001)
    }

    @Test
    @Tst("TST-FIL-100.1")
    fun testColdStartDegradedAccuracySpeedSpike_suppressedAcrossInitialUnpinAndColdMoveWhilePreservingSteadyState_tstFil100_1() {
        // 1. Initial degraded-accuracy fix with > 6 m/s speed must immediately pin at 0.0 m/s & 0.0 m
        val initDev = TestSpeedAndLocationDevice(mockContext, mockSensorManager, DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED)
        initDev.setWatchdogHandler(mockHandler)
        val initLoc = createLocation(48.65, 9.05, timeMs = 1_000L, speed = 8.755f, accuracy = 18.0f, hasSpeedFlag = true)
        initDev.onNewLocation(initLoc)
        assertTrue("Initial degraded spike must pin stationary", initDev.isStationaryPinned)
        assertEquals(0.0, initDev.getSpeedSensor().value ?: -1.0, 1e-6)
        assertEquals(0.0, initDev.getDistanceSensor().value ?: -1.0, 1e-6)
        assertEquals(0.0, initDev.getLapDistanceSensor().value ?: -1.0, 1e-6)

        // 2. Pinned cellar-exit jump (t=54s: 12.97 m in 1 s, acc=18.0 m, speed=8.755 m/s) stays pinned & re-anchors
        //    AND 5 consecutive 1-Hz 2.5 m/s courtyard fixes (tested with & without Doppler) cleanly unpin on fix #5 (anti-livelock)
        for (withDoppler in listOf(true, false)) {
            val dev = TestSpeedAndLocationDevice(mockContext, mockSensorManager, DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED)
            dev.setWatchdogHandler(mockHandler)
            val cellar53 = createLocation(48.65000, 9.05000, timeMs = 53_000L, speed = 0.0f, accuracy = 20.0f, hasSpeedFlag = true)
            dev.onNewLocation(cellar53)
            assertTrue(dev.isStationaryPinned)

            val exit54 = createLocation(48.65012, 9.05000, timeMs = 54_000L, speed = 8.755f, accuracy = 18.0f, hasSpeedFlag = true)
            every { cellar53.distanceTo(exit54) } returns 12.97f
            dev.onNewLocation(exit54)
            assertTrue("t=54s cellar-exit spike must remain pinned", dev.isStationaryPinned)
            assertSame("Suppressed unpin spike must re-anchor to courtyard fix", exit54, dev.stationaryAnchor)
            assertEquals(0.0, dev.getSpeedSensor().value ?: -1.0, 1e-6)
            assertEquals(0.0, dev.getDistanceSensor().value ?: -1.0, 1e-6)

            // 5 consecutive 1-Hz fixes moving 2.5 m/tick at acc=18.0 m (deadband=10.8 m -> distFromAnchor = 2.5..12.5 m)
            var prev = exit54
            for (step in 1..5) {
                val loc = createLocation(
                    lat = 48.65012 + step * 0.0000225,
                    lon = 9.05000,
                    timeMs = 54_000L + step * 1_000L,
                    speed = if (withDoppler) 2.5f else 0.0f,
                    accuracy = 18.0f,
                    hasSpeedFlag = withDoppler
                )
                every { exit54.distanceTo(loc) } returns (step * 2.5f)
                every { prev.distanceTo(loc) } returns 2.5f
                dev.onNewLocation(loc)
                if (step < 5) {
                    assertTrue("Step $step (dist=${step * 2.5}m <= 10.8m) stays pinned", dev.isStationaryPinned)
                } else {
                    assertFalse("Step 5 must cleanly unpin (withDoppler=$withDoppler, no livelock)", dev.isStationaryPinned)
                    val spd = dev.getSpeedSensor().value ?: -1.0
                    assertTrue("Step 5 speed must be in (0, 6.0] m/s (withDoppler=$withDoppler, was $spd)", spd > 0.0 && spd <= 6.0)
                    assertEquals(12.5, dev.getDistanceSensor().value ?: -1.0, 0.01)
                }
                prev = loc
            }
            // Step 6 continues moving smoothly unpinned without fallback spike
            val step6 = createLocation(
                lat = 48.65012 + 6 * 0.0000225,
                lon = 9.05000,
                timeMs = 60_000L,
                speed = if (withDoppler) 2.5f else 0.0f,
                accuracy = 18.0f,
                hasSpeedFlag = withDoppler
            )
            every { prev.distanceTo(step6) } returns 2.5f
            dev.onNewLocation(step6)
            assertFalse(dev.isStationaryPinned)
            assertTrue((dev.getSpeedSensor().value ?: 99.0) <= 6.0)
            assertEquals(15.0, dev.getDistanceSensor().value ?: -1.0, 0.01)
        }

        // 3. Unpinned cold-start (< 3 established moving fixes) spike clamps delta_distance=0 and holds min(mSpeed, 6.0)
        val coldMoveDev = TestSpeedAndLocationDevice(mockContext, mockSensorManager, DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED)
        coldMoveDev.setWatchdogHandler(mockHandler)
        val fast1 = createLocation(48.65000, 9.05000, timeMs = 1_000L, speed = 7.5f, accuracy = 5.0f, hasSpeedFlag = true)
        coldMoveDev.onNewLocation(fast1) // established = 1, mSpeed = 7.5
        val spike2 = createLocation(48.65010, 9.05000, timeMs = 2_000L, speed = 9.2f, accuracy = 18.0f, hasSpeedFlag = true)
        every { fast1.distanceTo(spike2) } returns 11.0f
        coldMoveDev.onNewLocation(spike2)
        assertEquals("Unpinned cold-start spike must clamp delta_distance to 0", 0.0, coldMoveDev.getDistanceSensor().value ?: -1.0, 1e-6)
        assertEquals("Held speed must be capped at 6.0 m/s", 6.0, coldMoveDev.getSpeedSensor().value ?: -1.0, 1e-6)

        // 4. Boundary checks (acc=14.9m allowed; speed=6.0m/s @ 18m allowed) + >= 3 established outdoor canopy graduation
        val boundaryDev = TestSpeedAndLocationDevice(mockContext, mockSensorManager, DeviceType.SPEED_AND_LOCATION_GPS)
        boundaryDev.setWatchdogHandler(mockHandler)
        val b1 = createLocation(48.65000, 9.05000, timeMs = 1_000L, speed = 8.5f, accuracy = 14.9f, hasSpeedFlag = true)
        boundaryDev.onNewLocation(b1)
        assertFalse("acc=14.9m < 15.0m must not trigger degraded cold-start pin", boundaryDev.isStationaryPinned)
        assertEquals(8.5, boundaryDev.getSpeedSensor().value ?: -1.0, 1e-3)

        val steadyDev = TestSpeedAndLocationDevice(mockContext, mockSensorManager, DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED)
        steadyDev.setWatchdogHandler(mockHandler)
        var sPrev = createLocation(48.65000, 9.05000, timeMs = 1_000L, speed = 4.0f, accuracy = 5.0f, hasSpeedFlag = true)
        steadyDev.onNewLocation(sPrev) // established = 1
        for (i in 2..3) {
            val next = createLocation(48.65000 + i * 0.00004, 9.05000, timeMs = i * 1_000L, speed = 4.0f, accuracy = 5.0f, hasSpeedFlag = true)
            every { sPrev.distanceTo(next) } returns 4.0f
            steadyDev.onNewLocation(next) // established = 2, 3
            sPrev = next
        }
        val canopyFast = createLocation(48.65025, 9.05000, timeMs = 4_000L, speed = 8.5f, accuracy = 18.0f, hasSpeedFlag = true)
        every { sPrev.distanceTo(canopyFast) } returns 8.5f
        steadyDev.onNewLocation(canopyFast)
        assertTrue("Graduated outdoor motion (>= 3 fixes) must allow 8.5 m/s under 18 m canopy", (steadyDev.getSpeedSensor().value ?: 0.0) > 6.0)
        assertEquals(16.5, steadyDev.getDistanceSensor().value ?: 0.0, 0.01)

        // 5. setIndoorMode(true) & onAccumulatorsReset() reset established counter, re-arming cold-start guard
        steadyDev.setIndoorMode(true)
        steadyDev.setIndoorMode(false)
        steadyDev.resetForNewWorkout()
        val postResetSpike = createLocation(48.66000, 9.06000, timeMs = 10_000L, speed = 8.8f, accuracy = 18.0f, hasSpeedFlag = true)
        steadyDev.onNewLocation(postResetSpike)
        assertTrue("Post-reset degraded spike must re-arm cold-start pin", steadyDev.isStationaryPinned)

        // 6. EKF subclass (trustsFusedLocationSpeed == true) bypasses raw degraded spike guard
        val ekfDev = TestSpeedAndLocationDevice(mockContext, mockSensorManager, DeviceType.ATT_FUSED, trustFusedSpeed = true)
        ekfDev.setWatchdogHandler(mockHandler)
        val ekfInit = createLocation(48.65000, 9.05000, timeMs = 1_000L, speed = 8.5f, accuracy = 18.0f, hasSpeedFlag = true)
        ekfDev.onNewLocation(ekfInit)
        assertFalse("EKF subclass must bypass raw degraded spike guard", ekfDev.isStationaryPinned)
        assertEquals(8.5, ekfDev.getSpeedSensor().value ?: -1.0, 1e-3)
    }
}
