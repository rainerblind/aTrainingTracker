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
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.odometry.AttFusedStepLengthEstimator
import com.atrainingtracker.banalservice.odometry.SportContextHint
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Robolectric lifecycle & Rule-52 tests for [AttFusedStepLengthController], [AttFusedDevice],
 * and legacy [SpeedAndLocationDevice_ATTFused] (`REQ-FIL-075.1`, `TST-FIL-075.1`, `ATT-10011`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AttFusedStepLengthControllerTest {

    private lateinit var context: Context
    private lateinit var sensorManager: MySensorManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        Shadows.shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_LOCATION_GPS, true)
        Shadows.shadowOf(context as Application).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        sensorManager = MySensorManager(context)
    }

    @After
    fun tearDown() {
        sensorManager.shutDown()
    }

    private fun stubDevice(type: DeviceType, name: String): MyDevice = mockk<MyDevice>(relaxed = true).also {
        every { it.deviceType } returns type
        every { it.name } returns name
    }

    @Test
    @Tst("TST-FIL-075.1")
    fun testIntegerCadenceCoercion_rule52LazyRegistrationAndSuppressionHooks_tstFil075_1() {
        // Simulate BTLERunSpeedDevice registering MySensor<Integer> for CADENCE + HRM for VO
        val btCadDevice = stubDevice(DeviceType.RUN_SPEED, "BLE Footpod")
        val intCadenceSensor = MySensor<Int>(btCadDevice, SensorType.CADENCE).apply { newValue(85) }
        val hrmDevice = stubDevice(DeviceType.HRM, "Polar H10")
        val voSensor = MySensor<Double>(hrmDevice, SensorType.VERTICAL_OSCILLATION).apply { newValue(8.5) }
        sensorManager.registerSensor(intCadenceSensor)
        sensorManager.registerSensor(voSensor)

        val attFused = object : AttFusedDevice(context, sensorManager, autoStartScheduler = false) {
            fun callTriggerDecayTick() = triggerDecayTick()
            fun callUnregisterSensors() = unregisterSensors()
            fun callOnDistanceSuppressedByStationaryPin() = onDistanceSuppressedByStationaryPin()
        }
        try {
            // Rule 52: Zero SL/VR sensors registered prior to first valid running location tick
            assertNull(attFused.mStepLengthSensor)
            assertNull(attFused.mVerticalRatioSensor)

            // Valid RUN tick -> registers SL & VR cleanly even when CADENCE is Integer
            attFused.stepLengthController.onLocationSpeedSample(2.55, false, BSportType.RUN)
            assertNotNull(attFused.mStepLengthSensor)
            assertNotNull(attFused.mVerticalRatioSensor)
            val expectedSl = 2.55 / (170.0 / 60.0)
            assertEquals(expectedSl, (attFused.mStepLengthSensor!!.value as Number).toDouble(), 1e-4)
            assertEquals(8.5 / expectedSl, (attFused.mVerticalRatioSensor!!.value as Number).toDouble(), 1e-4)

            // setIndoorMode(true) immediately clears & unregisters SL/VR
            attFused.setIndoorMode(true)
            assertNull(attFused.mStepLengthSensor)
            assertNull(attFused.mVerticalRatioSensor)
            attFused.setIndoorMode(false)

            // Re-register on next valid running sample, then verify triggerDecayTick() suppresses immediately
            attFused.stepLengthController.onLocationSpeedSample(2.55, false, BSportType.RUN)
            assertNotNull(attFused.mStepLengthSensor)
            attFused.callTriggerDecayTick()
            assertNull("triggerDecayTick must suppress virtual SL immediately", attFused.mStepLengthSensor)
            assertNull("triggerDecayTick must suppress virtual VR immediately", attFused.mVerticalRatioSensor)

            // Re-register, then verify unregisterSensors() (LocationUnavailable) does NOT preserve stale SL/VR
            attFused.stepLengthController.onLocationSpeedSample(2.55, false, BSportType.RUN)
            assertNotNull(attFused.mStepLengthSensor)
            attFused.callUnregisterSensors()
            assertNull("LocationUnavailable/unregisterSensors must unregister SL", attFused.mStepLengthSensor)
            assertNull("LocationUnavailable/unregisterSensors must unregister VR", attFused.mVerticalRatioSensor)

            // Lazy re-registration after GPS recovery, then verify onDistanceSuppressedByStationaryPin & sport change
            attFused.stepLengthController.onLocationSpeedSample(2.55, false, BSportType.RUN)
            assertNotNull(attFused.mStepLengthSensor)
            attFused.callOnDistanceSuppressedByStationaryPin()
            assertNull(attFused.mStepLengthSensor)

            attFused.stepLengthController.onLocationSpeedSample(2.55, false, BSportType.RUN)
            assertNotNull(attFused.mStepLengthSensor)
            attFused.cadenceController.explicitSportHintForTest = SportContextHint.CYCLING
            attFused.handleSportTypeChanged(10_000L)
            assertNull("Switching sport to BIKE must unregister virtual SL", attFused.mStepLengthSensor)
            assertNull("Switching sport to BIKE must unregister virtual VR", attFused.mVerticalRatioSensor)
        } finally {
            attFused.shutDown()
        }
    }

    @Test
    @Tst("TST-FIL-075.1")
    fun testLegacySpeedAndLocationDeviceAttFused_postOnNewLocationAndLifecycleParity_tstFil075_1() {
        val hrmDevice = stubDevice(DeviceType.HRM, "Polar H10")
        val cadSensor = MySensor<Double>(hrmDevice, SensorType.CADENCE).apply { newValue(90.0) }
        val voSensor = MySensor<Double>(hrmDevice, SensorType.VERTICAL_OSCILLATION).apply { newValue(8.0) }
        sensorManager.registerSensor(cadSensor)
        sensorManager.registerSensor(voSensor)

        val legacy = SpeedAndLocationDevice_ATTFused(context, sensorManager)
        try {
            legacy.setSportContextHintForTesting(SportContextHint.RUNNING)
            assertNull(legacy.mStepLengthSensor)

            // Feed 6 consecutive 1-Hz moving GPS fixes (~16.6 m North at 3.0 m/s) -> releases cold-start pin & emits SL/VR
            for (i in 0..5) {
                val tMs = 1_000_000L + i * 1_000L
                val loc = Location("gps").apply {
                    latitude = 48.0000 + i * 0.00003
                    longitude = 9.0000
                    speed = 3.0f
                    bearing = 0.0f
                    accuracy = 4.0f
                    time = tMs
                    elapsedRealtimeNanos = tMs * 1_000_000L
                }
                legacy.onLocationChanged(loc)
            }
            assertNotNull(
                "Legacy ATT_FUSED must register virtual STEP_LENGTH when running " +
                    "(ekfSpeed=${legacy.ekf.speedMps}, cad=${sensorManager.getSensor(SensorType.CADENCE)?.value}, " +
                    "vo=${sensorManager.getSensor(SensorType.VERTICAL_OSCILLATION)?.value}, " +
                    "sport=${legacy.cadenceController.resolveActiveBSportType()})",
                legacy.mStepLengthSensor
            )
            assertNotNull(
                "Legacy ATT_FUSED must register virtual VERTICAL_RATIO when running",
                legacy.mVerticalRatioSensor
            )

            // Indoor suppression & reset clear cleanly
            legacy.setIndoorMode(true)
            assertNull(legacy.mStepLengthSensor)
            assertNull(legacy.mVerticalRatioSensor)
        } finally {
            legacy.shutDown()
        }
    }

    @Test
    @Tst("TST-FIL-075.1")
    fun testAttFusedDevice_postOnNewLocationResetAndShutDownParity_tstFil075_1() {
        val hrmDevice = stubDevice(DeviceType.HRM, "Polar H10")
        val cadSensor = MySensor<Double>(hrmDevice, SensorType.CADENCE).apply { newValue(88.0) }
        val voSensor = MySensor<Double>(hrmDevice, SensorType.VERTICAL_OSCILLATION).apply { newValue(8.2) }
        sensorManager.registerSensor(cadSensor)
        sensorManager.registerSensor(voSensor)

        val attFused = object : AttFusedDevice(context, sensorManager, autoStartScheduler = false) {
            fun callOnAccumulatorsReset() = onAccumulatorsReset()
        }
        try {
            attFused.cadenceController.explicitSportHintForTest = SportContextHint.RUNNING
            for (i in 0..5) {
                val tMs = 2_000_000L + i * 1_000L
                val loc = Location("gps").apply {
                    latitude = 48.1000 + i * 0.00003
                    longitude = 9.1000
                    speed = 3.0f
                    bearing = 0.0f
                    accuracy = 4.0f
                    time = tMs
                    elapsedRealtimeNanos = tMs * 1_000_000L
                }
                attFused.onLocationChanged(loc)
            }
            assertNotNull(
                "AttFusedDevice must register virtual STEP_LENGTH after moving fixes " +
                    "(ekfSpeed=${attFused.horizontalController.ekf.speedMps}, cad=${sensorManager.getSensor(SensorType.CADENCE)?.value}, " +
                    "vo=${sensorManager.getSensor(SensorType.VERTICAL_OSCILLATION)?.value}, " +
                    "sport=${attFused.cadenceController.resolveActiveBSportType()})",
                attFused.mStepLengthSensor
            )
            assertNotNull("AttFusedDevice must register virtual VERTICAL_RATIO after moving fixes", attFused.mVerticalRatioSensor)

            // Accumulator reset clears & unregisters virtual SL/VR
            attFused.callOnAccumulatorsReset()
            assertNull(attFused.mStepLengthSensor)
            assertNull(attFused.mVerticalRatioSensor)

            // Re-register then verify shutDown clears and rejects subsequent ticks
            attFused.stepLengthController.onLocationSpeedSample(2.8, false, BSportType.RUN)
            assertNotNull(attFused.mStepLengthSensor)
            attFused.shutDown()
            assertNull(attFused.mStepLengthSensor)
            assertNull(attFused.mVerticalRatioSensor)
            attFused.stepLengthController.onLocationSpeedSample(2.8, false, BSportType.RUN)
            assertNull("Post-shutDown ticks must not re-register virtual SL", attFused.mStepLengthSensor)
        } finally {
            attFused.shutDown()
        }
    }

    @Test
    @Tst("TST-FIL-075.2")
    fun testHigherPriorityFootpodStepLength_governsDerivedVerticalRatioWithoutShadowing_tstFil075_2() {
        val footpod = stubDevice(DeviceType.RUN_SPEED, "BLE Footpod")
        val cadSensor = MySensor<Int>(footpod, SensorType.CADENCE).apply { newValue(90) } // 180 spm = 3.0 steps/s
        val hwSlSensor = MySensor<Double>(footpod, SensorType.STEP_LENGTH).apply { newValue(1.20) } // native 1.20 m
        val hrmDevice = stubDevice(DeviceType.HRM, "Polar H10")
        val voSensor = MySensor<Double>(hrmDevice, SensorType.VERTICAL_OSCILLATION).apply { newValue(8.0) }
        sensorManager.registerSensor(cadSensor)
        sensorManager.registerSensor(hwSlSensor)
        sensorManager.registerSensor(voSensor)

        val attFused = AttFusedDevice(context, sensorManager, autoStartScheduler = false)
        try {
            // Speed 3.0 m/s @ 180 spm -> ATT_FUSED virtual SL = 1.00 m, but footpod SL = 1.20 m must govern VR (8.0 / 1.20 = 6.6667%)
            attFused.stepLengthController.onLocationSpeedSample(3.0, false, BSportType.RUN)
            assertNotNull(attFused.mVerticalRatioSensor)
            assertEquals(
                "Virtual VR must use higher-priority footpod STEP_LENGTH (6.67%), not ATT_FUSED 1.00 m (8.00%)",
                8.0 / 1.20,
                (attFused.mVerticalRatioSensor!!.value as Number).toDouble(),
                1e-4
            )
            // After footpod SL disconnects, VR seamlessly falls back to ATT_FUSED SL (8.0 / 1.00 = 8.00%)
            sensorManager.unregisterSensor(hwSlSensor)
            attFused.stepLengthController.onLocationSpeedSample(3.0, false, BSportType.RUN)
            assertEquals(8.0 / 1.00, (attFused.mVerticalRatioSensor!!.value as Number).toDouble(), 1e-4)
        } finally {
            attFused.shutDown()
        }
    }

    @Test
    @Tst("TST-FIL-075.1")
    fun testSteepUphillJoggingLiveController_emitsAt1_08MpsAndSuppressesBelow1_0Mps_tstFil075_1() {
        val hrmDevice = stubDevice(DeviceType.HRM, "Polar H10")
        val cadSensor = MySensor<Double>(hrmDevice, SensorType.CADENCE)
        val voSensor = MySensor<Double>(hrmDevice, SensorType.VERTICAL_OSCILLATION)
        sensorManager.registerSensor(cadSensor)
        sensorManager.registerSensor(voSensor)

        val speeds = doubleArrayOf(1.19, 1.08, 1.06, 0.99, 0.95, 1.08)
        val cadences = arrayOf<Double?>(77.5, 77.5, 77.5, 70.0, 68.0, 77.5)
        val vos = arrayOf<Double?>(7.8, 7.5, 7.4, 7.2, 7.2, 7.5)
        val expectedBatch = AttFusedStepLengthEstimator.recomputeBatch(
            BSportType.RUN, speeds, cadences, vos, BooleanArray(speeds.size), BooleanArray(speeds.size)
        )

        val attFused = AttFusedDevice(context, sensorManager, autoStartScheduler = false)
        try {
            for (i in speeds.indices) {
                cadSensor.newValue(cadences[i]!!)
                voSensor.newValue(vos[i]!!)
                attFused.stepLengthController.onLocationSpeedSample(speeds[i], false, BSportType.RUN)
                val expSl = expectedBatch.stepLengthM[i]
                val expVr = expectedBatch.verticalRatioPct[i]
                if (expSl == null) {
                    assertNull("Sub-1.0 m/s tick $i (${speeds[i]} m/s) must unregister virtual SL", attFused.mStepLengthSensor)
                    assertNull("Sub-1.0 m/s tick $i (${speeds[i]} m/s) must unregister virtual VR", attFused.mVerticalRatioSensor)
                } else {
                    assertNotNull("Uphill tick $i (${speeds[i]} m/s) must emit virtual SL", attFused.mStepLengthSensor)
                    assertNotNull("Uphill tick $i (${speeds[i]} m/s) must emit virtual VR", attFused.mVerticalRatioSensor)
                    assertEquals(expSl, (attFused.mStepLengthSensor!!.value as Number).toDouble(), 1e-6)
                    assertEquals(expVr!!, (attFused.mVerticalRatioSensor!!.value as Number).toDouble(), 1e-6)
                }
            }
            // Final tick after < 1.0 m/s suppression must reflect fresh 1-sample 1.08 m/s @ 77.5 rpm (~0.4181 m)
            assertEquals(1.08 / (155.0 / 60.0), (attFused.mStepLengthSensor!!.value as Number).toDouble(), 1e-6)
        } finally {
            attFused.shutDown()
        }
    }
}
