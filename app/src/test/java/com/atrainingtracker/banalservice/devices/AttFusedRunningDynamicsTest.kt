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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Unit tests verifying [AttFusedRunningDynamicsController] integration in [AttFusedDevice]
 * (`ATT-9970`, `REQ-FIL-067.3`, `TST-FIL-067.3`).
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
        fun invokeLocationAvailableForTest() = LocationAvailable()
        fun invokeLocationUnavailableForTest() = LocationUnavailable()
        fun invokeTriggerDecayTickForTest() = triggerDecayTick()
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

    private fun feedBilateralRunningBurst(
        controller: AttFusedRunningDynamicsController,
        mode: PhoneCarriageMode,
        startMs: Long = 0L,
        samples: Int = 1_400,
        cadenceStridesPerMin: Double? = 82.0
    ) {
        val stepSec = 0.365
        val g = 9.80665
        val acc = FloatArray(3)
        val gyro = FloatArray(3)
        val rot = floatArrayOf(0f, 0f, 0f, 1f)
        for (i in 0 until samples) {
            val tsMs = startMs + i * 10L
            val tSec = tsMs / 1_000.0
            val stepIdx = (tSec / stepSec).toInt()
            val isLeft = (stepIdx % 2 == 0)
            val gctSec = if (isLeft) 0.260 else 0.240
            val phase = tSec - stepIdx * stepSec
            val stanceFrac = if (phase < gctSec) phase / gctSec else -1.0
            val sgn = if (isLeft) 1.0 else -1.0
            if (i % 2 == 0) controller.onRotationVectorSample(rot, tsMs, isWorldYawReferenced = false)
            gyro[0] = 0f; gyro[1] = 0f
            gyro[2] = (if (stanceFrac >= 0.0) 0.95 * sgn * sin(PI * stanceFrac) else -0.20 * sgn).toFloat()
            controller.onGyroscopeSample(gyro, tsMs)
            if (i % 100 == 0) {
                controller.onTravelHeadingSample(0.0, 2.8, isStationary = false, tsMs)
            }
            val amp = (PI * g * stepSec) / (2.0 * gctSec)
            acc[0] = (if (stanceFrac >= 0.0) -6.5 * cos(PI * stanceFrac) else 0.0).toFloat()
            acc[1] = (if (stanceFrac >= 0.0) 1.2 * sgn * sin(PI * stanceFrac) else 0.0).toFloat()
            acc[2] = (if (phase < gctSec) amp * sin(PI * phase / gctSec) else 0.0).toFloat()
            controller.onAccelerometerSample(acc, tsMs, mode, cadenceStridesPerMin)
        }
    }

    @Test
    @Tst("TST-FIL-080.2")
    fun attFusedAndLegacyShim_groundContactBalanceLazyLifecycleHeadingDropAndTeardown_tstFil080_2() {
        val device = TestableAttFusedDevice()

        // Rule 52: zero pre-registered GCTB sensor on cold start or handheld mode
        assertNull(device.getSensor(SensorType.GROUND_CONTACT_BALANCE))
        feedBilateralRunningBurst(device.runningDynamicsController, PhoneCarriageMode.RUN_HANDHELD)
        assertNull(device.getSensor(SensorType.GROUND_CONTACT_BALANCE))

        // Active coherent RUN_WAIST_HIP + valid heading lazily registers and publishes finite % L
        feedBilateralRunningBurst(device.runningDynamicsController, PhoneCarriageMode.RUN_WAIST_HIP, startMs = 20_000L)
        val gctbSensor = device.getSensor(SensorType.GROUND_CONTACT_BALANCE)
        assertNotNull("GCTB sensor must register on coherent RUN_WAIST_HIP", gctbSensor)
        assertTrue("GCTB ${(gctbSensor!!.value as Double)}% must be in [50.5, 53.5]", (gctbSensor.value as Double) in 50.5..53.5)

        // LocationUnavailable() (unregisterSensors) must unregister GCTB immediately while preserving VO & GCT!
        device.invokeLocationAvailableForTest()
        device.invokeLocationUnavailableForTest()
        assertNull("LocationUnavailable() must unregister GCTB", device.getSensor(SensorType.GROUND_CONTACT_BALANCE))
        assertNotNull("LocationUnavailable() must still preserve VO", device.getSensor(SensorType.VERTICAL_OSCILLATION))
        assertNotNull("LocationUnavailable() must still preserve GCT", device.getSensor(SensorType.GROUND_CONTACT_TIME))

        // Re-arm, then slow/stationary heading must immediately unregister GCTB while preserving VO & GCT
        feedBilateralRunningBurst(device.runningDynamicsController, PhoneCarriageMode.RUN_WAIST_HIP, startMs = 40_000L)
        assertNotNull(device.getSensor(SensorType.GROUND_CONTACT_BALANCE))
        device.runningDynamicsController.onTravelHeadingSample(0.0, 0.7, isStationary = false, 54_050L)
        assertNull("Slow heading (< 1.2 m/s) must immediately unregister GCTB", device.getSensor(SensorType.GROUND_CONTACT_BALANCE))
        assertNotNull("Slow heading must preserve VO", device.getSensor(SensorType.VERTICAL_OSCILLATION))

        // Re-arm, then indoor mode, decay tick, Position Fusion toggle, reset, and shutDown tear down cleanly
        feedBilateralRunningBurst(device.runningDynamicsController, PhoneCarriageMode.RUN_WAIST_HIP, startMs = 60_000L)
        assertNotNull(device.getSensor(SensorType.GROUND_CONTACT_BALANCE))
        device.setIndoorMode(true)
        assertNull("setIndoorMode(true) must unregister GCTB", device.getSensor(SensorType.GROUND_CONTACT_BALANCE))
        device.setIndoorMode(false)

        feedBilateralRunningBurst(device.runningDynamicsController, PhoneCarriageMode.RUN_WAIST_HIP, startMs = 80_000L)
        assertNotNull(device.getSensor(SensorType.GROUND_CONTACT_BALANCE))
        device.invokeTriggerDecayTickForTest()
        assertNull("triggerDecayTick() must unregister GCTB", device.getSensor(SensorType.GROUND_CONTACT_BALANCE))

        feedBilateralRunningBurst(device.runningDynamicsController, PhoneCarriageMode.RUN_WAIST_HIP, startMs = 100_000L)
        assertNotNull(device.getSensor(SensorType.GROUND_CONTACT_BALANCE))
        prefsMap[AttFusedPreferences.KEY_POSITION_FUSION_ENABLED] = false
        device.refreshPreferences()
        assertNull("Position Fusion off must unregister GCTB", device.getSensor(SensorType.GROUND_CONTACT_BALANCE))

        prefsMap[AttFusedPreferences.KEY_POSITION_FUSION_ENABLED] = true
        device.refreshPreferences()
        feedBilateralRunningBurst(device.runningDynamicsController, PhoneCarriageMode.RUN_WAIST_HIP, startMs = 120_000L)
        assertNotNull(device.getSensor(SensorType.GROUND_CONTACT_BALANCE))
        device.resetAccumulatorsForTest()
        assertNull("onAccumulatorsReset() must unregister GCTB", device.getSensor(SensorType.GROUND_CONTACT_BALANCE))

        feedBilateralRunningBurst(device.runningDynamicsController, PhoneCarriageMode.RUN_WAIST_HIP, startMs = 140_000L)
        assertNotNull(device.getSensor(SensorType.GROUND_CONTACT_BALANCE))
        device.shutDown()
        assertNull("shutDown() must unregister GCTB", device.getSensor(SensorType.GROUND_CONTACT_BALANCE))
    }

    @Test
    @Tst("TST-FIL-080.2")
    fun deviceTypeAndSensorManager_groundContactBalanceExposedAtLowestAttFusedPriority_tstFil080_2() {
        val deviceTypes = DeviceType.getDeviceTypeList(SensorType.GROUND_CONTACT_BALANCE)
        assertTrue(
            "DeviceType.getDeviceTypeList(GROUND_CONTACT_BALANCE) must expose ATT_FUSED (got $deviceTypes)",
            deviceTypes.contains(DeviceType.ATT_FUSED)
        )
        val priority = MySensorManager.getPriorityArray(SensorType.GROUND_CONTACT_BALANCE)
        assertNotNull("RUNNING_DYNAMICS_PRIORITY must be registered for GROUND_CONTACT_BALANCE", priority)
        assertEquals(
            "Priority must strictly preserve RUN_SPEED > HRM > ATT_FUSED",
            listOf(DeviceType.RUN_SPEED, DeviceType.HRM, DeviceType.ATT_FUSED),
            priority!!.toList()
        )
    }

    @Test
    @Tst("TST-FIL-080.2")
    fun attFusedRunningDynamicsController_invalidationUnregistersDanglingSensorAndPreventsFlushRace_tstFil080_2() {
        val deviceLock = Any()
        var gctbRegistered = false
        var voRegistered = false
        var gctRegistered = false
        var unregisterGctbCalls = 0
        var beforeAcquireHook: (() -> Unit)? = null

        val voSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Double>>(relaxed = true)
        val gctSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Double>>(relaxed = true)
        val gctbSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Double>>(relaxed = true)

        val host = object : AttFusedRunningDynamicsController.RunningDynamicsSensorHost {
            override val isShuttingDown: Boolean = false
            override fun ensureVerticalOscillationSensorRegistered() = voSensor.also { voRegistered = true }
            override fun unregisterVerticalOscillationSensor() { voRegistered = false }
            override fun ensureGroundContactTimeSensorRegistered() = gctSensor.also { gctRegistered = true }
            override fun unregisterGroundContactTimeSensor() { gctRegistered = false }
            override fun ensureGroundContactBalanceSensorRegistered() = gctbSensor.also { gctbRegistered = true }
            override fun unregisterGroundContactBalanceSensor() {
                unregisterGctbCalls++
                gctbRegistered = false
            }
            override fun applyOutputsSynchronized(action: () -> Unit) {
                beforeAcquireHook?.invoke()
                synchronized(deviceLock) { action() }
            }
        }

        val controller = AttFusedRunningDynamicsController(host)

        // 1. Unconditional GCTB unregister in onTravelHeadingInvalidated() even when estimator is already null
        gctbRegistered = true // Simulate pre-existing sensor reference when estimator hadBalance == false
        val callsBefore = unregisterGctbCalls
        controller.onTravelHeadingInvalidated()
        assertEquals("onTravelHeadingInvalidated must unconditionally unregister GCTB", callsBefore + 1, unregisterGctbCalls)
        assertTrue("Dangling GCTB sensor must be cleared", !gctbRegistered)

        // 2. Deterministic preemption race: IMU thread enters flushOutputs() with a newly computed GCTB value,
        //    is preempted right before synchronized(deviceLock) while Main/Location thread completes
        //    onTravelHeadingInvalidated(). Because flushOutputs drains pending* INSIDE applyOutputsSynchronized,
        //    the resumed IMU flush MUST NOT re-register stale GCTB.
        feedBilateralRunningBurst(controller, PhoneCarriageMode.RUN_WAIST_HIP, startMs = 0L, samples = 1_350)
        assertTrue("GCTB must be active before race test", gctbRegistered)

        val imuPaused = java.util.concurrent.CountDownLatch(1)
        val invalidationDone = java.util.concurrent.CountDownLatch(1)
        val stopImu = java.util.concurrent.atomic.AtomicBoolean(false)
        val imuThreadRef = java.util.concurrent.atomic.AtomicReference<Thread>()
        beforeAcquireHook = {
            if (Thread.currentThread() === imuThreadRef.get()) {
                beforeAcquireHook = null
                stopImu.set(true)
                imuPaused.countDown()
                invalidationDone.await(5, TimeUnit.SECONDS)
            }
        }

        val imuThread = Thread {
            for (chunk in 0 until 20) {
                if (stopImu.get()) break
                feedBilateralRunningBurst(
                    controller, PhoneCarriageMode.RUN_WAIST_HIP,
                    startMs = 13_500L + chunk * 100L, samples = 10
                )
            }
        }
        imuThreadRef.set(imuThread)
        imuThread.start()
        assertTrue("IMU thread must reach flushOutputs() preemption point", imuPaused.await(5, TimeUnit.SECONDS))

        // Main/Location thread runs onTravelHeadingInvalidated() to completion while IMU is paused before deviceLock
        controller.onTravelHeadingInvalidated()
        assertTrue("GCTB must be unregistered by onTravelHeadingInvalidated()", !gctbRegistered)
        invalidationDone.countDown()
        imuThread.join(5_000L)
        assertTrue("IMU thread must terminate cleanly", !imuThread.isAlive)
        assertTrue("Resumed IMU flush MUST NOT re-register stale GCTB after invalidation", !gctbRegistered)

        // 3. Same deterministic preemption race against reset(clearSensors = true): VO/GCT/GCTB stay unregistered
        feedBilateralRunningBurst(controller, PhoneCarriageMode.RUN_WAIST_HIP, startMs = 20_000L, samples = 1_400)
        assertTrue(voRegistered && gctRegistered && gctbRegistered)

        val imuPausedReset = java.util.concurrent.CountDownLatch(1)
        val resetDone = java.util.concurrent.CountDownLatch(1)
        val stopImuReset = java.util.concurrent.atomic.AtomicBoolean(false)
        beforeAcquireHook = {
            if (Thread.currentThread() === imuThreadRef.get()) {
                beforeAcquireHook = null
                stopImuReset.set(true)
                imuPausedReset.countDown()
                resetDone.await(5, TimeUnit.SECONDS)
            }
        }
        val imuResetThread = Thread {
            for (chunk in 0 until 20) {
                if (stopImuReset.get()) break
                feedBilateralRunningBurst(
                    controller, PhoneCarriageMode.RUN_WAIST_HIP,
                    startMs = 34_000L + chunk * 100L, samples = 10
                )
            }
        }
        imuThreadRef.set(imuResetThread)
        imuResetThread.start()
        assertTrue("IMU thread must reach reset race preemption point", imuPausedReset.await(5, TimeUnit.SECONDS))

        controller.reset(clearSensors = true)
        assertTrue("reset() must unregister all RD sensors", !voRegistered && !gctRegistered && !gctbRegistered)
        resetDone.countDown()
        imuResetThread.join(5_000L)
        assertTrue("IMU reset-race thread must terminate cleanly", !imuResetThread.isAlive)
        assertTrue("Resumed IMU flush MUST NOT re-register stale VO/GCT/GCTB after reset()", !voRegistered && !gctRegistered && !gctbRegistered)
    }

    @Test
    @Tst("TST-FIL-089.2")
    fun attFusedDevice_gyroEquippedFrontBeltLatchesGctBalanceWithoutTypeRotationVector_tstFil089_2() {
        val device = TestableAttFusedDevice()
        assertNull("Cold-start GCTB must remain unregistered (Rule 52)", device.getSensor(SensorType.GROUND_CONTACT_BALANCE))

        fun feedFrontBeltGameRotVecBurst(startMs: Long, samples: Int = 1_500) {
            val stepSec = 0.365
            val g = 9.80665
            val acc = FloatArray(3)
            val gyro = FloatArray(3)
            val rot = floatArrayOf(0f, 0f, 0f, 1f)
            for (i in 0 until samples) {
                val tsMs = startMs + i * 10L
                val tSec = tsMs / 1_000.0
                val stepIdx = (tSec / stepSec).toInt()
                val isLeft = (stepIdx % 2 == 0)
                val gctSec = if (isLeft) 0.260 else 0.240
                val phase = tSec - stepIdx * stepSec
                val stanceFrac = if (phase < gctSec) phase / gctSec else -1.0
                val sgn = if (isLeft) 1.0 else -1.0
                // Strictly magnetometer-free TYPE_GAME_ROTATION_VECTOR (isWorldYawReferenced = false) + GYRO
                if (i % 2 == 0) device.runningDynamicsController.onRotationVectorSample(rot, tsMs, isWorldYawReferenced = false)
                gyro[0] = 0f; gyro[1] = 0f
                gyro[2] = (if (stanceFrac >= 0.0) 0.80 * sgn * sin(PI * stanceFrac) else -0.15 * sgn).toFloat()
                device.runningDynamicsController.onGyroscopeSample(gyro, tsMs)
                if (i % 100 == 0) {
                    device.runningDynamicsController.onTravelHeadingSample(0.0, 2.8, isStationary = false, tsMs)
                }
                // Low front-belt AP dipole (apNorm ~ 1.1 m/s^2 -> Mode A unreachable; Mode B-Sym must latch!)
                val amp = (PI * g * stepSec) / (2.0 * gctSec)
                acc[0] = (if (stanceFrac >= 0.0) -1.1 * cos(PI * stanceFrac) else 0.0).toFloat()
                acc[1] = (0.2 * sin(2.0 * PI * 0.71 * tSec)).toFloat()
                acc[2] = (if (phase < gctSec) amp * sin(PI * phase / gctSec) else 0.0).toFloat()
                device.runningDynamicsController.onAccelerometerSample(acc, tsMs, PhoneCarriageMode.RUN_WAIST_HIP, 82.0)
            }
        }

        // Gyro-equipped front waist-belt burst lazily registers & publishes GCTB with zero TYPE_ROTATION_VECTOR
        feedFrontBeltGameRotVecBurst(startMs = 0L)
        val gctbSensor = device.getSensor(SensorType.GROUND_CONTACT_BALANCE)
        assertNotNull("Gyro-equipped front waist-belt must register GCTB without TYPE_ROTATION_VECTOR", gctbSensor)
        val value = gctbSensor!!.value as Double
        assertTrue("Front-belt GCTB $value% must converge in [50.5, 53.5]%", value in 50.5..53.5)

        // Lifecycle teardowns: LocationUnavailable(), indoor mode, decay tick, shutDown()
        device.invokeLocationAvailableForTest()
        device.invokeLocationUnavailableForTest()
        assertNull("LocationUnavailable() must unregister front-belt GCTB", device.getSensor(SensorType.GROUND_CONTACT_BALANCE))

        feedFrontBeltGameRotVecBurst(startMs = 20_000L)
        assertNotNull(device.getSensor(SensorType.GROUND_CONTACT_BALANCE))
        device.setIndoorMode(true)
        assertNull("setIndoorMode(true) must unregister front-belt GCTB", device.getSensor(SensorType.GROUND_CONTACT_BALANCE))
        device.setIndoorMode(false)

        feedFrontBeltGameRotVecBurst(startMs = 40_000L)
        assertNotNull(device.getSensor(SensorType.GROUND_CONTACT_BALANCE))
        device.invokeTriggerDecayTickForTest()
        assertNull("triggerDecayTick() must unregister front-belt GCTB", device.getSensor(SensorType.GROUND_CONTACT_BALANCE))

        feedFrontBeltGameRotVecBurst(startMs = 60_000L)
        assertNotNull(device.getSensor(SensorType.GROUND_CONTACT_BALANCE))
        device.shutDown()
        assertNull("shutDown() must unregister front-belt GCTB", device.getSensor(SensorType.GROUND_CONTACT_BALANCE))
    }
}
