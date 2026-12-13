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

package com.atrainingtracker.banalservice.sensor

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.MyDevice
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Unit tests verifying session-bounded accumulated sensor reset (`onAccumulatorsReset()`),
 * lock-free downstream listener dispatch (`REQ-SEN-021.3`), and canonical `buildGCDataString()`
 * mapping in [MySensorManager] (`REQ-SEN-043.4`, `TST-SEN-043.4`, `ATT-10471`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MySensorManagerGcDataResetTest {

    @Test
    @Tst("TST-SEN-043.4")
    fun onAccumulatorsReset_clearsDisconnectedHrmAndRetainsLiveSensorsOutsideMonitorLock() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = MySensorManager(context)
        try {
            val clockDevice = mockDevice(DeviceType.CLOCK)
            val gpsDevice = mockDevice(DeviceType.SPEED_AND_LOCATION_GPS)
            val hrmDevice = mockDevice(DeviceType.HRM)

            val timeSensor = MySensor<Int>(clockDevice, SensorType.TIME_TOTAL)
            val speedSensor = MySensor<Double>(gpsDevice, SensorType.SPEED_mps)
            val latSensor = MySensor<Double>(gpsDevice, SensorType.LATITUDE)
            val hrSensor = MySensor<Int>(hrmDevice, SensorType.HR)

            manager.registerSensor(timeSensor)
            manager.registerSensor(speedSensor)
            manager.registerSensor(latSensor)
            manager.registerSensor(hrSensor)

            val accumulatedSensor = manager.getSensor(SensorType.ACCUMULATED_SENSORS)
            assertEquals("T-S-H---G--", accumulatedSensor.stringValue)
            assertTrue(SensorType.HR in manager.accumulatedSensorTypeSet)

            // Disconnect HRM (simulating Morning HRV Check completion before subsequent workout)
            manager.unregisterSensor(hrSensor)
            // Live sensors drop 'H', while accumulated still held 'H' prior to reset
            assertEquals("T-S-----G--", manager.getSensor(SensorType.SENSORS).stringValue)

            val observedValue = AtomicReference<String?>()
            val heldLockDuringCallback = AtomicBoolean(false)
            @Suppress("UNCHECKED_CAST")
            (accumulatedSensor as MySensor<String>).addSensorListener(
                MySensor.SensorListener<String> { value ->
                    heldLockDuringCallback.set(Thread.holdsLock(manager))
                    observedValue.set(value)
                }
            )

            // Trigger session accumulator reset
            manager.onAccumulatorsReset()

            assertFalse("Listener must execute outside synchronized(manager) (REQ-SEN-021.3)", heldLockDuringCallback.get())
            assertEquals("T-S-----G--", observedValue.get())
            assertEquals("T-S-----G--", accumulatedSensor.stringValue)
            assertFalse(SensorType.HR in manager.accumulatedSensorTypeSet)
            assertTrue(SensorType.TIME_TOTAL in manager.accumulatedSensorTypeSet)
            assertTrue(SensorType.SPEED_mps in manager.accumulatedSensorTypeSet)
            assertTrue(SensorType.LATITUDE in manager.accumulatedSensorTypeSet)
            assertFalse(SensorType.SENSORS in manager.accumulatedSensorTypeSet)
            assertFalse(SensorType.ACCUMULATED_SENSORS in manager.accumulatedSensorTypeSet)
        } finally {
            manager.shutDown()
        }
    }

    @Test
    @Tst("TST-SEN-043.4")
    fun buildGCDataString_mapsAllNineSlotsAndHandlesNullOrEmptySafely() {
        assertEquals(MySensorManager.EMPTY_GC_DATA, MySensorManager.buildGCDataString(null))
        assertEquals(MySensorManager.EMPTY_GC_DATA, MySensorManager.buildGCDataString(emptyList()))
        assertEquals(MySensorManager.EMPTY_GC_DATA, MySensorManager.buildGCDataString(listOf(null)))

        val allNine = listOf(
            SensorType.TIME_TOTAL,
            SensorType.DISTANCE_m,
            SensorType.SPEED_mps,
            SensorType.POWER,
            SensorType.HR,
            SensorType.CADENCE,
            SensorType.TORQUE,
            SensorType.ALTITUDE,
            SensorType.LONGITUDE,
            null
        )
        assertEquals("TDSPHCNAG--", MySensorManager.buildGCDataString(allNine))

        val cyclingNoHr = listOf(
            SensorType.TIME_TOTAL,
            SensorType.DISTANCE_m,
            SensorType.SPEED_mps,
            SensorType.CADENCE,
            SensorType.ALTITUDE,
            SensorType.LATITUDE
        )
        assertEquals("TDS--C-AG--", MySensorManager.buildGCDataString(cyclingNoHr))
    }

    private fun mockDevice(deviceType: DeviceType): MyDevice = mockk<MyDevice>(relaxed = true).also {
        every { it.deviceType } returns deviceType
    }
}
