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
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.Log
import com.atrainingtracker.banalservice.odometry.PhoneCarriageClassifier
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests verifying [AttFusedDeviceHardwareHelper.registerImuSensors] rollback contract
 * on partial registration failure (`RES-03`, `ATT-10131`, `REQ-FIL-064`).
 */
class AttFusedDeviceHardwareHelperTest {

    private lateinit var mockContext: Context
    private lateinit var mockSensorManager: SensorManager
    private lateinit var mockListener: SensorEventListener
    private lateinit var mockClassifier: PhoneCarriageClassifier
    private lateinit var mockAccel: Sensor
    private lateinit var mockGyro: Sensor

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0

        mockkObject(AttFusedPreferences)
        every { AttFusedPreferences.isEffectiveGyroActive(any()) } returns true

        mockContext = mockk(relaxed = true)
        mockSensorManager = mockk(relaxed = true)
        mockListener = mockk(relaxed = true)
        mockClassifier = mockk(relaxed = true)
        mockAccel = mockk(relaxed = true)
        mockGyro = mockk(relaxed = true)

        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) } returns mockAccel
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) } returns mockGyro
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) } returns null
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) } returns null
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE) } returns null
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) } returns null
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun registerImuSensors_rollsBackPartialRegistrationsWhenGyroThrows_res03() {
        every {
            mockSensorManager.registerListener(mockListener, mockAccel, SensorManager.SENSOR_DELAY_GAME)
        } returns true
        every {
            mockSensorManager.registerListener(mockListener, mockGyro, SensorManager.SENSOR_DELAY_GAME)
        } throws IllegalStateException("HAL registration failed")

        var accelCallbackCount = 0
        val req = AttFusedDeviceHardwareHelper.ImuRegistrationRequest(
            context = mockContext,
            sensorManager = mockSensorManager,
            listener = mockListener,
            includePressure = false,
            hasStepPermission = false,
            classifier = mockClassifier,
            tag = "AttFusedDeviceHardwareHelperTest",
            onAccelRegistered = { accelCallbackCount++ }
        )

        val result = AttFusedDeviceHardwareHelper.registerImuSensors(req)

        assertFalse("Partial registration failure must return false", result)
        assertTrue("onAccelRegistered must NOT fire when partial registration rolls back", accelCallbackCount == 0)
        verify(exactly = 1) { mockSensorManager.unregisterListener(mockListener, mockAccel) }
        verify(exactly = 0) { mockSensorManager.unregisterListener(mockListener) }
        verify(exactly = 1) { mockClassifier.setStepDetectorRegistered(false) }
    }

    @Test
    fun registerImuSensors_succeedsWithoutRollbackWhenAllSensorsRegister() {
        every {
            mockSensorManager.registerListener(mockListener, mockAccel, SensorManager.SENSOR_DELAY_GAME)
        } returns true
        every {
            mockSensorManager.registerListener(mockListener, mockGyro, SensorManager.SENSOR_DELAY_GAME)
        } returns true

        var accelCallbackCount = 0
        val req = AttFusedDeviceHardwareHelper.ImuRegistrationRequest(
            context = mockContext,
            sensorManager = mockSensorManager,
            listener = mockListener,
            includePressure = false,
            hasStepPermission = false,
            classifier = mockClassifier,
            tag = "AttFusedDeviceHardwareHelperTest",
            onAccelRegistered = { accelCallbackCount++ }
        )

        val result = AttFusedDeviceHardwareHelper.registerImuSensors(req)

        assertTrue("Full registration must return true", result)
        assertTrue("onAccelRegistered must fire once after all registrations succeed", accelCallbackCount == 1)
        verify(exactly = 0) { mockSensorManager.unregisterListener(any<SensorEventListener>()) }
        verify(exactly = 0) { mockSensorManager.unregisterListener(any<SensorEventListener>(), any<Sensor>()) }
    }
}
