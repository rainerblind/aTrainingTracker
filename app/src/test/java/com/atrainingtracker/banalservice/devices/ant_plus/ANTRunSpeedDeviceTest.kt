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

package com.atrainingtracker.banalservice.devices.ant_plus

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.MyDevice
import com.atrainingtracker.banalservice.sensor.MyIntegerAccumulatorSensor
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.ProxySensor
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.dsi.ant.plugins.antplus.pcc.AntPlusStrideSdmPcc
import com.dsi.ant.plugins.antplus.pcc.defines.EventFlag
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.EnumSet
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Unit & integration tests for Rule-52 lazy CALORIES registration, baseline accumulation,
 * disconnect/reset/shutdown teardown, and concurrency safety on [ANTRunSpeedDevice]
 * (`REQ-SEN-045`, `TST-SEN-045`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ANTRunSpeedDeviceTest {

    private lateinit var context: Context

    private class TestableANTRunSpeedDevice(
        context: Context,
        sensorManager: MySensorManager,
        deviceId: Long,
        antDeviceNumber: Int
    ) : ANTRunSpeedDevice(context, sensorManager, deviceId, antDeviceNumber) {
        fun callRegisterSensors() = registerSensors()
        fun callUnregisterSensors() = unregisterSensors()
        fun callOnAccumulatorsReset() = onAccumulatorsReset()
        fun attachPccAndSubscribe(pcc: AntPlusStrideSdmPcc) {
            setSpecificPcc(pcc)
            subscribeSpecificEvents()
        }
        fun caloriesSensorRef(): MyIntegerAccumulatorSensor? = mCaloriesSensor
    }

    private class ObservingSensorManager(context: Context) : MySensorManager(context) {
        val observedCaloriesValueAtRegister = mutableListOf<Any?>()
        override fun registerSensor(mySensor: MySensor<*>) {
            if (mySensor.sensorType == SensorType.CALORIES) {
                observedCaloriesValueAtRegister.add(mySensor.value)
            }
            super.registerSensor(mySensor)
        }
    }

    private class ExternalCaloriesDevice(
        context: Context,
        sensorManager: MySensorManager
    ) : MyDevice(context, sensorManager, DeviceType.HRM) {
        lateinit var caloriesSensor: MyIntegerAccumulatorSensor
        override fun addSensors() {
            caloriesSensor = MyIntegerAccumulatorSensor(this, SensorType.CALORIES, true)
            addSensor(caloriesSensor)
        }
        fun activateAndRegister() = registerSensors()
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        DevicesDatabaseManager.resetForTesting()
        context.deleteDatabase(DevicesDatabaseManager.DevicesDbHelper.DB_NAME)
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
    }

    @After
    fun tearDown() {
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        DevicesDatabaseManager.resetForTesting()
        context.deleteDatabase(DevicesDatabaseManager.DevicesDbHelper.DB_NAME)
    }

    private fun insertFootPod(antNumber: Int = 4242): Long {
        val db = DevicesDatabaseManager.getInstance(context)
        return db.insertNewAntDeviceIntoDB(DeviceType.RUN_SPEED, "Run Pod 1", antNumber, true, "Garmin", 85)
    }

    @Test
    @Tst("TST-SEN-045.1")
    fun connectAndZeroOrInvalidCalories_neverRegisterCaloriesAndRetainCoreSixSensors() {
        val deviceId = insertFootPod()
        val sensorManager = MySensorManager(context)
        val dev = TestableANTRunSpeedDevice(context, sensorManager, deviceId, 4242)
        val pcc = mockk<AntPlusStrideSdmPcc>(relaxed = true)
        val calReceiverSlot = slot<AntPlusStrideSdmPcc.ICalorieDataReceiver>()
        every { pcc.subscribeCalorieDataEvent(capture(calReceiverSlot)) } returns Unit

        try {
            dev.callRegisterSensors()
            dev.attachPccAndSubscribe(pcc)

            val expectedCore = listOf(
                SensorType.CADENCE,
                SensorType.SPEED_mps,
                SensorType.PACE_spm,
                SensorType.DISTANCE_m,
                SensorType.DISTANCE_m_LAP,
                SensorType.STRIDES
            )
            for (type in expectedCore) {
                assertNotNull("Core sensor $type must be registered", dev.getSensor(type))
                assertNotNull("MySensorManager must expose $type", sensorManager.getSensor(type))
            }
            assertNull("CALORIES must not register on connect", dev.getSensor(SensorType.CALORIES))
            assertNull("mCaloriesSensor must remain null on connect", dev.caloriesSensorRef())
            assertNull("MySensorManager must not register CALORIES", sensorManager.getSensor(SensorType.CALORIES))
            assertFalse(sensorManager.accumulatedSensorTypeSet.contains(SensorType.CALORIES))

            // Repeated 0s via real PCC receiver + negative/overflow invalid payloads
            repeat(5) {
                calReceiverSlot.captured.onNewCalorieData(1_000L + it, EnumSet.noneOf(EventFlag::class.java), 0L)
            }
            dev.onCalorieDataForTesting(-5L)
            dev.onCalorieDataForTesting(Long.MIN_VALUE)
            dev.onCalorieDataForTesting(Int.MAX_VALUE.toLong() + 1L)
            dev.onCalorieDataForTesting(Long.MAX_VALUE)

            assertNull(dev.getSensor(SensorType.CALORIES))
            assertNull(dev.caloriesSensorRef())
            assertNull(sensorManager.getSensor(SensorType.CALORIES))
            assertFalse(sensorManager.accumulatedSensorTypeSet.contains(SensorType.CALORIES))
        } finally {
            dev.shutDown()
            sensorManager.shutDown()
        }
    }

    @Test
    @Tst("TST-SEN-045.1")
    fun zeroEmittingFootPod_doesNotMaskAnotherActiveCalorieSource() {
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        val deviceId = insertFootPod()
        val sensorManager = MySensorManager(context)
        val otherDevice = ExternalCaloriesDevice(context, sensorManager)
        val footPod = TestableANTRunSpeedDevice(context, sensorManager, deviceId, 4242)

        try {
            otherDevice.activateAndRegister()
            otherDevice.caloriesSensor.accumulate(0)
            otherDevice.caloriesSensor.accumulate(42)

            footPod.callRegisterSensors()
            repeat(5) { footPod.onCalorieDataForTesting(0L) }

            val proxy = sensorManager.getSensor(SensorType.CALORIES) as ProxySensor<*>
            assertSame("Active external CALORIES source must remain unmasked", otherDevice.caloriesSensor, proxy.sourceSensor)
            assertEquals(42, proxy.value)
            assertNull(footPod.getSensor(SensorType.CALORIES))
        } finally {
            footPod.shutDown()
            otherDevice.shutDown()
            sensorManager.shutDown()
        }
    }

    @Test
    @Tst("TST-SEN-045.2")
    fun zeroBaselineThenPositiveCalories_preSeedsWithoutTransientZeroPushAndAccumulates() {
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        val deviceId = insertFootPod()
        val sensorManager = ObservingSensorManager(context)
        val dev = TestableANTRunSpeedDevice(context, sensorManager, deviceId, 4242)

        try {
            dev.callRegisterSensors()
            dev.onCalorieDataForTesting(0L)
            assertNull(dev.getSensor(SensorType.CALORIES))
            assertTrue(sensorManager.observedCaloriesValueAtRegister.isEmpty())

            dev.onCalorieDataForTesting(5L)
            assertEquals("First registration must already carry pre-seeded value 5 (no transient 0 push)", listOf<Any?>(5), sensorManager.observedCaloriesValueAtRegister)
            val sensor = dev.getSensor(SensorType.CALORIES)
            assertNotNull(sensor)
            assertEquals(5, sensor.value)
            assertEquals(5, sensorManager.getSensor(SensorType.CALORIES).value)
            assertTrue(sensorManager.accumulatedSensorTypeSet.contains(SensorType.CALORIES))

            dev.onCalorieDataForTesting(12L)
            assertEquals(12, sensor.value)
            assertEquals(12, sensorManager.getSensor(SensorType.CALORIES).value)
        } finally {
            dev.shutDown()
            sensorManager.shutDown()
        }
    }

    @Test
    @Tst("TST-SEN-045.2")
    fun prePopulatedCounter_anchorsWithoutPhantomJumpRespectsPauseResetAndResumeInitialValue() {
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        val deviceId = insertFootPod(4243)
        val sensorManager = MySensorManager(context)
        val dev = TestableANTRunSpeedDevice(context, sensorManager, deviceId, 4243)

        try {
            dev.callRegisterSensors()
            // Hardware starts at cumulative 100 without prior 0 -> anchor at 100 (0 kcal), no +100 jump
            dev.onCalorieDataForTesting(100L)
            val sensor = dev.getSensor(SensorType.CALORIES)
            assertNotNull(sensor)
            assertEquals(0, sensor.value)

            dev.onCalorieDataForTesting(115L)
            assertEquals(15, sensor.value)

            // Pause gating (respectPause = true)
            TrainingApplication.setTrackingModeForTesting(TrackingMode.PAUSED)
            dev.onCalorieDataForTesting(125L)
            assertEquals("Paused increments must be suppressed", 15, sensor.value)

            TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
            dev.onCalorieDataForTesting(130L)
            assertEquals(20, sensor.value)

            // Subsequent hardware counter reset to 0 re-anchors without decreasing total
            dev.onCalorieDataForTesting(0L)
            assertEquals(20, sensor.value)
            dev.onCalorieDataForTesting(3L)
            assertEquals(23, sensor.value)
        } finally {
            dev.shutDown()
            sensorManager.shutDown()
        }

        // Resume / crash-recovery initial value rehydration via MySensorManager.setInitialValue
        val resumedSensorManager = ObservingSensorManager(context)
        resumedSensorManager.setInitialValue(SensorType.CALORIES, 250)
        val resumedDev = TestableANTRunSpeedDevice(context, resumedSensorManager, deviceId, 4243)
        try {
            resumedDev.callRegisterSensors()
            resumedDev.onCalorieDataForTesting(0L)
            resumedDev.onCalorieDataForTesting(7L)
            assertEquals(listOf<Any?>(257), resumedSensorManager.observedCaloriesValueAtRegister)
            assertEquals(257, resumedDev.getSensor(SensorType.CALORIES).value)
            assertEquals(257, resumedSensorManager.getSensor(SensorType.CALORIES).value)
        } finally {
            resumedDev.shutDown()
            resumedSensorManager.shutDown()
        }
    }

    @Test
    @Tst("TST-SEN-045.3")
    fun disconnectDropsLatePositiveCaloriesAndPreventsReconnectResurrection() {
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        val deviceId = insertFootPod(4244)
        val sensorManager = MySensorManager(context)
        val dev = TestableANTRunSpeedDevice(context, sensorManager, deviceId, 4244)

        try {
            dev.callRegisterSensors()
            dev.onCalorieDataForTesting(0L)
            dev.onCalorieDataForTesting(10L)
            val firstSensor = dev.caloriesSensorRef()
            assertNotNull(firstSensor)
            assertTrue(firstSensor!!.isActivated)
            assertEquals(10, firstSensor.value)

            dev.callUnregisterSensors()
            assertFalse("Disconnected CALORIES sensor must be deactivated", firstSensor.isActivated)
            assertNull(dev.caloriesSensorRef())
            assertNull(dev.getSensor(SensorType.CALORIES))
            assertNull(sensorManager.getSensorForDeviceType(SensorType.CALORIES, DeviceType.RUN_SPEED))
            val proxy = sensorManager.getSensor(SensorType.CALORIES) as ProxySensor<*>
            assertNull("ProxySensor source must be unbound after disconnect", proxy.sourceSensor)

            // Gate 3 Catch 1: late/buffered cal > 0 and 0 arriving while disconnected must be dropped
            dev.onCalorieDataForTesting(25L)
            dev.onCalorieDataForTesting(0L)
            assertNull(dev.caloriesSensorRef())
            assertNull(dev.getSensor(SensorType.CALORIES))
            assertNull(sensorManager.getSensorForDeviceType(SensorType.CALORIES, DeviceType.RUN_SPEED))
            assertNull(proxy.sourceSensor)

            // Reconnect must NOT resurrect CALORIES until new positive data arrives
            dev.callRegisterSensors()
            assertNull(dev.getSensor(SensorType.CALORIES))
            assertNull(proxy.sourceSensor)

            // Fresh positive reading anchors cleanly (proving disconnected 0L did not leak baseline)
            dev.onCalorieDataForTesting(50L)
            val secondSensor = dev.caloriesSensorRef()
            assertNotNull(secondSensor)
            assertEquals(0, secondSensor!!.value)
            dev.onCalorieDataForTesting(58L)
            assertEquals(8, secondSensor.value)
            assertSame(secondSensor, proxy.sourceSensor)
        } finally {
            dev.shutDown()
            sensorManager.shutDown()
        }
    }

    @Test
    @Tst("TST-SEN-045.3")
    fun onAccumulatorsReset_clearsZeroBaselineAndResetsRegisteredCalories() {
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        val deviceId = insertFootPod(4245)
        val sensorManager = MySensorManager(context)
        val dev = TestableANTRunSpeedDevice(context, sensorManager, deviceId, 4245)

        try {
            dev.callRegisterSensors()
            // Cached 0 baseline before reset must not leak into next workout
            dev.onCalorieDataForTesting(0L)
            dev.callOnAccumulatorsReset()
            dev.onCalorieDataForTesting(40L)
            val sensor = dev.getSensor(SensorType.CALORIES)
            assertNotNull(sensor)
            assertEquals("Zero baseline cleared on reset -> 40 anchors to 0", 0, sensor.value)
            dev.onCalorieDataForTesting(46L)
            assertEquals(6, sensor.value)

            // Broadcast RESET_ACCUMULATORS_INTENT resets registered accumulator to 0
            context.sendBroadcast(Intent(BANALService.RESET_ACCUMULATORS_INTENT).setPackage(context.packageName))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(0, sensor.value)
            dev.onCalorieDataForTesting(50L)
            assertEquals(0, sensor.value)
            dev.onCalorieDataForTesting(55L)
            assertEquals(5, sensor.value)
        } finally {
            dev.shutDown()
            sensorManager.shutDown()
        }
    }

    @Test
    @Tst("TST-SEN-045.3")
    fun shutDownBlocksLateCallbacksAndConcurrentTeardownLeavesNoZombieOrException() {
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        val deviceId = insertFootPod(4246)
        val sensorManager = MySensorManager(context)
        val dev = TestableANTRunSpeedDevice(context, sensorManager, deviceId, 4246)

        val uncaught = AtomicReference<Throwable?>(null)
        try {
            val iterations = 80
            val startLatch = CountDownLatch(1)
            val doneLatch = CountDownLatch(2)

            val callbackThread = Thread {
                try {
                    startLatch.await(2, TimeUnit.SECONDS)
                    for (i in 1..iterations) {
                        dev.onCalorieDataForTesting(0L)
                        dev.onCalorieDataForTesting(i.toLong())
                        dev.onCalorieDataForTesting((i + 1).toLong())
                    }
                } catch (t: Throwable) {
                    uncaught.compareAndSet(null, t)
                } finally {
                    doneLatch.countDown()
                }
            }
            val lifecycleThread = Thread {
                try {
                    startLatch.await(2, TimeUnit.SECONDS)
                    for (i in 1..iterations) {
                        dev.callRegisterSensors()
                        dev.callUnregisterSensors()
                    }
                } catch (t: Throwable) {
                    uncaught.compareAndSet(null, t)
                } finally {
                    doneLatch.countDown()
                }
            }

            callbackThread.start()
            lifecycleThread.start()
            startLatch.countDown()
            assertTrue("Concurrent stress must finish promptly", doneLatch.await(10, TimeUnit.SECONDS))
            assertNull("No uncaught exception during concurrent callback/teardown", uncaught.get())

            dev.callUnregisterSensors()
            assertNull(dev.caloriesSensorRef())
            assertNull(dev.getSensor(SensorType.CALORIES))
            assertNull(sensorManager.getSensorForDeviceType(SensorType.CALORIES, DeviceType.RUN_SPEED))

            // Permanent shutdown blocks late callbacks and subsequent registerSensors
            dev.shutDown()
            dev.onCalorieDataForTesting(99L)
            dev.callRegisterSensors()
            dev.onCalorieDataForTesting(120L)
            assertNull(dev.caloriesSensorRef())
            assertNull(dev.getSensor(SensorType.CALORIES))
            assertNull(sensorManager.getSensorForDeviceType(SensorType.CALORIES, DeviceType.RUN_SPEED))
        } finally {
            dev.shutDown()
            sensorManager.shutDown()
        }
    }
}
