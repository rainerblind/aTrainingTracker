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

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.location.LocationManager
import android.location.LocationProvider
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.location.LocationCompat
import androidx.preference.PreferenceManager
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.ElevationCacheDatabaseManager
import com.atrainingtracker.trainingtracker.elevation.ElevationService
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/**
 * Unit tests verifying [AttFusedRunningDynamicsController] integration in [AttFusedDevice] and
 * legacy [SpeedAndLocationDevice_ATTFused] (`ATT-9970`, `REQ-FIL-067.3`, `TST-FIL-067.3`).
 */
class AttFusedRunningDynamicsTest {

    private lateinit var mockContext: Context
    private lateinit var mockSensorManager: MySensorManager
    private lateinit var mockDevicesDb: DevicesDatabaseManager
    private lateinit var mockLocationManager: LocationManager
    private lateinit var mockHwSensorManager: SensorManager
    private val prefsMap = mutableMapOf<String, Boolean>()
    private var fakeMonoMs = 10_000L
    private var fakeWallMs = 1_700_000_000_000L

    private class InlineExecutor : AbstractExecutorService() {
        private var down = false
        override fun shutdown() { down = true }
        override fun shutdownNow(): MutableList<Runnable> { down = true; return mutableListOf() }
        override fun isShutdown(): Boolean = down
        override fun isTerminated(): Boolean = down
        override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
        override fun execute(command: Runnable) { if (!down) command.run() }
    }

    private inner class TestableAttFusedDevice : AttFusedDevice(
        context = mockContext,
        mySensorManager = mockSensorManager,
        autoStartScheduler = false,
        demResolverFactory = { cb ->
            AttFusedDemResolver(
                elevationCacheDbProvider = { mockk<ElevationCacheDatabaseManager>(relaxed = true) },
                elevationService = mockk<ElevationService>(relaxed = true),
                executor = InlineExecutor(),
                wallClockMsProvider = { fakeWallMs },
                onElevationResolved = cb
            )
        }
    ) {
        override fun currentTimeMillis(): Long = fakeWallMs
        override fun elapsedRealtimeNanos(): Long = fakeMonoMs * 1_000_000L
        override fun hasActivityRecognitionPermission(): Boolean = false
        fun invokeLocationUnavailableForTest() = LocationUnavailable()
    }

    @Before
    fun setUp() {
        prefsMap.clear()
        fakeMonoMs = 10_000L
        fakeWallMs = 1_700_000_000_000L

        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false
        every { TrainingApplication.havePermission(any()) } returns true

        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.getGpsAccuracyThreshold(any()) } returns 200.0f
        every { SettingsDataStoreJavaHelper.getSlopeMinSpeed(any()) } returns 0.5f

        mockkStatic(SensorManager::class)
        every { SensorManager.getAltitude(any(), any()) } answers {
            val p = secondArg<Float>()
            (44330.0 * (1.0 - (p / 1013.25).pow(0.19029495718363465))).toFloat()
        }

        mockkStatic(LocationCompat::class)
        every { LocationCompat.hasMslAltitude(any()) } returns false

        mockContext = mockk(relaxed = true)
        mockSensorManager = mockk(relaxed = true)
        mockDevicesDb = mockk(relaxed = true)
        mockLocationManager = mockk(relaxed = true)
        mockHwSensorManager = mockk(relaxed = true)

        every { mockContext.packageName } returns "com.atrainingtracker"
        every { mockContext.getSystemService(Context.LOCATION_SERVICE) } returns mockLocationManager
        every { mockContext.getSystemService(Context.SENSOR_SERVICE) } returns mockHwSensorManager
        @Suppress("DEPRECATION")
        every { mockLocationManager.getProvider(LocationManager.GPS_PROVIDER) } returns mockk<LocationProvider>(relaxed = true)
        every { mockHwSensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) } returns mockk(relaxed = true)
        every { mockHwSensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) } returns mockk(relaxed = true)
        every { mockHwSensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) } returns mockk(relaxed = true)
        every { mockHwSensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE) } returns mockk(relaxed = true)

        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDb
        every { mockDevicesDb.attFusedDeviceId } returns 9970L
        every { mockDevicesDb.speedAndLocationAttFusedDeviceId } returns 9970L
        every { mockDevicesDb.getSmartphoneDeviceId(any()) } returns 9970L

        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null
        every {
            ContextCompat.checkSelfPermission(any(), Manifest.permission.ACCESS_FINE_LOCATION)
        } returns PackageManager.PERMISSION_GRANTED

        val prefs = mockk<SharedPreferences>(relaxed = true)
        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        mockkStatic(PreferenceManager::class)
        every { PreferenceManager.getDefaultSharedPreferences(any()) } returns prefs
        every { prefs.getBoolean(any(), any()) } answers { prefsMap[firstArg()] ?: secondArg() }
        every { prefs.edit() } returns editor
        every { editor.putBoolean(any(), any()) } answers { prefsMap[firstArg()] = secondArg(); editor }
        every { editor.apply() } returns Unit

        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun feedRunningBurst(
        controller: AttFusedRunningDynamicsController,
        mode: PhoneCarriageMode,
        startMs: Long = 0L,
        samples: Int = 700,
        cadenceStridesPerMin: Double? = 82.0
    ) {
        val stepSec = 0.365
        val gctSec = 0.250
        val g = 9.80665
        val amp = (PI * g * stepSec) / (2.0 * gctSec)
        val acc = FloatArray(3)
        val rot = floatArrayOf(0f, 0f, 0f, 1f)
        for (i in 0 until samples) {
            val tsMs = startMs + i * 10L
            if (i % 2 == 0) controller.onRotationVectorSample(rot, tsMs)
            val phase = (tsMs / 1_000.0) % stepSec
            acc[0] = 0f
            acc[1] = 0f
            acc[2] = (if (phase < gctSec) amp * sin(PI * phase / gctSec) else 0.0).toFloat()
            controller.onAccelerometerSample(acc, tsMs, mode, cadenceStridesPerMin)
        }
    }

    @Test
    @Tst("TST-FIL-067.3")
    fun attFusedDevice_dynamicRegistrationPresenceGatingLocationDropoutAndToggleReset() {
        val device = TestableAttFusedDevice()

        // Rule 52: zero pre-registered VO/GCT sensors on cold start or handheld mode
        assertNull(device.getSensor(SensorType.VERTICAL_OSCILLATION))
        assertNull(device.getSensor(SensorType.GROUND_CONTACT_TIME))
        feedRunningBurst(device.runningDynamicsController, PhoneCarriageMode.RUN_HANDHELD)
        assertNull(device.getSensor(SensorType.VERTICAL_OSCILLATION))
        assertNull(device.getSensor(SensorType.GROUND_CONTACT_TIME))

        // Active RUN_WAIST_HIP dynamically registers and publishes finite VO & GCT
        feedRunningBurst(device.runningDynamicsController, PhoneCarriageMode.RUN_WAIST_HIP, startMs = 10_000L)
        val voSensor = device.getSensor(SensorType.VERTICAL_OSCILLATION)
        val gctSensor = device.getSensor(SensorType.GROUND_CONTACT_TIME)
        assertNotNull("VO sensor must register during RUN_WAIST_HIP", voSensor)
        assertNotNull("GCT sensor must register during RUN_WAIST_HIP", gctSensor)
        assertTrue((voSensor!!.value as Double) in 5.0..13.0)
        assertTrue((gctSensor!!.value as Double) in 140.0..400.0)

        // Temporary GPS tunnel dropout (LocationUnavailable) preserves active IMU RD sensors
        device.invokeLocationUnavailableForTest()
        assertNotNull("VO sensor must survive LocationUnavailable()", device.getSensor(SensorType.VERTICAL_OSCILLATION))
        assertNotNull("GCT sensor must survive LocationUnavailable()", device.getSensor(SensorType.GROUND_CONTACT_TIME))

        // Concurrent modeChanged && hintChanged exit via handleSportTypeChanged unregisters RD sensors
        device.handleSportTypeChanged(25_000L) // currentCarriageMode is UNKNOWN -> suppresses immediately
        assertNull("handleSportTypeChanged must clear VO when mode != RUN_WAIST_HIP", device.getSensor(SensorType.VERTICAL_OSCILLATION))
        assertNull("handleSportTypeChanged must clear GCT when mode != RUN_WAIST_HIP", device.getSensor(SensorType.GROUND_CONTACT_TIME))

        // Re-arm and disable Position Fusion master toggle -> removeAndUnregisterHorizontalSensors resets cleanly
        feedRunningBurst(device.runningDynamicsController, PhoneCarriageMode.RUN_WAIST_HIP, startMs = 30_000L)
        assertNotNull(device.getSensor(SensorType.VERTICAL_OSCILLATION))
        prefsMap[AttFusedPreferences.KEY_POSITION_FUSION_ENABLED] = false
        device.refreshPreferences()
        assertNull(device.getSensor(SensorType.VERTICAL_OSCILLATION))
        assertNull(device.getSensor(SensorType.GROUND_CONTACT_TIME))
        assertNull(device.runningDynamicsController.estimator.latestVerticalOscillationCm)

        // Re-enable Position Fusion, verify clean fresh re-registration & onAccumulatorsReset / shutDown teardown
        prefsMap[AttFusedPreferences.KEY_POSITION_FUSION_ENABLED] = true
        device.refreshPreferences()
        feedRunningBurst(device.runningDynamicsController, PhoneCarriageMode.RUN_WAIST_HIP, startMs = 50_000L)
        assertNotNull(device.getSensor(SensorType.VERTICAL_OSCILLATION))
        device.resetAccumulatorsForTest()
        assertNull(device.getSensor(SensorType.VERTICAL_OSCILLATION))
        assertNull(device.getSensor(SensorType.GROUND_CONTACT_TIME))

        feedRunningBurst(device.runningDynamicsController, PhoneCarriageMode.RUN_WAIST_HIP, startMs = 70_000L)
        assertNotNull(device.getSensor(SensorType.VERTICAL_OSCILLATION))
        device.shutDown()
        assertNull(device.getSensor(SensorType.VERTICAL_OSCILLATION))
        assertNull(device.getSensor(SensorType.GROUND_CONTACT_TIME))
    }

    @Test
    @Tst("TST-FIL-067.3")
    fun legacyShimSpeedAndLocationDevice_attFused_wiresRunningDynamicsSymmetrically() {
        val shim = SpeedAndLocationDevice_ATTFused(mockContext, mockSensorManager)
        assertNull(shim.getSensor(SensorType.VERTICAL_OSCILLATION))

        feedRunningBurst(shim.runningDynamicsController, PhoneCarriageMode.RUN_WAIST_HIP, startMs = 1_000L)
        assertNotNull(shim.getSensor(SensorType.VERTICAL_OSCILLATION))
        assertNotNull(shim.getSensor(SensorType.GROUND_CONTACT_TIME))

        // handleSportTypeChanged with currentCarriageMode != RUN_WAIST_HIP suppresses cleanly
        shim.handleSportTypeChanged(10_000L)
        assertNull(shim.getSensor(SensorType.VERTICAL_OSCILLATION))
        assertNull(shim.getSensor(SensorType.GROUND_CONTACT_TIME))

        feedRunningBurst(shim.runningDynamicsController, PhoneCarriageMode.RUN_WAIST_HIP, startMs = 20_000L)
        assertNotNull(shim.getSensor(SensorType.VERTICAL_OSCILLATION))
        shim.shutDown()
        assertNull(shim.getSensor(SensorType.VERTICAL_OSCILLATION))
        assertNull(shim.getSensor(SensorType.GROUND_CONTACT_TIME))
    }
}
