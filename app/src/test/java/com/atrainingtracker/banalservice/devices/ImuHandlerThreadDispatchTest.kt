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
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.devices.radar.SmartBrakeLightDetector
import com.atrainingtracker.banalservice.odometry.PhoneCarriageClassifier
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies dedicated non-Main `HandlerThread` dispatch, unregister-before-`quitSafely()`,
 * null-sensor skip, and partial-failure rollback across [AttFusedHardwareBinder],
 * [SmartBrakeLightDetector], and [SpeedAndLocationDevice] (`REQ-SET-147.2`, `TST-SET-147.2`, `ATT-10115`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImuHandlerThreadDispatchTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        SmartBrakeLightDetector.isEnabled = true
        SmartBrakeLightDetector.reset()
    }

    @After
    fun tearDown() {
        SmartBrakeLightDetector.stopListening()
        SmartBrakeLightDetector.reset()
        unmockkAll()
    }

    @Test
    @Tst("TST-SET-147.2")
    fun testAttFusedHardwareBinder_registersImuOnDedicatedHandlerThreadAndCleansUp() {
        val mockSensorManager = mockk<SensorManager>(relaxed = true)
        val mockAccel = mockk<Sensor>(relaxed = true)
        val mockGyro = mockk<Sensor>(relaxed = true)
        val mockPressure = mockk<Sensor>(relaxed = true)
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) } returns mockAccel
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) } returns mockGyro
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE) } returns mockPressure
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) } returns null
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) } returns null

        val capturedHandlers = mutableListOf<Handler>()
        every {
            mockSensorManager.registerListener(any(), any<Sensor>(), any<Int>(), capture(capturedHandlers))
        } returns true

        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.getSystemService(Context.SENSOR_SERVICE) } returns mockSensorManager
        every { mockContext.applicationContext } returns context

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) = Unit
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        val binder = AttFusedDeviceHardwareHelper.AttFusedHardwareBinder(
            context = mockContext,
            sensorManager = mockSensorManager,
            locationManager = null,
            mySensorManager = null,
            tag = "TestAttFused",
            onMarkActive = {}
        )
        val classifier = PhoneCarriageClassifier()
        binder.registerImuSensors(
            listener = listener,
            hasStepPermission = false,
            classifier = classifier,
            onAccelRegistered = {}
        )
        binder.syncPressureListener(listener = listener, positionActive = true, verticalBaroActive = true)

        assertTrue("Expected 4-arg registerListener calls on HandlerThread", capturedHandlers.size >= 2)
        val imuLooper = capturedHandlers.first().looper
        assertNotNull(imuLooper)
        assertNotSame("IMU HandlerThread looper must not be Main Looper", Looper.getMainLooper(), imuLooper)
        assertTrue(imuLooper.thread.name.contains("AttFusedImu"))
        assertTrue(imuLooper.thread.isAlive)

        // Ensure unregister happens strictly while thread is still alive (before quitSafely completes)
        var threadAliveAtUnregister = false
        every { mockSensorManager.unregisterListener(listener) } answers {
            threadAliveAtUnregister = imuLooper.thread.isAlive
        }
        binder.unregisterImuAndPressure(listener = listener, classifier = classifier, onCleared = {})
        verify(exactly = 1) { mockSensorManager.unregisterListener(listener) }
        assertTrue("Listener must be unregistered before HandlerThread teardown", threadAliveAtUnregister)
        imuLooper.thread.join(2000L)
        assertFalse("AttFusedImu HandlerThread must exit after quitSafely()", imuLooper.thread.isAlive)
    }

    @Test
    @Tst("TST-SET-147.2")
    fun testSmartBrakeLightDetector_dispatchesOnHandlerThread_skipsNullSensors_andRollsBackOnFailure() {
        val mockSensorManager = mockk<SensorManager>(relaxed = true)
        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.getSystemService(Context.SENSOR_SERVICE) } returns mockSensorManager

        // 1. Both sensors null -> zero HandlerThreads started and zero registerListener calls
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) } returns null
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY) } returns null
        SmartBrakeLightDetector.startListening(mockContext, mockSensorManager)
        verify(exactly = 0) { mockSensorManager.registerListener(any(), any<Sensor>(), any<Int>(), any<Handler>()) }
        assertFalse("Must not leak HandlerThread when both sensors are null", SmartBrakeLightDetector.hasActiveImuHandlerThreadForTesting())

        // 2. Partial failure (linear accel fails) -> rolls back and shuts down HandlerThread
        val mockLinearAccel = mockk<Sensor>(relaxed = true)
        val mockGravity = mockk<Sensor>(relaxed = true)
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) } returns mockLinearAccel
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY) } returns mockGravity
        val failedHandlerSlot = slot<Handler>()
        every {
            mockSensorManager.registerListener(any(), mockLinearAccel, any<Int>(), capture(failedHandlerSlot))
        } returns false

        SmartBrakeLightDetector.startListening(mockContext, mockSensorManager)
        assertTrue(failedHandlerSlot.isCaptured)
        val failedThread = failedHandlerSlot.captured.looper.thread
        failedThread.join(2000L)
        assertFalse("Failed start must quitSafely() its HandlerThread", failedThread.isAlive)

        // 3. Happy path -> 4-arg registerListener on non-Main SmartBrakeImu HandlerThread + clean stop()
        val okHandlers = mutableListOf<Handler>()
        every {
            mockSensorManager.registerListener(any(), any<Sensor>(), any<Int>(), capture(okHandlers))
        } returns true

        SmartBrakeLightDetector.startListening(mockContext, mockSensorManager)
        assertEquals(2, okHandlers.size)
        val brakeLooper = okHandlers.first().looper
        assertNotSame(Looper.getMainLooper(), brakeLooper)
        assertTrue(brakeLooper.thread.name.contains("SmartBrakeImu"))

        SmartBrakeLightDetector.stopListening()
        verify(atLeast = 1) { mockSensorManager.unregisterListener(any<SensorEventListener>()) }
        brakeLooper.thread.join(2000L)
        assertFalse("SmartBrakeImu HandlerThread must exit after stopListening()", brakeLooper.thread.isAlive)
    }

    @Test
    @Tst("TST-SET-147.2")
    fun testSpeedAndLocationDevice_registersAccelerometerOnDedicatedHandlerThread() {
        val mockSensorManager = mockk<SensorManager>(relaxed = true)
        val mockAccel = mockk<Sensor>(relaxed = true)
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) } returns mockAccel
        val handlerSlot = slot<Handler>()
        every {
            mockSensorManager.registerListener(any(), mockAccel, any<Int>(), capture(handlerSlot))
        } returns true

        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.getSystemService(Context.SENSOR_SERVICE) } returns mockSensorManager
        every { mockContext.applicationContext } returns context

        val mockMySensorManager = mockk<MySensorManager>(relaxed = true)
        val device = object : SpeedAndLocationDevice(mockContext, mockMySensorManager, DeviceType.SPEED_AND_LOCATION_GPS) {
            fun triggerRegisterAccelerometer() = registerAccelerometer()
            override fun shutDown() { super.shutDown() }
        }
        device.triggerRegisterAccelerometer()

        assertTrue("SpeedAndLocationDevice must register accelerometer via 4-arg Handler overload", handlerSlot.isCaptured)
        val speedLooper = handlerSlot.captured.looper
        assertNotSame(Looper.getMainLooper(), speedLooper)
        assertTrue(speedLooper.thread.name.contains("SpeedLocImu"))

        device.shutDown()
        verify(atLeast = 1) { mockSensorManager.unregisterListener(any<SensorEventListener>(), mockAccel) }
        speedLooper.thread.join(2000L)
        assertFalse("SpeedLocImu HandlerThread must exit on shutDown()", speedLooper.thread.isAlive)
    }
}
