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

package com.atrainingtracker.banalservice.filters

import android.content.Context
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.devices.DeviceManager
import com.atrainingtracker.banalservice.devices.MyDevice
import com.atrainingtracker.banalservice.sensor.MyAccumulatorSensor
import com.atrainingtracker.banalservice.sensor.MyDoubleAccumulatorSensor
import com.atrainingtracker.banalservice.sensor.MyIntegerAccumulatorSensor
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.BinaryOperator

/**
 * Behavioral & concurrency verification suite for `ATT-10114` (`REQ-TRK-102`, `TST-TRK-102`):
 * - Central finite-value gates across `MySensor`, `MyAccumulatorSensor`, and all numeric filters
 * - `AverageFilter` auto-pause gating via `TrainingApplication.isRecordingSuspended()`
 * - Injectable monotonic clock in `TimedMovingAverageFilter` (immune to wall-clock jumps & plain-JVM safe)
 * - `NumberedMovingAverageFilter` `size <= 0` lower-bound clamping & `FilterManager` constant sanitization
 * - Immutable `FilterData` map-key preservation & lookup symmetry in `FilterManager`
 * - Per-sensor serialized notification ordering in `MyAccumulatorSensor` (`mNotificationLock -> this`)
 */
class SensorAndFilterHardeningTest {

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Tst("TST-TRK-102.1")
    @Test
    fun mySensor_nonFiniteValuesDroppedWhileNullAndValidAccepted_tstTrk102_1() {
        // Plain JVM without mocking android.util.Log: rate-limited drop logging must never throw.
        val doubleSensor = MySensor<Double>(null, SensorType.SPEED_mps)
        val received = mutableListOf<Double?>()
        doubleSensor.addSensorListener { v -> received.add(v as? Double) }
        received.clear()

        doubleSensor.newValue(5.5)
        val validTimestamp = doubleSensor.lastUpdateTimestamp
        assertEquals(5.5, doubleSensor.value!!, 1e-9)
        assertEquals(listOf<Double?>(5.5), received)

        // Inject non-finite Double values (including >60 drops to exercise rate-limiting modulo 60)
        repeat(65) { i ->
            val bad = when (i % 3) {
                0 -> Double.NaN
                1 -> Double.POSITIVE_INFINITY
                else -> Double.NEGATIVE_INFINITY
            }
            doubleSensor.newValue(bad)
        }
        assertEquals(5.5, doubleSensor.value!!, 1e-9)
        assertEquals(validTimestamp, doubleSensor.lastUpdateTimestamp)
        assertEquals("Non-finite inputs must not notify listeners", listOf<Double?>(5.5), received)

        // Float non-finite values dropped cleanly
        val floatSensor = MySensor<Float>(null, SensorType.SPEED_mps)
        floatSensor.newValue(3.25f)
        floatSensor.newValue(Float.NaN)
        floatSensor.newValue(Float.POSITIVE_INFINITY)
        floatSensor.newValue(Float.NEGATIVE_INFINITY)
        assertEquals(3.25f, floatSensor.value!!, 1e-6f)

        // Custom Number whose doubleValue() is NaN dropped cleanly
        val numberSensor = MySensor<Number>(null, SensorType.SPEED_mps)
        numberSensor.newValue(42)
        val badNumber = object : Number() {
            override fun toByte(): Byte = 0
            override fun toDouble(): Double = Double.NaN
            override fun toFloat(): Float = Float.NaN
            override fun toInt(): Int = 0
            override fun toLong(): Long = 0L
            override fun toShort(): Short = 0
        }
        numberSensor.newValue(badNumber)
        assertEquals(42, numberSensor.value)

        // Null clear/disconnect contract remains intact (REQ-FIL-038)
        doubleSensor.newValue(null)
        assertNull(doubleSensor.value)
        assertEquals(listOf<Double?>(5.5, null), received)

        // Non-numeric String sensor unaffected
        val stringSensor = MySensor<String>(null, SensorType.SENSORS)
        stringSensor.newValue("GPS")
        assertEquals("GPS", stringSensor.value)
    }

    @Tst("TST-TRK-102.1")
    @Test
    fun myAccumulatorSensor_nonFiniteInputsNeverPoisonOrFreezeAccumulation_tstTrk102_1() {
        val sensor = MyDoubleAccumulatorSensor(null, SensorType.DISTANCE_m, false)
        sensor.activateSensor()

        // Valid baseline + delta
        sensor.accumulate(100.0)
        sensor.accumulate(125.0)
        assertEquals(25.0, sensor.value!!, 1e-9)

        // Non-finite & null inputs to accumulate() must be dropped WITHOUT overwriting mLastAbsoluteValue
        sensor.accumulate(Double.NaN)
        sensor.accumulate(Double.POSITIVE_INFINITY)
        sensor.accumulate(Double.NEGATIVE_INFINITY)
        sensor.accumulate(null)
        assertEquals(25.0, sensor.value!!, 1e-9)

        // Next valid accumulate() computes exact delta from preserved 125.0 -> +15.0 = 40.0
        sensor.accumulate(140.0)
        assertEquals(40.0, sensor.value!!, 1e-9)

        // Negative increment path on plain JVM (unmocked Log.w) must not throw
        sensor.accumulate(10.0)
        assertEquals(40.0, sensor.value!!, 1e-9)

        // Non-finite & null inputs to increment(), setInitialValue(), resetTo(), deprecated newValue()
        sensor.increment(Double.NaN)
        sensor.increment(Double.POSITIVE_INFINITY)
        sensor.increment(Double.NEGATIVE_INFINITY)
        sensor.increment(null)
        sensor.setInitialValue(Double.NaN)
        sensor.setInitialValue(Double.POSITIVE_INFINITY)
        sensor.setInitialValue(null)
        sensor.resetTo(Double.NaN)
        sensor.resetTo(Double.NEGATIVE_INFINITY)
        sensor.resetTo(null)
        @Suppress("DEPRECATION")
        sensor.newValue(null)
        @Suppress("DEPRECATION")
        sensor.newValue(Double.NaN)
        assertEquals(40.0, sensor.value!!, 1e-9)

        // Overflow guard: adding Double.MAX_VALUE twice must not poison accumulator to +Infinity
        val overflowSensor = MyDoubleAccumulatorSensor(null, SensorType.DISTANCE_m, false)
        overflowSensor.activateSensor()
        overflowSensor.increment(Double.MAX_VALUE)
        overflowSensor.increment(Double.MAX_VALUE)
        assertTrue(overflowSensor.value!!.isFinite())
        assertEquals(Double.MAX_VALUE, overflowSensor.value!!, 0.0)

        // Constructor initial value rejects NaN and Float post-cast overflow (Double.MAX_VALUE -> Float +Inf)
        val mockManager = mockk<MySensorManager>()
        every { mockManager.getInitialValue(SensorType.DISTANCE_m) } returns Double.NaN
        val mockDevice = mockk<MyDevice>()
        every { mockDevice.mySensorManager } returns mockManager
        val nanSeeded = MyDoubleAccumulatorSensor(mockDevice, SensorType.DISTANCE_m, false)
        assertEquals(0.0, nanSeeded.value!!, 1e-9)

        every { mockManager.getInitialValue(SensorType.DISTANCE_m) } returns Double.MAX_VALUE
        val floatSensor = MyAccumulatorSensor(
            mockDevice,
            SensorType.DISTANCE_m,
            false,
            0.0f,
            BinaryOperator { a, b -> a + b },
            BinaryOperator { a, b -> a - b }
        )
        assertEquals(0.0f, floatSensor.value!!, 1e-6f)
    }

    @Tst("TST-TRK-102.1")
    @Test
    fun allNumericFilters_nonFiniteInputsAndAutoPauseInAverageFilter_tstTrk102_1() {
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false

        // 1. ExponentialSmoothingFilter: drops NaN/±Inf in newValue() & preserves state on reseed(NaN)
        val exp = ExponentialSmoothingFilter("dev", SensorType.POWER, 0.5)
        exp.newValue(Double.NaN)
        assertFalse(exp.isInitialized)
        exp.newValue(200.0)
        exp.newValue(Double.NaN)
        exp.newValue(Double.POSITIVE_INFINITY)
        exp.newValue(Double.NEGATIVE_INFINITY)
        exp.reseed(Double.NaN)
        exp.reseed(Double.POSITIVE_INFINITY)
        assertTrue(exp.isInitialized)
        assertEquals(200.0, exp.filteredValue.toDouble(), 1e-9)
        exp.newValue(300.0)
        assertEquals(250.0, exp.filteredValue.toDouble(), 1e-9)

        // 2. AverageFilter: drops NaN/±Inf, guards sum overflow, AND gates on isRecordingSuspended() (auto-pause)
        val avg = AverageFilter("dev", SensorType.POWER)
        avg.newValue(Double.NaN)
        avg.newValue(Double.POSITIVE_INFINITY)
        assertNull(avg.filteredValue)
        avg.newValue(100.0)
        avg.newValue(200.0)
        assertEquals(150.0, avg.filteredValue!!.toDouble(), 1e-9)

        // Auto-pause active (isPaused == false, isAutoPaused == true -> isRecordingSuspended == true)
        every { TrainingApplication.isAutoPaused() } returns true
        avg.newValue(900.0)
        assertEquals("AverageFilter must ignore samples during auto-pause", 150.0, avg.filteredValue!!.toDouble(), 1e-9)

        // Resume auto-pause + overflow guard
        every { TrainingApplication.isAutoPaused() } returns false
        avg.reseed(Double.NaN)
        assertEquals("reseed(NaN) must not wipe AverageFilter history", 150.0, avg.filteredValue!!.toDouble(), 1e-9)
        val overflowAvg = AverageFilter("dev", SensorType.POWER)
        overflowAvg.newValue(Double.MAX_VALUE)
        overflowAvg.newValue(Double.MAX_VALUE)
        assertTrue(overflowAvg.filteredValue!!.toDouble().isFinite())

        // 3. MaxValueFilter: first-sample NaN/±Inf never latches mIsInitialized or poisons max
        val maxFilter = MaxValueFilter("dev", SensorType.TEMPERATURE)
        maxFilter.newValue(Double.NaN)
        maxFilter.newValue(Double.POSITIVE_INFINITY)
        assertFalse(maxFilter.isInitialized)
        maxFilter.newValue(-4.0)
        assertTrue(maxFilter.isInitialized)
        assertEquals(-4.0, maxFilter.filteredValue.toDouble(), 1e-9)
        maxFilter.newValue(Double.NaN)
        maxFilter.newValue(Double.POSITIVE_INFINITY)
        assertEquals(-4.0, maxFilter.filteredValue.toDouble(), 1e-9)

        // 4. TimedMovingAverageFilter: drops NaN/±Inf in newValue, reseed, shiftValues, and shift overflow
        var mono = 10_000L
        val timed = TimedMovingAverageFilter("dev", SensorType.ALTITUDE, 10L) { mono }
        timed.newValue(Double.NaN)
        timed.newValue(Double.POSITIVE_INFINITY)
        assertNull(timed.filteredValue)
        timed.newValue(500.0)
        timed.newValue(Double.NaN)
        timed.reseed(Double.NaN)
        timed.shiftValues(Double.NaN)
        timed.shiftValues(Double.POSITIVE_INFINITY)
        assertEquals(500.0, timed.filteredValue!!.toDouble(), 1e-9)
        val shiftOverflow = TimedMovingAverageFilter("dev", SensorType.ALTITUDE, 10L) { mono }
        shiftOverflow.newValue(Double.MAX_VALUE)
        shiftOverflow.shiftValues(Double.MAX_VALUE)
        assertTrue(shiftOverflow.filteredValue!!.toDouble().isFinite())

        // 5. NumberedMovingAverageFilter: drops NaN/±Inf in newValue & reseed
        val numbered = NumberedMovingAverageFilter("dev", SensorType.HR, 3)
        numbered.newValue(Double.NaN)
        numbered.newValue(Double.NEGATIVE_INFINITY)
        assertNull(numbered.filteredValue)
        numbered.newValue(140.0)
        numbered.newValue(Double.NaN)
        numbered.reseed(Double.POSITIVE_INFINITY)
        assertEquals(140.0, numbered.filteredValue!!.toDouble(), 1e-9)
    }

    @Tst("TST-TRK-102.1")
    @Test
    fun maxValueFilter_autoPauseAndNonFiniteInputsIgnored_tstTrk102_1() {
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns true

        val maxFilter = MaxValueFilter("dev", SensorType.POWER)
        // Auto-pause active (isPaused == false, isAutoPaused == true -> isRecordingSuspended == true):
        // initial samples must NOT seed mIsInitialized or mMaxValue.
        maxFilter.newValue(450.0)
        assertFalse("MaxValueFilter must ignore samples during auto-pause before seeding", maxFilter.isInitialized)

        // Resume active recording: valid sample seeds cleanly
        every { TrainingApplication.isAutoPaused() } returns false
        maxFilter.newValue(250.0)
        assertTrue(maxFilter.isInitialized)
        assertEquals(250.0, maxFilter.filteredValue.toDouble(), 1e-9)

        // Re-enter auto-pause: higher samples must be ignored
        every { TrainingApplication.isAutoPaused() } returns true
        maxFilter.newValue(999.0)
        assertEquals("MaxValueFilter must ignore higher samples during auto-pause", 250.0, maxFilter.filteredValue.toDouble(), 1e-9)

        // Resume active recording: non-finite values dropped & reseed(NaN) preserves state; valid higher value updates max
        every { TrainingApplication.isAutoPaused() } returns false
        maxFilter.newValue(Double.NaN)
        maxFilter.newValue(Double.POSITIVE_INFINITY)
        maxFilter.newValue(Double.NEGATIVE_INFINITY)
        maxFilter.newValue(Float.NaN)
        maxFilter.reseed(Double.NaN)
        assertEquals(250.0, maxFilter.filteredValue.toDouble(), 1e-9)

        maxFilter.newValue(310.0)
        assertEquals(310.0, maxFilter.filteredValue.toDouble(), 1e-9)
    }

    @Tst("TST-TRK-102.2")
    @Test
    fun timedMovingAverageFilter_injectableMonotonicClockTrimsDeterministicallyAndSurvivesWallClockJumps_tstTrk102_2() {
        var monoMs = 10_000L
        val filter = TimedMovingAverageFilter("dev", SensorType.POWER, 5L) { monoMs }

        filter.newValue(100.0) // t = 10_000
        monoMs = 14_000L
        filter.newValue(200.0) // t = 14_000
        monoMs = 15_000L
        filter.newValue(300.0) // t = 15_000 (threshold = 10_000 -> all 3 retained)
        assertEquals(200.0, filter.filteredValue!!.toDouble(), 1e-9)

        // Advance monotonic time to 19_500 (threshold = 14_500 -> 10_000 & 14_000 expire, 15_000 retained)
        monoMs = 19_500L
        assertEquals(300.0, filter.filteredValue!!.toDouble(), 1e-9)

        // Advance past window (threshold = 15_001 -> queue empties, returns null per Rule 50)
        monoMs = 20_001L
        assertNull(filter.filteredValue)

        // reseed() stamps using monotonic clock and expires deterministically
        filter.reseed(438.0) // t = 20_001
        monoMs = 24_999L
        assertEquals(438.0, filter.filteredValue!!.toDouble(), 1e-9)
        monoMs = 25_002L
        assertNull(filter.filteredValue)

        // Window bounds: seconds <= 0 clamped to 1L; Long.MAX_VALUE clamped without multiplication overflow
        val zeroWindow = TimedMovingAverageFilter("dev", SensorType.POWER, 0L) { monoMs }
        assertEquals(1.0, zeroWindow.filterConstant, 1e-9)
        val hugeWindow = TimedMovingAverageFilter("dev", SensorType.POWER, Long.MAX_VALUE) { monoMs }
        hugeWindow.newValue(123.0)
        assertEquals(123.0, hugeWindow.filteredValue!!.toDouble(), 1e-9)

        // Default 3-arg constructor works on plain JVM (no Robolectric) via ClockDevice::getMonotonicTimeMs
        val defaultClockFilter = TimedMovingAverageFilter("dev", SensorType.POWER, 10L)
        defaultClockFilter.newValue(250.0)
        assertEquals(250.0, defaultClockFilter.filteredValue!!.toDouble(), 1e-9)
    }

    @Tst("TST-TRK-102.3")
    @Test
    fun numberedMovingAverageFilter_nonPositiveSizeClampedWithoutCrash_tstTrk102_3() {
        for (badSize in intArrayOf(0, -1, -50)) {
            val filter = NumberedMovingAverageFilter("dev", SensorType.SPEED_mps, badSize)
            assertEquals("size <= 0 must clamp to 1", 1.0, filter.filterConstant, 1e-9)
            filter.newValue(10.0)
            assertEquals(10.0, filter.filteredValue!!.toDouble(), 1e-9)
            filter.newValue(25.0)
            assertEquals(25.0, filter.filteredValue!!.toDouble(), 1e-9)
        }

        // FilterManager sanitizes non-finite and <= 0 filterConstant values for MOVING_AVERAGE_NUMBER & TIME
        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null
        mockkConstructor(IntentFilter::class)
        val ctx = mockk<Context>(relaxed = true)
        val deviceManager = mockk<DeviceManager>(relaxed = true)
        val sensorManager = mockk<MySensorManager>(relaxed = true)
        val hrSensor = MySensor<Double>(null, SensorType.HR)
        every { sensorManager.getSensor(SensorType.HR) } returns hrSensor

        val filterManager = FilterManager(ctx, deviceManager, sensorManager)
        for (badConst in doubleArrayOf(0.0, -3.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            val freshSensor = MySensor<Double>(null, SensorType.HR)
            every { sensorManager.getSensor(SensorType.HR) } returns freshSensor

            val numData = FilterData(null, SensorType.HR, FilterType.MOVING_AVERAGE_NUMBER, badConst)
            val timeData = FilterData(null, SensorType.HR, FilterType.MOVING_AVERAGE_TIME, badConst)
            filterManager.createFilter(numData)
            filterManager.createFilter(timeData)

            freshSensor.newValue(160.0)
            assertEquals(160.0, (filterManager.getFilteredSensorData(numData)?.value as Number).toDouble(), 1e-9)
            assertEquals(160.0, (filterManager.getFilteredSensorData(timeData)?.value as Number).toDouble(), 1e-9)
        }
    }

    @Tst("TST-TRK-102.3")
    @Test
    fun filterManager_nonFilterableFilterDataNotMutatedAndLookupSymmetric_tstTrk102_3() {
        assertFalse("LAP_NR must be non-filterable for this test", SensorType.LAP_NR.filteringPossible)
        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null
        mockkConstructor(IntentFilter::class)

        val ctx = mockk<Context>(relaxed = true)
        val deviceManager = mockk<DeviceManager>(relaxed = true)
        val sensorManager = mockk<MySensorManager>(relaxed = true)
        val lapSensor = MyIntegerAccumulatorSensor(null, SensorType.LAP_NR, false, 1)
        every { sensorManager.getSensor(SensorType.LAP_NR) } returns lapSensor

        val filterManager = FilterManager(ctx, deviceManager, sensorManager)
        val rawKey = FilterData(null, SensorType.LAP_NR, FilterType.AVERAGE, 1.0)
        val originalHashCode = rawKey.hashCode()
        val originalHashKey = rawKey.hashKey
        val callerMap = hashMapOf(rawKey to "lap-tile")
        val callerSet = hashSetOf(rawKey)

        filterManager.createFilter(rawKey)

        // Caller's FilterData and HashMap/HashSet keys must remain completely intact
        assertEquals(FilterType.AVERAGE, rawKey.filterType)
        assertEquals(originalHashCode, rawKey.hashCode())
        assertEquals(originalHashKey, rawKey.hashKey)
        assertEquals("lap-tile", callerMap[rawKey])
        assertTrue(rawKey in callerSet)

        // Lookup, shiftFilter, and reseedFilter using original unmutated FilterData must resolve symmetrically
        lapSensor.increment(2) // 1 + 2 = 3
        val data = filterManager.getFilteredSensorData(rawKey)
        assertNotNull("Lookup with original unmutated FilterData must succeed", data)
        assertEquals(3, data!!.value)
        assertEquals(FilterType.INSTANTANEOUS, data.filterType)

        filterManager.shiftFilter(rawKey, 1.0)
        filterManager.reseedFilter(rawKey, 5)
        assertEquals(5, filterManager.getFilteredSensorData(rawKey)?.value)
    }

    @Tst("TST-TRK-102.4")
    @Test
    fun myAccumulatorSensor_concurrentResetAndIncrementNeverDeliverOutOfOrderTotals_tstTrk102_4() {
        // Part 1: Deterministic barrier test proving increment(1) finishes notifying BEFORE reset() mutates & notifies 0
        val sensor = MyIntegerAccumulatorSensor(null, SensorType.TIME_LAP, false, 0)
        sensor.activateSensor()
        sensor.increment(41) // baseline = 41

        val inIncrementCallback = CountDownLatch(1)
        val releaseIncrementCallback = CountDownLatch(1)
        val observed = CopyOnWriteArrayList<Int>()
        val heldThisLock = AtomicBoolean(false)
        val reentrantReadSucceeded = AtomicBoolean(false)
        val armed = AtomicBoolean(true)

        sensor.addSensorListener { v ->
            val intVal = v as? Int ?: return@addSensorListener
            if (Thread.holdsLock(sensor)) {
                heldThisLock.set(true)
            }
            if (intVal == 42 && armed.compareAndSet(true, false)) {
                // Re-entrant getValue() inside callback must succeed without deadlock
                reentrantReadSucceeded.set(sensor.value == 42)
                inIncrementCallback.countDown()
                assertTrue(releaseIncrementCallback.await(5, TimeUnit.SECONDS))
            }
            observed.add(intVal)
        }
        observed.clear()

        val executor = Executors.newFixedThreadPool(2)
        try {
            val incFuture = executor.submit { sensor.increment(1) }
            assertTrue("increment(1) callback must start", inIncrementCallback.await(5, TimeUnit.SECONDS))

            // Start reset() concurrently while Thread A is inside listener.newValue(42)
            val resetStarted = CountDownLatch(1)
            val resetDone = CountDownLatch(1)
            val resetFuture = executor.submit {
                resetStarted.countDown()
                sensor.reset()
                resetDone.countDown()
            }
            assertTrue(resetStarted.await(5, TimeUnit.SECONDS))
            // Reset MUST still be blocked on mNotificationLock (not overtaking 42 -> 0!)
            assertFalse("reset() must wait for in-flight increment notification", resetDone.await(120, TimeUnit.MILLISECONDS))

            releaseIncrementCallback.countDown()
            incFuture.get(5, TimeUnit.SECONDS)
            resetFuture.get(5, TimeUnit.SECONDS)

            assertEquals("Listeners must strictly observe [42, 0] and never [0, 42]", listOf(42, 0), observed)
            assertFalse("Listeners must never hold synchronized(this)", heldThisLock.get())
            assertTrue("Re-entrant getValue() inside callback must succeed", reentrantReadSucceeded.get())
        } finally {
            executor.shutdownNow()
        }

        // Part 2: Multi-threaded contention stress (increment/accumulate vs reset/resetTo/setInitialValue)
        val stressSensor = MyIntegerAccumulatorSensor(null, SensorType.TIME_LAP, false, 0)
        stressSensor.activateSensor()
        val stressLockHeld = AtomicBoolean(false)
        val outOfOrderAfterReset = AtomicInteger(0)
        val lastNotified = AtomicInteger(0)
        val errors = CopyOnWriteArrayList<Throwable>()

        stressSensor.addSensorListener { v ->
            val cur = v as? Int ?: return@addSensorListener
            if (Thread.holdsLock(stressSensor)) {
                stressLockHeld.set(true)
            }
            val prev = lastNotified.getAndSet(cur)
            // After reset() emits 0, the very next notification cannot jump > 1 unless resetTo/setInitialValue fired;
            // here we strictly test increment(1) + reset() ordering so from 0 only 0 or 1 is legal!
            if (prev == 0 && cur > 1) {
                outOfOrderAfterReset.incrementAndGet()
            }
        }

        val pool = Executors.newFixedThreadPool(6)
        val start = CountDownLatch(1)
        val done = CountDownLatch(6)
        for (t in 0 until 6) {
            pool.submit {
                try {
                    start.await()
                    for (i in 0 until 400) {
                        if (t < 4) {
                            stressSensor.increment(1)
                        } else if (i % 5 == 0) {
                            stressSensor.reset()
                        }
                    }
                } catch (e: Throwable) {
                    errors.add(e)
                } finally {
                    done.countDown()
                }
            }
        }
        start.countDown()
        assertTrue("Stress test timed out", done.await(15, TimeUnit.SECONDS))
        pool.shutdownNow()
        assertTrue("Unexpected concurrency error: ${errors.firstOrNull()}", errors.isEmpty())
        assertFalse("Listeners must never hold synchronized(this)", stressLockHeld.get())
        assertEquals("Zero stale pre-reset totals may arrive after reset() emits 0", 0, outOfOrderAfterReset.get())
    }
}
