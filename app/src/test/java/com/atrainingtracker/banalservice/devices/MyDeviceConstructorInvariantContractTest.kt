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
import android.util.Log
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.hrv.HRVMetricsDevice
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Architectural contract test guarding `MyDevice` constructor `addSensors()` invariant (`ARC-07`, `ATT-10131`).
 *
 * Verifies that live `MyDevice` subclasses do NOT overwrite sensor fields populated during
 * `super(...) -> addSensors()` with post-super `= null` field initializers.
 */
class MyDeviceConstructorInvariantContractTest {

    private lateinit var mockContext: Context
    private lateinit var mockSensorManager: MySensorManager
    private val devicesToShutDown = mutableListOf<MyDevice>()

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0

        mockkStatic(BANALService::class)
        every { BANALService.getDebug(any()) } returns false

        val mockDevicesDb = mockk<DevicesDatabaseManager>(relaxed = true)
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDb

        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        val mockIntent = mockk<Intent>(relaxed = true)
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } returns mockIntent

        mockContext = mockk(relaxed = true)
        every { mockContext.packageName } returns "com.atrainingtracker"
        mockSensorManager = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        devicesToShutDown.forEach {
            runCatching { it.shutDown() }
        }
        devicesToShutDown.clear()
        unmockkAll()
    }

    @Test
    fun liveMyDeviceSubclasses_preserveAddSensorsFieldsAfterConstruction_arc07() {
        val clock = ClockDevice(mockContext, mockSensorManager, false).also(devicesToShutDown::add)
        val battery = BatteryDevice(mockContext, mockSensorManager).also(devicesToShutDown::add)
        val hrv = HRVMetricsDevice(mockContext, mockSensorManager).also(devicesToShutDown::add)

        assertNoSensorFieldClobbered(clock)
        assertNoSensorFieldClobbered(battery)
        assertNoSensorFieldClobbered(hrv)
    }

    private fun assertNoSensorFieldClobbered(device: MyDevice) {
        val registeredSensors = device.sensors
        assertFalse(
            "${device.javaClass.simpleName} must populate sensors during addSensors()",
            registeredSensors.isEmpty()
        )
        val sensorFields = device.javaClass.declaredFields.filter { field ->
            MySensor::class.java.isAssignableFrom(field.type)
        }
        assertTrue(
            "${device.javaClass.simpleName} should declare MySensor fields matching addSensors()",
            sensorFields.isNotEmpty()
        )
        for (field in sensorFields) {
            field.isAccessible = true
            val value = field.get(device)
            assertNotNull(
                "${device.javaClass.simpleName}.${field.name} was clobbered to null after super() -> addSensors()",
                value
            )
            assertTrue(
                "${device.javaClass.simpleName}.${field.name} must belong to mSensorMap",
                registeredSensors.contains(value)
            )
        }
    }
}
