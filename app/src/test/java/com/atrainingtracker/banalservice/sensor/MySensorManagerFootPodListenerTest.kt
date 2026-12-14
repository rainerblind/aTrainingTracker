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

package com.atrainingtracker.banalservice.sensor

import android.content.Context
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
import androidx.test.core.app.ApplicationProvider

/**
 * Isolation and lifecycle tests for [MySensorManager.FootPodMeasurementListener]
 * (`REQ-FIL-086.1`, `REQ-FIL-086.4`, `TST-FIL-086.4`, `ATT-10478`).
 */
@RunWith(RobolectricTestRunner::class)
class MySensorManagerFootPodListenerTest {

    @Tst("TST-FIL-086.4")
    @Test
    fun testFootPodListenerIsolationAndDisconnectCleanup() {
        assertFalse("RUN_SPEED must NEVER be classified as a cycling wheel device", MySensorManager.isWheelDevice(DeviceType.RUN_SPEED))
        assertTrue("RUN_SPEED must be classified as a foot-pod device", MySensorManager.isFootPodDevice(DeviceType.RUN_SPEED))
        assertTrue(MySensorManager.isWheelDevice(DeviceType.BIKE_SPEED))
        assertTrue(MySensorManager.isWheelDevice(DeviceType.BIKE_SPEED_AND_CADENCE))
        assertTrue(MySensorManager.isWheelDevice(DeviceType.BIKE_POWER))
        assertFalse(MySensorManager.isFootPodDevice(DeviceType.BIKE_SPEED))

        val context: Context = ApplicationProvider.getApplicationContext()
        val sensorManager = MySensorManager(context)
        try {
            val mockPodDevice = mockk<MyDevice>(relaxed = true)
            every { mockPodDevice.deviceType } returns DeviceType.RUN_SPEED
            every { mockPodDevice.deviceId } returns 42L

            val podSpeed = MySensor<Double>(mockPodDevice, SensorType.SPEED_mps)
            val podDist = MySensor<Double>(mockPodDevice, SensorType.DISTANCE_m)
            val podCadence = MySensor<Int>(mockPodDevice, SensorType.CADENCE)

            val receivedSpeeds = mutableListOf<Pair<Long, Double>>()
            val receivedDistances = mutableListOf<Pair<Long, Double>>()
            val receivedCadences = mutableListOf<Pair<Long, Double>>()
            val removedIds = mutableListOf<Long>()
            var wheelCallbacks = 0

            val footPodListener = object : MySensorManager.FootPodMeasurementListener {
                override fun onFootPodMeasurement(sensorId: Long, speedMps: Double, timestampMs: Long) {
                    receivedSpeeds.add(sensorId to speedMps)
                }
                override fun onFootPodDistance(sensorId: Long, accumulatedDistanceMeters: Double, timestampMs: Long) {
                    receivedDistances.add(sensorId to accumulatedDistanceMeters)
                }
                override fun onFootPodCadence(sensorId: Long, cadenceSpm: Double, timestampMs: Long) {
                    receivedCadences.add(sensorId to cadenceSpm)
                }
                override fun onFootPodSensorRemoved(sensorId: Long) {
                    removedIds.add(sensorId)
                }
            }
            val wheelListener = object : MySensorManager.WheelMeasurementListener {
                override fun onWheelMeasurement(speedMps: Double, variance: Double, timestampMs: Long) { wheelCallbacks++ }
                override fun onWheelDistance(accumulatedDistanceMeters: Double, timestampMs: Long) { wheelCallbacks++ }
                override fun onWheelRevolutions(deltaRevolutions: Double, totalRevolutions: Double, timestampMs: Long) { wheelCallbacks++ }
            }

            sensorManager.addWheelMeasurementListener(wheelListener)
            sensorManager.addFootPodMeasurementListener(footPodListener)
            assertTrue(sensorManager.hasFootPodMeasurementListenerForTesting(footPodListener))

            sensorManager.registerSensor(podSpeed)
            sensorManager.registerSensor(podDist)
            sensorManager.registerSensor(podCadence)
            podSpeed.activateSensor()
            podDist.activateSensor()
            podCadence.activateSensor()

            podSpeed.newValue(3.25)
            podDist.newValue(120.5)
            podCadence.newValue(176)

            assertEquals("FootPod listener must receive SPEED_mps", listOf(42L to 3.25), receivedSpeeds)
            assertEquals("FootPod listener must receive DISTANCE_m", listOf(42L to 120.5), receivedDistances)
            assertEquals("FootPod listener must receive Integer CADENCE via Number", listOf(42L to 176.0), receivedCadences)
            assertEquals("WheelMeasurementListener / iTPMS path must receive ZERO RUN_SPEED callbacks", 0, wheelCallbacks)

            sensorManager.unregisterSensor(podSpeed)
            assertTrue("unregisterSensor must notify onFootPodSensorRemoved", removedIds.contains(42L))

            sensorManager.removeFootPodMeasurementListener(footPodListener)
            assertFalse(sensorManager.hasFootPodMeasurementListenerForTesting(footPodListener))
        } finally {
            sensorManager.shutDown()
        }
    }
}
