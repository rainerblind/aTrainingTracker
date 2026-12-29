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

import com.atrainingtracker.banalservice.devices.MyDevice
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit tests for [MyAccumulatorSensor.resetTo] (`ATT-8917`, `REQ-FIL-031.2`, `TST-FIL-031.2`).
 */
// Linked test specs: TST-FIL-031
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MyAccumulatorSensorResetToTest {

    @Test
    fun resetTo_integerAccumulator_setsExactCompositeValueWithoutMutatingValueOrLastAbsolute() {
        val sensorManager = mockk<MySensorManager>(relaxed = true)
        every { sensorManager.getInitialValue(SensorType.TIME_LAP) } returns null
        val device = mockk<MyDevice>(relaxed = true)
        every { device.mySensorManager } returns sensorManager

        val sensor = MyIntegerAccumulatorSensor(device, SensorType.TIME_LAP, false)
        sensor.activateSensor()

        // Simulate 1865 s elapsed in Leg 1 + T2 + 15 s Run via accumulate()
        sensor.accumulate(1000)
        sensor.accumulate(2865) // mValue = 1865, mLastAbsoluteValue = 2865
        assertEquals(1865, sensor.value)

        // Contrast with reset() + setInitialValue(15) bug (which would yield 1880):
        // reset() followed by resetTo(15) MUST yield exact 15 s!
        sensor.reset()
        assertEquals(0, sensor.value)
        // Re-seed lastAbsoluteValue as active hardware tick, then test resetTo preserves it
        sensor.accumulate(2865)
        sensor.accumulate(2866) // +1 s -> value = 1, mLastAbsoluteValue = 2866
        assertEquals(1, sensor.value)

        var notifiedValue: Any? = null
        var heldLockInCallback = true
        sensor.addSensorListener { value ->
            notifiedValue = value
            heldLockInCallback = Thread.holdsLock(sensor)
        }

        sensor.resetTo(15)
        assertEquals(15, sensor.value)
        assertEquals(15, notifiedValue)
        assertFalse("Listeners must be notified outside synchronized(this) lock", heldLockInCallback)

        // Subsequent accumulate(2870) must add exact delta (2870 - 2866 = +4) -> 19!
        sensor.accumulate(2870)
        assertEquals(19, sensor.value)

        // Zero mutation of MySensorManager global initial values
        verify(exactly = 0) { sensorManager.setInitialValue(any(), any()) }
    }

    @Test
    fun resetTo_doubleAccumulator_preservesMonotonicDeltaAndInactiveGuard() {
        val sensor = MyDoubleAccumulatorSensor(null, SensorType.DISTANCE_m_LAP, false)
        sensor.activateSensor()
        sensor.accumulate(100.0)
        sensor.accumulate(14600.0) // +14500.0 m
        assertEquals(14500.0, sensor.value!!, 1e-6)

        sensor.resetTo(60.0)
        assertEquals(60.0, sensor.value!!, 1e-6)

        // Next cumulative tick adds +12.5 m -> 72.5 m (mLastAbsoluteValue preserved)
        sensor.accumulate(14612.5)
        assertEquals(72.5, sensor.value!!, 1e-6)

        // Inactive sensor updates mInitialValue without firing listeners
        sensor.deactivateSensor()
        var callbackCount = 0
        sensor.addSensorListener { callbackCount++ }
        sensor.resetTo(42.0)
        assertEquals(0, callbackCount)
        assertNull(sensor.value)
        sensor.activateSensor()
        assertEquals(42.0, sensor.value!!, 1e-6)
    }

    @Test
    @Tst("TST-FIL-100.2")
    fun ensureAtLeast_andGetCompositeValue_preserveMonotonicFloorAndLockDiscipline_tstFil100_2() {
        val sensor = MyDoubleAccumulatorSensor(null, SensorType.DISTANCE_m, false)
        sensor.activateSensor()
        sensor.accumulate(100.0)
        sensor.accumulate(105.0) // mValue = 5.0, mLastAbsoluteValue = 105.0
        assertEquals(5.0, sensor.value!!, 1e-6)
        assertEquals(5.0, sensor.compositeValue!!, 1e-6)

        var notifiedCount = 0
        var lastNotified: Any? = null
        var heldLockInCallback = true
        sensor.addSensorListener { value ->
            notifiedCount++
            lastNotified = value
            heldLockInCallback = Thread.holdsLock(sensor)
        }
        notifiedCount = 0

        // Raise floor to 17.28 m -> returns true and dispatches outside synchronized(this)
        assertTrue(sensor.ensureAtLeast(17.28))
        assertEquals(17.28, sensor.value!!, 1e-6)
        assertEquals(17.28, sensor.compositeValue!!, 1e-6)
        assertEquals(1, notifiedCount)
        assertEquals(17.28, (lastNotified as Number).toDouble(), 1e-6)
        assertFalse("ensureAtLeast must notify outside synchronized(this)", heldLockInCallback)

        // Lower, equal, null, and non-finite inputs are strict no-ops
        assertFalse(sensor.ensureAtLeast(10.0))
        assertFalse(sensor.ensureAtLeast(17.28))
        assertFalse(sensor.ensureAtLeast(null))
        assertFalse(sensor.ensureAtLeast(Double.NaN))
        assertFalse(sensor.ensureAtLeast(Double.POSITIVE_INFINITY))
        assertFalse(sensor.ensureAtLeast(Double.NEGATIVE_INFINITY))
        assertEquals(1, notifiedCount)
        assertEquals(17.28, sensor.value!!, 1e-6)

        // Subsequent accumulate(108.0) adds exact +3.0 delta -> 20.28 m (mValue & mLastAbsoluteValue preserved)
        sensor.accumulate(108.0)
        assertEquals(20.28, sensor.value!!, 1e-6)

        // Deactivated sensor exposes compositeValue and updates floor silently without listener dispatch
        sensor.deactivateSensor()
        assertNull(sensor.value)
        assertEquals(20.28, sensor.compositeValue!!, 1e-6)
        val countBeforeDeactivated = notifiedCount
        assertTrue(sensor.ensureAtLeast(25.0))
        assertEquals(countBeforeDeactivated, notifiedCount)
        assertNull(sensor.value)
        assertEquals(25.0, sensor.compositeValue!!, 1e-6)
        sensor.activateSensor()
        assertEquals(25.0, sensor.value!!, 1e-6)
    }

    @Test
    @Tst("TST-TRK-111.2")
    fun testAdjustByClamped_enforcesBoundsLockSafetyAndInitialValueIsolation_tstTrk111_2() {
        val sensorManager = mockk<MySensorManager>(relaxed = true)
        every { sensorManager.getInitialValue(SensorType.TIME_ACTIVE) } returns null
        val device = mockk<MyDevice>(relaxed = true)
        every { device.mySensorManager } returns sensorManager

        val sensor = MyIntegerAccumulatorSensor(device, SensorType.TIME_ACTIVE, true)
        sensor.activateSensor()
        for (i in 0 until 130) {
            sensor.increment(1, false)
        }
        assertEquals(130, sensor.value)

        var lastNotified: Any? = null
        var heldLockInCallback = true
        var notifyCount = 0
        sensor.addSensorListener { value ->
            lastNotified = value
            heldLockInCallback = Thread.holdsLock(sensor)
            notifyCount++
        }
        notifyCount = 0

        // Rewind by -30 s -> 100 s, notified outside synchronized(this)
        assertEquals(100, sensor.adjustByClamped(-30, 0))
        assertEquals(100, sensor.value)
        assertEquals(100, lastNotified)
        assertEquals(1, notifyCount)
        assertFalse("adjustByClamped must notify outside synchronized(this)", heldLockInCallback)

        // Advance by +5 s -> 105 s
        assertEquals(105, sensor.adjustByClamped(5, 0))
        assertEquals(105, sensor.value)
        assertEquals(2, notifyCount)

        // Clamping below minValue=0 saturates cleanly at 0 without throwing
        assertEquals(0, sensor.adjustByClamped(-500, 0))
        assertEquals(0, sensor.value)
        assertEquals(3, notifyCount)

        // No-op when already at floor emits zero redundant listener callbacks
        assertEquals(0, sensor.adjustByClamped(-10, 0))
        assertEquals(3, notifyCount)

        // Overflow safety at Integer.MAX_VALUE
        assertEquals(Integer.MAX_VALUE - 5, sensor.adjustByClamped(Integer.MAX_VALUE - 5, 0))
        assertEquals(Integer.MAX_VALUE, sensor.adjustByClamped(100, 0))

        // Zero mutation of MySensorManager global initial values
        verify(exactly = 0) { sensorManager.setInitialValue(any(), any()) }
    }
}
