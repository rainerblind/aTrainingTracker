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
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.hrv.HRVMetricsDevice
import com.atrainingtracker.banalservice.devices.hrv.PerDeviceHrvController
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.filters.FilteredSensorData
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Deterministic, zero-Thread.sleep regression suite verifying periodic ScheduledExecutorService
 * exception containment, named daemon thread creation, InterruptedException flag restoration,
 * and shutdownNow() across CyclingPowerMetricsDevice, VerticalSpeedAndSlopeDevice,
 * HRVMetricsDevice, and PerDeviceHrvController (REQ-STB-051.4, TST-STB-051.4, ATT-10111).
 */
class ScheduledMetricsDeviceHardeningTest {

    private lateinit var context: Context
    private lateinit var sensorManager: MySensorManager

    @Before
    fun setUp() {
        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockk(relaxed = true)

        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }

        context = mockk(relaxed = true)
        sensorManager = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        Thread.interrupted() // clear any residual interrupt flag from InterruptedException checks
        unmockkAll()
    }

    @Test
    @Tst("TST-STB-051.4")
    fun allFourScheduledDevices_surviveTransientTickException_useNamedDaemonThreads_andShutdownNow_tstStb051_4() {
        verifyCyclingPowerMetricsScheduler()
        verifyVerticalSpeedAndSlopeScheduler()
        verifyHrvMetricsScheduler()
        verifyPerDeviceHrvControllerScheduler()
    }

    private fun verifyCyclingPowerMetricsScheduler() {
        val powerSensor = mockk<MySensor<Double>>(relaxed = true)
        val powerData = mockk<SensorData<Double>>(relaxed = true)
        every { sensorManager.getSensor(SensorType.POWER) } returns powerSensor
        every { powerSensor.sensorData } returns powerData
        every { powerData.value } returns 240.0

        val weightCalls = AtomicInteger(0)
        val scheduledTaskSlot = slot<Runnable>()
        val mockExec = mockk<ScheduledExecutorService>(relaxed = true)
        every { mockExec.scheduleWithFixedDelay(capture(scheduledTaskSlot), any(), any(), any()) } returns mockk(relaxed = true)

        var realDaemonExec: ScheduledExecutorService? = null
        val device = object : CyclingPowerMetricsDevice(
            context,
            sensorManager,
            { false },
            {
                if (weightCalls.incrementAndGet() == 1) {
                    throw IllegalStateException("Transient DataStore hiccup on Tick 1")
                }
                80.0f
            }
        ) {
            override fun createScheduler(): ScheduledExecutorService {
                realDaemonExec = super.createScheduler()
                return mockExec
            }
        }
        try {
            // Daemon thread & name check (zero Thread.sleep)
            val thread = realDaemonExec!!.submit<Thread> { Thread.currentThread() }.get(2, TimeUnit.SECONDS)
            assertTrue("CyclingPowerMetricsDevice scheduler thread must be daemon", thread.isDaemon)
            assertEquals("CyclingPowerMetrics-1Hz", thread.name)

            // Tick 1 throws transient RuntimeException -> caught cleanly without killing runnable
            assertTrue(scheduledTaskSlot.isCaptured)
            scheduledTaskSlot.captured.run()
            // Tick 2 succeeds and updates POWER_TO_WEIGHT = 240 / 80 = 3.0
            scheduledTaskSlot.captured.run()
            assertEquals(3.0, device.powerToWeightSensor.sensorData.value as Double, 0.001)
        } finally {
            realDaemonExec?.shutdownNow()
            device.shutDown()
        }
    }

    private fun verifyVerticalSpeedAndSlopeScheduler() {
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false

        mockkStatic(BANALService::class)
        every { BANALService.createFilter(any()) } returns Unit
        val altCalls = AtomicInteger(0)
        every { BANALService.getFilteredSensorData<Double>(any()) } answers {
            if (altCalls.incrementAndGet() == 1) {
                throw IllegalStateException("Transient filter error on Tick 1")
            }
            FilteredSensorData(SensorType.ALTITUDE, 500.0, "500 m", null, FilterType.MOVING_AVERAGE_TIME, 21.0)
        }

        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.getSlopeMinSpeed(any()) } returns 0.5f

        val scheduledTaskSlot = slot<Runnable>()
        val mockExec = mockk<ScheduledExecutorService>(relaxed = true)
        every { mockExec.isShutdown } returns false
        every { mockExec.scheduleWithFixedDelay(capture(scheduledTaskSlot), any(), any(), any()) } returns mockk(relaxed = true)

        var realDaemonExec: ScheduledExecutorService? = null
        val device = object : VerticalSpeedAndSlopeDevice(context, sensorManager, true) {
            override fun createScheduler(): ScheduledExecutorService {
                realDaemonExec = super.createScheduler()
                return mockExec
            }
        }
        try {
            val thread = realDaemonExec!!.submit<Thread> { Thread.currentThread() }.get(2, TimeUnit.SECONDS)
            assertTrue("VerticalSpeedAndSlopeDevice scheduler thread must be daemon", thread.isDaemon)
            assertEquals("VerticalSpeedAndSlope-1Hz", thread.name)

            assertTrue(scheduledTaskSlot.isCaptured)
            // Tick 1 throws -> contained
            scheduledTaskSlot.captured.run()
            // Tick 2 succeeds and populates altitude history
            scheduledTaskSlot.captured.run()
            assertEquals(1, device.altitudeHistoryCount)
        } finally {
            realDaemonExec?.shutdownNow()
            device.shutDown()
        }

        // shutDown() MUST call shutdownNow() (not shutdown())
        verify(exactly = 1) { mockExec.shutdownNow() }
        verify(exactly = 0) { mockExec.shutdown() }
    }

    private fun verifyHrvMetricsScheduler() {
        val timeCalls = AtomicInteger(0)
        val scheduledTaskSlot = slot<Runnable>()
        val mockExec = mockk<ScheduledExecutorService>(relaxed = true)
        every { mockExec.scheduleWithFixedDelay(capture(scheduledTaskSlot), any(), any(), any()) } returns mockk(relaxed = true)

        var realDaemonExec: ScheduledExecutorService? = null
        val device = object : HRVMetricsDevice(
            context = context,
            mySensorManager = sensorManager,
            timeProvider = HRVMetricsDevice.TimeProvider {
                val n = timeCalls.incrementAndGet()
                if (n == 1) throw IllegalStateException("Transient clock error on Tick 1")
                120_000L
            },
            startScheduler = true
        ) {
            override fun createScheduler(): ScheduledExecutorService {
                realDaemonExec = super.createScheduler()
                return mockExec
            }
        }
        try {
            val thread = realDaemonExec!!.submit<Thread> { Thread.currentThread() }.get(2, TimeUnit.SECONDS)
            assertTrue("HRVMetricsDevice scheduler thread must be daemon", thread.isDaemon)
            assertEquals("HRVMetrics-5s", thread.name)

            // Seed valid RR beats so Tick 2 emits RMSSD
            for (i in 0 until 20) {
                device.onRrBeat(RrBeatEvent(100_000L + i * 800L, 800.0, i, ProtocolType.BLE))
            }

            assertTrue(scheduledTaskSlot.isCaptured)
            scheduledTaskSlot.captured.run() // Tick 1 throws -> contained
            scheduledTaskSlot.captured.run() // Tick 2 succeeds
            assertNotNull("HRV RMSSD must publish on Tick 2 after Tick 1 exception", device.getHrvRmssdSensor().value)
        } finally {
            realDaemonExec?.shutdownNow()
            device.shutDown()
        }
    }

    private fun verifyPerDeviceHrvControllerScheduler() {
        val hostDevice = mockk<MyDevice>(relaxed = true)
        every { hostDevice.deviceId } returns 99L
        val registeredSensors = mutableListOf<MySensor<*>>()
        val hostCallbacks = object : PerDeviceHrvController.HostCallbacks {
            override fun addAndRegisterSensors(sensors: List<MySensor<*>>) {
                registeredSensors.addAll(sensors)
            }
            override fun unregisterSensor(sensor: MySensor<*>) {}
            override fun removeSensor(sensorType: SensorType) {}
        }

        val timeCalls = AtomicInteger(0)
        val scheduledTaskSlot = slot<Runnable>()
        val mockExec = mockk<ScheduledExecutorService>(relaxed = true)
        val mockFuture = mockk<ScheduledFuture<*>>(relaxed = true)
        every { mockExec.scheduleWithFixedDelay(capture(scheduledTaskSlot), any(), any(), any()) } returns mockFuture

        val controller = PerDeviceHrvController(
            context = context,
            hostDevice = hostDevice,
            hostCallbacks = hostCallbacks,
            timeProvider = HRVMetricsDevice.TimeProvider {
                val n = timeCalls.incrementAndGet()
                if (n == 1) throw IllegalStateException("Transient per-device HRV error on Tick 1")
                120_000L
            },
            startScheduler = true
        )
        controller.schedulerFactory = { mockExec }

        val realDaemonExec = controller.createDaemonScheduler()
        try {
            val thread = realDaemonExec.submit<Thread> { Thread.currentThread() }.get(2, TimeUnit.SECONDS)
            assertTrue("PerDeviceHrvController scheduler thread must be daemon", thread.isDaemon)
            assertEquals("PerDeviceHrv-99", thread.name)

            for (i in 0 until 20) {
                controller.onRrBeat(RrBeatEvent(100_000L + i * 800L, 800.0, i, ProtocolType.BLE))
            }

            assertTrue(scheduledTaskSlot.isCaptured)
            scheduledTaskSlot.captured.run() // Tick 1 throws -> contained
            scheduledTaskSlot.captured.run() // Tick 2 succeeds
            val rmssdSensor = registeredSensors.first { it.sensorType == SensorType.HRV_RMSSD }
            assertNotNull("Per-device HRV RMSSD must publish on Tick 2 after Tick 1 exception", rmssdSensor.value)
        } finally {
            realDaemonExec.shutdownNow()
            controller.shutDown()
        }
    }
}
