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

package com.atrainingtracker.banalservice.devices.radar

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.util.Log
import com.atrainingtracker.banalservice.devices.bluetooth_le.BTLERadarDevice
import com.atrainingtracker.trainingtracker.settings.RadarLightControlMode
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit test suite verifying [RadarLightController] and [RadarLightMode] (TST-CON-031.1, TST-CON-031.2, TST-CON-031.4).
 */
class RadarLightControllerTest {

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.i(any(), any()) } returns 0
        every { Log.d(any(), any()) } returns 0
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.w(any(), any(), any()) } returns 0
        every { Log.e(any(), any()) } returns 0
        SmartBrakeLightDetector.isEnabled = true
        RadarLightController.reset()
        RadarStateRepository.reset()
        SmartRadarLightEngine.reset()
        TuningPreferencesDataStore.setInstanceForTesting(null)
    }

    @After
    fun tearDown() {
        TuningPreferencesDataStore.setInstanceForTesting(null)
        SmartBrakeLightDetector.isEnabled = true
        RadarLightController.reset()
        RadarStateRepository.reset()
        SmartRadarLightEngine.reset()
        unmockkStatic(Log::class)
    }

    @Test
    fun testRadarLightMode_commandByteMappingAndResolution() {
        assertEquals(0x00.toByte(), RadarLightMode.OFF.commandByte)
        assertEquals(0x01.toByte(), RadarLightMode.SOLID.commandByte)
        assertEquals(0x05.toByte(), RadarLightMode.PELOTON.commandByte)
        assertEquals(0x06.toByte(), RadarLightMode.NIGHT_FLASH.commandByte)
        assertEquals(0x07.toByte(), RadarLightMode.DAY_FLASH.commandByte)

        assertEquals(RadarLightMode.OFF, RadarLightMode.fromCommandByte(0x00))
        assertEquals(RadarLightMode.SOLID, RadarLightMode.fromCommandByte(0x01))
        assertEquals(RadarLightMode.PELOTON, RadarLightMode.fromCommandByte(0x05))
        assertEquals(RadarLightMode.NIGHT_FLASH, RadarLightMode.fromCommandByte(0x06))
        assertEquals(RadarLightMode.DAY_FLASH, RadarLightMode.fromCommandByte(0x07))
        assertEquals(RadarLightMode.OFF, RadarLightMode.fromCommandByte(0xFF.toByte()))
    }

    @Test
    fun testRadarLightMode_stvzoCapabilityPruning() {
        assertTrue(RadarLightMode.OFF.isStvzoCompliant)
        assertTrue(RadarLightMode.SOLID.isStvzoCompliant)
        assertFalse(RadarLightMode.PELOTON.isStvzoCompliant)
        assertFalse(RadarLightMode.NIGHT_FLASH.isStvzoCompliant)
        assertFalse(RadarLightMode.DAY_FLASH.isStvzoCompliant)

        val stvzoModes = RadarLightMode.getAvailableModes(isStvzo = true)
        assertEquals(listOf(RadarLightMode.OFF, RadarLightMode.SOLID), stvzoModes)

        val allModes = RadarLightMode.getAvailableModes(isStvzo = false)
        assertEquals(
            listOf(
                RadarLightMode.OFF,
                RadarLightMode.PELOTON,
                RadarLightMode.SOLID,
                RadarLightMode.NIGHT_FLASH,
                RadarLightMode.DAY_FLASH
            ),
            allModes
        )
        assertEquals(allModes, RadarLightMode.entries)
    }

    @Test
    fun testRadarLightController_registerAndSetMode_dispatchesToDevice() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true

        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)
        assertTrue(RadarLightController.isLightControlAvailable.value)
        assertFalse(RadarLightController.isStvzo.value)
        assertTrue(RadarStateRepository.getState().isLightControlSupported)

        val dispatched = RadarLightController.setLightMode(RadarLightMode.DAY_FLASH)
        assertTrue(dispatched)
        assertEquals(RadarLightMode.DAY_FLASH, RadarLightController.currentMode.value)
        assertEquals(RadarLightMode.DAY_FLASH, RadarStateRepository.getState().lightMode)
        verify { mockDevice.setLightMode(RadarLightMode.DAY_FLASH) }

        RadarLightController.unregisterRadarDevice(mockDevice)
        assertFalse(RadarLightController.isLightControlAvailable.value)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)
        assertFalse(RadarStateRepository.getState().isLightControlSupported)
    }

    @Test
    fun testRadarLightController_stvzoAutoPruning_fallsBackToSolid() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true

        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = true)
        assertTrue(RadarLightController.isStvzo.value)

        // Attempting to set DAY_FLASH when StVZO is active should fallback to SOLID
        RadarLightController.setLightMode(RadarLightMode.DAY_FLASH)
        assertEquals(RadarLightMode.SOLID, RadarLightController.currentMode.value)
        assertEquals(RadarLightMode.SOLID, RadarStateRepository.getState().lightMode)
        verify { mockDevice.setLightMode(RadarLightMode.SOLID) }
    }

    @Test
    fun testRadarLightController_workoutLifecycleHooks_safeWithNullFilesDir() {
        // Plain JVM test with null context
        RadarLightController.onWorkoutStarted(null)
        RadarLightController.onWorkoutStopped(null)

        // Mock context with null filesDir (simulating unmocked JVM context)
        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.filesDir } returns null

        RadarLightController.onWorkoutStarted(mockContext)
        RadarLightController.onWorkoutStopped(mockContext)

        // Verifies zero exceptions and state remains uncorrupted
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)
    }

    @Test
    fun testRadarLightController_gatedStateMutation_whenDispatchFails_stateNotMutated() {
        // No device connected
        assertFalse(RadarLightController.isLightControlAvailable.value)

        val dispatched = RadarLightController.setLightMode(RadarLightMode.DAY_FLASH)
        assertFalse(dispatched)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)
        assertEquals(RadarLightMode.OFF, RadarStateRepository.getState().lightMode)
    }

    @Test
    fun testRadarLightController_updateHardwareLightMode_reflectsGattRead() {
        RadarLightController.updateHardwareLightMode(RadarLightMode.PELOTON)
        assertEquals(RadarLightMode.PELOTON, RadarLightController.currentMode.value)
        assertEquals(RadarLightMode.PELOTON, RadarStateRepository.getState().lightMode)
    }

    @Test
    fun testRadarLightController_synchronousAutoSwitch_startAndStop() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)

        RadarLightController.onPreferencesUpdated(
            TuningConfig(
                radarLightControlMode = RadarLightControlMode.FIXED_WORKOUT_MODE,
                radarLightDefaultMode = RadarLightMode.DAY_FLASH
            )
        )

        val mockContext = mockk<Context>(relaxed = true)
        RadarLightController.onWorkoutStarted(mockContext)
        assertEquals(RadarLightMode.DAY_FLASH, RadarLightController.currentMode.value)
        verify { mockDevice.setLightMode(RadarLightMode.DAY_FLASH) }

        RadarLightController.onWorkoutStopped(mockContext)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)
        verify { mockDevice.setLightMode(RadarLightMode.OFF) }
    }

    @Test
    fun testRadarLightController_manualMode_skipsAutoDispatchOnStartAndStop() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)

        RadarLightController.onPreferencesUpdated(
            TuningConfig(
                radarLightControlMode = RadarLightControlMode.MANUAL,
                radarLightDefaultMode = RadarLightMode.DAY_FLASH
            )
        )

        val mockContext = mockk<Context>(relaxed = true)
        RadarLightController.onWorkoutStarted(mockContext)
        // In MANUAL, light mode is never dispatched on workout start
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)
        verify(exactly = 0) { mockDevice.setLightMode(any()) }
        assertFalse(SmartRadarLightEngine.isAutomationEnabled)

        RadarLightController.onWorkoutStopped(mockContext)
        // In MANUAL, light mode is never dispatched to OFF on workout finish
        verify(exactly = 0) { mockDevice.setLightMode(any()) }
    }

    @Test
    fun testRadarLightController_fixedWorkoutMode_dispatchesOnStartAndOffOnStop() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)

        RadarLightController.onPreferencesUpdated(
            TuningConfig(
                radarLightControlMode = RadarLightControlMode.FIXED_WORKOUT_MODE,
                radarLightDefaultMode = RadarLightMode.DAY_FLASH
            )
        )

        val mockContext = mockk<Context>(relaxed = true)
        RadarLightController.onWorkoutStarted(mockContext)
        assertEquals(RadarLightMode.DAY_FLASH, RadarLightController.currentMode.value)
        verify { mockDevice.setLightMode(RadarLightMode.DAY_FLASH) }
        assertFalse(SmartRadarLightEngine.isAutomationEnabled)

        RadarLightController.onWorkoutStopped(mockContext)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)
        verify { mockDevice.setLightMode(RadarLightMode.OFF) }
    }

    @Test
    fun testRadarLightController_smartAutomationMode_startsSmartEngineWithoutPreDispatchingDefaultMode() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)

        RadarLightController.onPreferencesUpdated(
            TuningConfig(
                radarLightControlMode = RadarLightControlMode.SMART_AUTOMATION,
                radarLightDefaultMode = RadarLightMode.DAY_FLASH
            )
        )

        val mockContext = mockk<Context>(relaxed = true)
        RadarLightController.onWorkoutStarted(mockContext)
        // In SMART_AUTOMATION, defaultMode is NOT dispatched on workout start to avoid racing SmartRadarLightEngine
        verify(exactly = 0) { mockDevice.setLightMode(RadarLightMode.DAY_FLASH) }

        RadarLightController.onWorkoutStopped(mockContext)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)
        verify { mockDevice.setLightMode(RadarLightMode.OFF) }
    }

    @Test
    fun testRadarLightController_radarLightDeviceClientInterface_supportsAntPlusClient() {
        val mockClient = mockk<RadarLightDeviceClient>(relaxed = true)
        every { mockClient.setLightMode(any()) } returns true

        RadarLightController.registerRadarDevice(mockClient, lightSupported = true, isStvzo = false)
        assertTrue(RadarLightController.isLightControlAvailable.value)

        val dispatched = RadarLightController.setLightMode(RadarLightMode.DAY_FLASH)
        assertTrue(dispatched)
        verify { mockClient.setLightMode(RadarLightMode.DAY_FLASH) }

        RadarLightController.unregisterRadarDevice(mockClient)
        assertFalse(RadarLightController.isLightControlAvailable.value)
    }

    @Test
    fun testRadarLightController_triggerBrakeLight_dispatchesBrakeModeAndRestoresPreBrakeModeAfterHold() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)

        // Initial mode: PELOTON (8 lm)
        RadarLightController.setLightMode(RadarLightMode.PELOTON)
        assertEquals(RadarLightMode.PELOTON, RadarLightController.currentMode.value)

        // Trigger brake light at t = 1000ms
        val dispatched = RadarLightController.triggerBrakeLight(active = true, brakeMode = RadarLightMode.DAY_FLASH, nowMs = 1000L)
        assertTrue(dispatched)
        assertTrue(RadarLightController.isBrakeActive)
        assertEquals(RadarLightMode.DAY_FLASH, RadarLightController.currentMode.value)
        verify { mockDevice.setLightMode(RadarLightMode.DAY_FLASH) }

        // Deceleration ceases at t = 2000ms: brake released, entering 2.0s hold window
        RadarLightController.triggerBrakeLight(active = false, nowMs = 2000L)
        assertTrue("Brake light must remain active during 2.0s hold window", RadarLightController.isBrakeActive)
        assertEquals(RadarLightMode.DAY_FLASH, RadarLightController.currentMode.value)

        // Check at t = 3500ms (1.5s into hold window): must still be holding
        val restoredEarly = RadarLightController.checkAndRestorePreBrakeMode(nowMs = 3500L)
        assertFalse(restoredEarly)
        assertTrue(RadarLightController.isBrakeActive)
        assertEquals(RadarLightMode.DAY_FLASH, RadarLightController.currentMode.value)

        // Check at t = 4000ms (exactly 2.0s post-brake): must restore PELOTON
        val restored = RadarLightController.checkAndRestorePreBrakeMode(nowMs = 4000L)
        assertTrue(restored)
        assertFalse(RadarLightController.isBrakeActive)
        assertEquals(RadarLightMode.PELOTON, RadarLightController.currentMode.value)
        verify { mockDevice.setLightMode(RadarLightMode.PELOTON) }
    }

    @Test
    fun testRadarLightController_triggerBrakeLight_underStvzo_strictlyClampedToSolid() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = true)

        RadarLightController.setLightMode(RadarLightMode.OFF)

        // Request DAY_FLASH during braking on StVZO unit:
        RadarLightController.triggerBrakeLight(active = true, brakeMode = RadarLightMode.DAY_FLASH, nowMs = 1000L)
        assertTrue(RadarLightController.isBrakeActive)
        assertEquals("Brake mode under StVZO must be strictly clamped to SOLID", RadarLightMode.SOLID, RadarLightController.currentMode.value)
        verify { mockDevice.setLightMode(RadarLightMode.SOLID) }
    }

    @Test
    fun testRadarLightController_hardwareAutoBypass_rearVue820() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        // Register device with hardware brake sensor present (RearVue 820)
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false, hasHardwareBrakeSensor = true)

        assertTrue(RadarLightController.hasHardwareBrakeSensor.value)
        assertTrue(RadarLightController.isAutoBypassed.value)
        assertTrue(SmartBrakeLightDetector.isAutoBypassed)

        // Software brake trigger must be cleanly bypassed
        val triggered = RadarLightController.triggerBrakeLight(active = true, brakeMode = RadarLightMode.DAY_FLASH, nowMs = 1000L)
        assertFalse(triggered)
        assertFalse(RadarLightController.isBrakeActive)
    }

    @Test
    @Tst("TST-CON-035.5")
    fun testRadarLightController_isRearVue820Model() {
        assertTrue(RadarLightController.isRearVue820Model("010-03180-00"))
        assertTrue(RadarLightController.isRearVue820Model("010-03180-10"))
        assertTrue(RadarLightController.isRearVue820Model("Garmin RearVue 820"))
        assertTrue(RadarLightController.isRearVue820Model("RearVue820"))
        assertTrue(RadarLightController.isRearVue820Model("RearVue8"))
        assertTrue(RadarLightController.isRearVue820Model("rearvue"))
        assertFalse(RadarLightController.isRearVue820Model("RTL515"))
        assertFalse(RadarLightController.isRearVue820Model("RTL516"))
        assertFalse(RadarLightController.isRearVue820Model("Gardia R300L"))
        assertFalse(RadarLightController.isRearVue820Model(null))
    }

    @Test
    @Tst("TST-CON-035.5")
    fun testRadarLightController_hardwareBrakeBypassVsLegacyActivation_tstCon035_5() {
        val mockSensorManager = mockk<SensorManager>(relaxed = true)
        val mockLinAcc = mockk<Sensor>(relaxed = true)
        val mockGravity = mockk<Sensor>(relaxed = true)
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) } returns mockLinAcc
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY) } returns mockGravity
        every { mockSensorManager.registerListener(any(), any<Sensor>(), any()) } returns true

        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.applicationContext } returns mockContext
        every { mockContext.getSystemService(Context.SENSOR_SERVICE) } returns mockSensorManager

        val prevHandlerFactory = SmartBrakeLightDetector.imuHandlerFactory
        SmartBrakeLightDetector.imuHandlerFactory = { null to null }
        try {
            RadarLightController.onWorkoutStarted(mockContext, isCycling = true)

            val rearVueDevice = mockk<RadarLightDeviceClient>(relaxed = true)
            every { rearVueDevice.setLightMode(any()) } returns true
            RadarLightController.registerRadarDevice(
                rearVueDevice,
                lightSupported = true,
                isStvzo = false,
                hasHardwareBrakeSensor = true
            )
            assertTrue(RadarLightController.hasHardwareBrakeSensor.value)
            assertTrue(RadarLightController.isAutoBypassed.value)
            assertFalse(SmartBrakeLightDetector.isListening)
            assertFalse(RadarLightController.triggerBrakeLight(active = true, nowMs = 1000L))
            verify(exactly = 0) { mockSensorManager.registerListener(SmartBrakeLightDetector, any<Sensor>(), any()) }

            RadarLightController.unregisterRadarDevice(rearVueDevice)

            val legacyDevice = mockk<RadarLightDeviceClient>(relaxed = true)
            every { legacyDevice.setLightMode(any()) } returns true
            RadarLightController.registerRadarDevice(
                legacyDevice,
                lightSupported = true,
                isStvzo = false,
                hasHardwareBrakeSensor = false
            )
            assertFalse(RadarLightController.hasHardwareBrakeSensor.value)
            assertFalse(RadarLightController.isAutoBypassed.value)
            assertTrue(SmartBrakeLightDetector.isListening)
            assertTrue(RadarLightController.triggerBrakeLight(active = true, nowMs = 2000L))
            verify(exactly = 1) { mockSensorManager.registerListener(SmartBrakeLightDetector, mockLinAcc, any()) }
            verify(exactly = 1) { mockSensorManager.registerListener(SmartBrakeLightDetector, mockGravity, any()) }
        } finally {
            RadarLightController.onWorkoutStopped(mockContext)
            SmartBrakeLightDetector.imuHandlerFactory = prevHandlerFactory
        }
    }

    @Test
    fun testRadarLightController_triggerBrakeLight_underNightConditions_clampedToSolid() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)

        // Pre-brake mode: NIGHT_FLASH
        RadarLightController.setLightMode(RadarLightMode.NIGHT_FLASH)

        // Trigger brake requesting DAY_FLASH at night (Finding 4):
        RadarLightController.triggerBrakeLight(active = true, brakeMode = RadarLightMode.DAY_FLASH, nowMs = 1000L)
        assertTrue(RadarLightController.isBrakeActive)
        assertEquals("Night brake mode must be strictly clamped to SOLID (25 lm), never DAY_FLASH (100 lm)", RadarLightMode.SOLID, RadarLightController.currentMode.value)
        verify { mockDevice.setLightMode(RadarLightMode.SOLID) }
    }

    @Test
    fun testRadarLightController_onWorkoutStopped_cleansUpBrakeHoldAndPreventsResuscitation() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)

        // Initial mode: SOLID, then trigger brake
        RadarLightController.setLightMode(RadarLightMode.SOLID)
        RadarLightController.triggerBrakeLight(active = true, brakeMode = RadarLightMode.DAY_FLASH, nowMs = 1000L)
        assertTrue(RadarLightController.isBrakeActive)

        // Workout is stopped while brake is active / holding (Finding 3):
        RadarLightController.onWorkoutStopped()
        assertFalse("isBrakeActive must be cleared on workout stop", RadarLightController.isBrakeActive)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)

        // Simulate delayed hold expiration runnable firing after workout stopped:
        val restored = RadarLightController.checkAndRestorePreBrakeMode(nowMs = 4000L)
        assertFalse("Hold expiration after workout stopped must not restore light", restored)
        assertEquals("Light must remain OFF after workout stopped", RadarLightMode.OFF, RadarLightController.currentMode.value)
    }

    @Test
    fun testRadarLightController_onWorkoutPaused_and_onWorkoutResumed() {
        val mockSensorManager = mockk<SensorManager>(relaxed = true)
        val mockLinAcc = mockk<Sensor>(relaxed = true)
        val mockGravity = mockk<Sensor>(relaxed = true)
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) } returns mockLinAcc
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY) } returns mockGravity
        every { mockSensorManager.registerListener(any(), any<Sensor>(), any()) } returns true

        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.applicationContext } returns mockContext
        every { mockContext.getSystemService(Context.SENSOR_SERVICE) } returns mockSensorManager

        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true)
        RadarLightController.onWorkoutStarted(mockContext, isCycling = true)

        // Set mode to PELOTON (e.g. rider manually switched or group ride mode)
        RadarLightController.setLightMode(RadarLightMode.PELOTON)
        assertEquals(RadarLightMode.PELOTON, RadarLightController.currentMode.value)
        assertTrue("Sensor listening should be active during cycling workout", SmartBrakeLightDetector.isListening)

        RadarLightController.triggerBrakeLight(active = true, nowMs = 1000L)
        assertTrue(RadarLightController.isBrakeActive)

        // Pause workout
        RadarLightController.onWorkoutPaused()
        assertFalse("Active brake must be cleared on pause", RadarLightController.isBrakeActive)
        assertFalse("Sensor listening must be stopped on pause", SmartBrakeLightDetector.isListening)
        assertEquals("Light mode should revert from brake to pre-brake mode on pause", RadarLightMode.PELOTON, RadarLightController.currentMode.value)

        // Resume workout
        RadarLightController.onWorkoutResumed(mockContext)
        assertTrue("Sensor listening must be resumed on unpause", SmartBrakeLightDetector.isListening)
        assertEquals("PELOTON mode must be preserved on resume and not stomped to defaultMode", RadarLightMode.PELOTON, RadarLightController.currentMode.value)
    }

    @Test
    fun testRadarLightController_workoutStoppedFromPausedState_turnsOffTailLight() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true)
        RadarLightController.onPreferencesUpdated(
            TuningConfig(
                radarLightControlMode = RadarLightControlMode.FIXED_WORKOUT_MODE,
                radarLightDefaultMode = RadarLightMode.DAY_FLASH
            )
        )

        val mockContext = mockk<Context>(relaxed = true)
        RadarLightController.onWorkoutStarted(mockContext, isCycling = true)
        assertEquals(RadarLightMode.DAY_FLASH, RadarLightController.currentMode.value)

        // Workout paused: tail light must NOT turn off (remains DAY_FLASH for road safety)
        RadarLightController.onWorkoutPaused()
        assertEquals("Pausing workout must preserve tail light mode", RadarLightMode.DAY_FLASH, RadarLightController.currentMode.value)

        // Workout stopped from paused state (e.g. TrainingApplication.stopTracking when !TrackerService.isRunning)
        RadarLightController.onWorkoutStopped(mockContext)
        assertEquals("Stopping workout from paused state must turn off tail light", RadarLightMode.OFF, RadarLightController.currentMode.value)
        verify { mockDevice.setLightMode(RadarLightMode.OFF) }
    }

    @Test
    fun testRadarLightController_onWorkoutResumed_preservesNonCyclingSessionState() {
        val mockSensorManager = mockk<SensorManager>(relaxed = true)
        val mockLinAcc = mockk<Sensor>(relaxed = true)
        val mockGravity = mockk<Sensor>(relaxed = true)
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) } returns mockLinAcc
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY) } returns mockGravity
        every { mockSensorManager.registerListener(any(), any<Sensor>(), any()) } returns true

        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.applicationContext } returns mockContext
        every { mockContext.getSystemService(Context.SENSOR_SERVICE) } returns mockSensorManager

        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true)

        // Non-cycling workout started (e.g. Run, Gym)
        RadarLightController.onWorkoutStarted(mockContext, isCycling = false)
        assertFalse("Non-cycling workout must NOT register IMU sensors", SmartBrakeLightDetector.isListening)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)

        // Pause workout
        RadarLightController.onWorkoutPaused()

        // Resume workout without specifying isCycling (e.g. TrainingApplication call)
        RadarLightController.onWorkoutResumed(mockContext)
        assertFalse("Non-cycling workout session must NOT activate IMU sensors on resume", SmartBrakeLightDetector.isListening)
        assertEquals("Light mode must remain OFF for non-cycling session", RadarLightMode.OFF, RadarLightController.currentMode.value)
    }

    @Test
    fun testRadarLightController_onWorkoutStarted_nonCyclingWorkout_doesNotStartListening() {
        val mockContext = mockk<Context>(relaxed = true)
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true)

        // Non-cycling workout started (e.g. Run, Gym)
        RadarLightController.onWorkoutStarted(mockContext, isCycling = false)
        assertFalse("Non-cycling workout must NOT register IMU sensors", SmartBrakeLightDetector.isListening)
    }

    @Test
    fun testRadarLightController_onWorkoutStarted_withoutLightAvailable_doesNotStartListening() {
        val mockContext = mockk<Context>(relaxed = true)
        // No radar device connected (_isLightControlAvailable == false)
        RadarLightController.onWorkoutStarted(mockContext, isCycling = true)
        assertFalse("Workout without radar light control must NOT register IMU sensors", SmartBrakeLightDetector.isListening)
    }

    @Test
    fun testRadarLightController_registerRadarDevice_withoutLightSupport_doesNotStartListening() {
        val mockContext = mockk<Context>(relaxed = true)
        val mockRadarOnly = mockk<BTLERadarDevice>(relaxed = true)

        RadarLightController.onWorkoutStarted(mockContext, isCycling = true)

        // Radar without light support connects (e.g. Garmin RVR315)
        RadarLightController.registerRadarDevice(mockRadarOnly, lightSupported = false)
        assertFalse("Radar peripheral without light support must NOT register IMU sensors", SmartBrakeLightDetector.isListening)
    }

    /**
     * TST-CON-031.5: Verify setManualLightMode updates currentMode, flags manual override, and dispatches command.
     */
    @Test
    fun testRadarLightController_setManualLightMode_updatesModeAndSetsManualOverride() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)

        assertFalse(SmartRadarLightEngine.isManualOverridden)

        val result = RadarLightController.setManualLightMode(RadarLightMode.DAY_FLASH)

        assertTrue(result)
        assertEquals(RadarLightMode.DAY_FLASH, RadarLightController.currentMode.value)
        assertTrue(SmartRadarLightEngine.isManualOverridden)
        verify { mockDevice.setLightMode(RadarLightMode.DAY_FLASH) }
    }

    /**
     * TST-CON-031.5: Verify setManualLightMode prunes non-StVZO modes to SOLID when StVZO hardware is active.
     */
    @Test
    fun testRadarLightController_setManualLightMode_stvzoPruning() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = true)

        val result = RadarLightController.setManualLightMode(RadarLightMode.DAY_FLASH)

        assertTrue(result)
        assertEquals(RadarLightMode.SOLID, RadarLightController.currentMode.value)
        assertTrue(SmartRadarLightEngine.isManualOverridden)
        verify { mockDevice.setLightMode(RadarLightMode.SOLID) }
    }

    /**
     * TST-CON-031.5: Verify setManualLightMode fails safe without GATT dispatch when light control is unsupported.
     */
    @Test
    fun testRadarLightController_setManualLightMode_withoutLightSupport_failsGracefully() {
        val mockRadarOnly = mockk<BTLERadarDevice>(relaxed = true)
        RadarLightController.registerRadarDevice(mockRadarOnly, lightSupported = false)

        val result = RadarLightController.setManualLightMode(RadarLightMode.SOLID)

        assertFalse(result)
        assertFalse(RadarLightController.isLightControlAvailable.value)
    }

    /**
     * TST-CON-035.5: Sequential workouts hardware auto-bypass persistence.
     * Stopping a workout must not wipe hardware auto-bypass; sequential workouts must not register IMU listeners.
     */
    @Test
    fun testRadarLightController_sequentialWorkouts_hardwareBrakeAutoBypassPersists() {
        val mockSensorManager = mockk<SensorManager>(relaxed = true)
        val mockLinAcc = mockk<Sensor>(relaxed = true)
        val mockGravity = mockk<Sensor>(relaxed = true)
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) } returns mockLinAcc
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY) } returns mockGravity
        every { mockSensorManager.registerListener(any(), any<Sensor>(), any()) } returns true

        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.applicationContext } returns mockContext
        every { mockContext.getSystemService(Context.SENSOR_SERVICE) } returns mockSensorManager

        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true

        // Register Garmin RearVue 820 with hardware brake sensor
        RadarLightController.registerRadarDevice(
            mockDevice,
            lightSupported = true,
            isStvzo = false,
            hasHardwareBrakeSensor = true
        )
        assertTrue(RadarLightController.hasHardwareBrakeSensor.value)
        assertTrue(RadarLightController.isAutoBypassed.value)
        assertTrue(SmartBrakeLightDetector.isAutoBypassed)

        // Workout 1: Start
        RadarLightController.onWorkoutStarted(mockContext, isCycling = true)
        assertFalse("Workout 1 must not register IMU listeners due to auto-bypass", SmartBrakeLightDetector.isListening)

        // Workout 1: Stop
        RadarLightController.onWorkoutStopped(mockContext)
        assertTrue("SmartBrakeLightDetector auto-bypass must persist after workout stop", SmartBrakeLightDetector.isAutoBypassed)
        assertTrue("RadarLightController auto-bypass must persist after workout stop", RadarLightController.isAutoBypassed.value)

        // Workout 2: Start sequential workout
        RadarLightController.onWorkoutStarted(mockContext, isCycling = true)
        assertTrue("Auto-bypass must still be active for sequential workout", SmartBrakeLightDetector.isAutoBypassed)
        assertFalse("Sequential workout must NOT register IMU listeners when auto-bypassed", SmartBrakeLightDetector.isListening)
        verify(exactly = 0) { mockSensorManager.registerListener(SmartBrakeLightDetector, any<Sensor>(), any()) }

        RadarLightController.onWorkoutStopped(mockContext)
    }

    /**
     * TST-CON-035.7: Stuck brake light on pause in RADAR_ONLY_LIGHT_OFF restored to OFF.
     * Pausing workout while braking with preBrakeMode == OFF must restore RadarLightMode.OFF.
     */
    @Test
    fun testRadarLightController_onWorkoutPaused_withLightOffPreBrake_restoresOffMode() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true

        val mockContext = mockk<Context>(relaxed = true)
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)

        RadarLightController.onWorkoutStarted(mockContext, isCycling = true)
        RadarLightController.setLightMode(RadarLightMode.OFF)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)

        // Hard braking triggers brake light while light was OFF
        val triggered = RadarLightController.triggerBrakeLight(
            active = true,
            brakeMode = RadarLightMode.DAY_FLASH,
            nowMs = 1000L
        )
        assertTrue(triggered)
        assertTrue(RadarLightController.isBrakeActive)
        assertEquals(RadarLightMode.DAY_FLASH, RadarLightController.currentMode.value)
        verify { mockDevice.setLightMode(RadarLightMode.DAY_FLASH) }

        // Cyclist stops at intersection; workout auto-pauses
        RadarLightController.onWorkoutPaused()

        assertFalse("Brake flag must be cleared on pause", RadarLightController.isBrakeActive)
        assertFalse("IMU detector must stop listening on pause", SmartBrakeLightDetector.isListening)
        assertEquals("Pre-brake mode OFF must be restored on pause", RadarLightMode.OFF, RadarLightController.currentMode.value)
        verify { mockDevice.setLightMode(RadarLightMode.OFF) }
    }

    /**
     * TST-CON-031.9a / REQ-CON-031.8 / ATT-8674: Debounced mode cycling and StVZO capability filtering.
     * Non-StVZO: OFF -> AUTO -> PELOTON -> SOLID -> NIGHT_FLASH -> DAY_FLASH -> OFF.
     * StVZO: OFF -> AUTO -> SOLID -> OFF.
     */
    @Test
    fun testRadarLightController_debouncedCycleNextMode_andStvzo() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)

        assertTrue("Initial state must be AUTO", RadarLightController.isAutoMode.value)

        // Start from OFF for full Non-StVZO cycle: OFF -> AUTO -> PELOTON -> SOLID -> NIGHT_FLASH -> DAY_FLASH -> OFF
        assertTrue(RadarLightController.setManualLightMode(RadarLightMode.OFF))
        assertFalse(RadarLightController.isAutoMode.value)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)

        var selection = RadarLightController.cycleNextMode()
        assertTrue(selection.isAuto)
        assertTrue(RadarLightController.isAutoMode.value)

        selection = RadarLightController.cycleNextMode()
        assertFalse(selection.isAuto)
        assertEquals(RadarLightMode.PELOTON, selection.mode)
        assertEquals(RadarLightMode.PELOTON, RadarLightController.currentMode.value)
        assertFalse(RadarLightController.isAutoMode.value)

        selection = RadarLightController.cycleNextMode()
        assertFalse(selection.isAuto)
        assertEquals(RadarLightMode.SOLID, selection.mode)

        selection = RadarLightController.cycleNextMode()
        assertFalse(selection.isAuto)
        assertEquals(RadarLightMode.NIGHT_FLASH, selection.mode)

        selection = RadarLightController.cycleNextMode()
        assertFalse(selection.isAuto)
        assertEquals(RadarLightMode.DAY_FLASH, selection.mode)

        selection = RadarLightController.cycleNextMode()
        assertFalse(selection.isAuto)
        assertEquals(RadarLightMode.OFF, selection.mode)

        selection = RadarLightController.cycleNextMode()
        assertTrue(selection.isAuto)
        assertTrue(RadarLightController.isAutoMode.value)

        // StVZO cycle: OFF -> AUTO -> SOLID -> OFF (and AUTO -> SOLID -> OFF -> AUTO)
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = true)
        assertTrue(RadarLightController.setManualLightMode(RadarLightMode.OFF))
        assertFalse(RadarLightController.isAutoMode.value)

        selection = RadarLightController.cycleNextMode()
        assertTrue(selection.isAuto)
        assertTrue(RadarLightController.isAutoMode.value)

        selection = RadarLightController.cycleNextMode()
        assertFalse(selection.isAuto)
        assertEquals(RadarLightMode.SOLID, selection.mode)

        selection = RadarLightController.cycleNextMode()
        assertFalse(selection.isAuto)
        assertEquals(RadarLightMode.OFF, selection.mode)

        selection = RadarLightController.cycleNextMode()
        assertTrue(selection.isAuto)
        assertTrue(RadarLightController.isAutoMode.value)
    }

    /**
     * TST-CON-031.4a / REQ-CON-031.4: Workout lifecycle maintains user mode across rides.
     * Stop commands physical OFF without wiping persisted selection; next start restores selection.
     */
    @Test
    fun testRadarLightController_workoutStartStop_persistsAcrossRides() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        val mockContext = mockk<Context>(relaxed = true)

        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)
        RadarLightController.setManualLightMode(RadarLightMode.SOLID)

        assertFalse(RadarLightController.isAutoMode.value)
        assertEquals(RadarLightMode.SOLID, RadarLightController.currentMode.value)

        // Ride 1 starts
        RadarLightController.onWorkoutStarted(mockContext, isCycling = true)
        assertEquals(RadarLightMode.SOLID, RadarLightController.currentMode.value)
        verify { mockDevice.setLightMode(RadarLightMode.SOLID) }

        // Ride 1 stops: hardware dispatched OFF, but internal selection preserved
        RadarLightController.onWorkoutStopped(mockContext)
        assertEquals("Physical mode should reflect OFF on stop", RadarLightMode.OFF, RadarLightController.currentMode.value)
        verify { mockDevice.setLightMode(RadarLightMode.OFF) }

        // Ride 2 starts: resumes persisted selection
        RadarLightController.onWorkoutStarted(mockContext, isCycling = true)
        assertEquals("Ride 2 should restore SOLID preference", RadarLightMode.SOLID, RadarLightController.currentMode.value)
        verify(atLeast = 2) { mockDevice.setLightMode(RadarLightMode.SOLID) }
    }

    /**
     * Finding 2 & Finding 3: Selection outside active workout (e.g. EditDeviceDialog)
     * updates in-memory cache and is NOT stomped on workout start.
     */
    @Test
    fun testRadarLightController_outsideWorkoutSelection_persistsAcrossLifecycleAndWorkoutStart() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        val mockContext = mockk<Context>(relaxed = true)

        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)

        // User selects SOLID in EditDeviceDialog outside active workout
        RadarLightController.setManualLightMode(RadarLightMode.SOLID)
        assertFalse(RadarLightController.isAutoMode.value)
        assertEquals(RadarLightMode.SOLID, RadarLightController.currentMode.value)

        // Workout starts: must retain SOLID, not stomp with default AUTO
        RadarLightController.onWorkoutStarted(mockContext, isCycling = true)
        assertFalse(RadarLightController.isAutoMode.value)
        assertEquals(RadarLightMode.SOLID, RadarLightController.currentMode.value)

        // Workout stops
        RadarLightController.onWorkoutStopped(mockContext)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)

        // Outside workout, user switches back to AUTO
        RadarLightController.setAutoMode()
        assertTrue(RadarLightController.isAutoMode.value)

        // Workout starts: must retain AUTO
        RadarLightController.onWorkoutStarted(mockContext, isCycling = true)
        assertTrue(RadarLightController.isAutoMode.value)
    }

    /**
     * TST-CON-031 / TST-CON-031.2 / TST-CON-031.5 / ATT-7737:
     * Reconciling failed hardware GATT write reverts matching optimistic mode to confirmed fallback
     * while ignoring stale failures once user has switched to a newer mode.
     */
    @Test
    fun testRadarLightController_onHardwareLightModeWriteFailed_reconcilesCleanly() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)

        assertTrue(RadarLightController.setManualLightMode(RadarLightMode.NIGHT_FLASH))
        assertEquals(RadarLightMode.NIGHT_FLASH, RadarLightController.currentMode.value)
        assertEquals(RadarLightMode.NIGHT_FLASH, RadarStateRepository.getState().lightMode)

        // Write failure while NIGHT_FLASH is still active -> reverts cleanly to SOLID
        RadarLightController.onHardwareLightModeWriteFailed(RadarLightMode.NIGHT_FLASH, RadarLightMode.SOLID)
        assertEquals(RadarLightMode.SOLID, RadarLightController.currentMode.value)
        assertEquals(RadarLightMode.SOLID, RadarStateRepository.getState().lightMode)

        // Stale failure for NIGHT_FLASH must not stomp newer DAY_FLASH selection
        assertTrue(RadarLightController.setManualLightMode(RadarLightMode.DAY_FLASH))
        RadarLightController.onHardwareLightModeWriteFailed(RadarLightMode.NIGHT_FLASH, RadarLightMode.OFF)
        assertEquals(RadarLightMode.DAY_FLASH, RadarLightController.currentMode.value)
        assertEquals(RadarLightMode.DAY_FLASH, RadarStateRepository.getState().lightMode)
    }

    /**
     * TST-CON-031.4 / TST-CON-031.5 / ATT-7737:
     * Under StVZO pruning, setManualLightMode synchronizes RadarStateRepository to pruned SOLID mode
     * consistently with EditDeviceDialog's live currentMode selector binding.
     */
    @Test
    fun testRadarLightController_setManualLightMode_stvzoSynchronizesRepositoryState() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = true)

        assertTrue(RadarLightController.setManualLightMode(RadarLightMode.NIGHT_FLASH))
        assertEquals(RadarLightMode.SOLID, RadarLightController.currentMode.value)
        assertEquals(RadarLightMode.SOLID, RadarStateRepository.getState().lightMode)
        assertFalse(RadarLightController.isAutoMode.value)
    }

    /**
     * TST-CON-046.5 / REQ-CON-046.2, REQ-CON-031.8 (ATT-8455):
     * Manual override (setManualLightMode / cycleNextMode) keeps isAutoMode == false and
     * SmartRadarLightEngine suspended across incoming simulator/telemetry frames until setAutoMode().
     */
    @Test
    fun testRadarLightController_manualOverrideSurvivesIncomingFramesUntilSetAutoMode() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)
        SmartRadarLightEngine.isAutomationEnabled = true

        // 1. User selects manual mode via QuickSwitch / setManualLightMode
        assertTrue(RadarLightController.setManualLightMode(RadarLightMode.SOLID))
        assertFalse(RadarLightController.isAutoMode.value)
        assertFalse(RadarStateRepository.getState().isAutoMode)
        assertTrue(SmartRadarLightEngine.isManualOverridden)

        // Incoming hardware telemetry tick must NOT revert repository isAutoMode to true
        RadarStateRepository.updateThreatState(
            RadarThreatState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(RadarTarget(targetId = 1, rangeMeters = 60f, approachSpeedMps = 12f, threatLevel = ThreatLevel.APPROACHING)),
                lastUpdateRealtimeMs = 500L,
                source = RadarSource.BLE
            )
        )
        assertFalse(RadarLightController.isAutoMode.value)
        assertFalse(RadarStateRepository.getState().isAutoMode)
        assertTrue(SmartRadarLightEngine.isManualOverridden)

        // 2. User short-taps cycleNextMode() from SOLID -> NIGHT_FLASH (ascending intensity order)
        val selection = RadarLightController.cycleNextMode()
        assertFalse(selection.isAuto)
        assertEquals(RadarLightMode.NIGHT_FLASH, selection.mode)
        assertFalse(RadarStateRepository.getState().isAutoMode)

        // Another telemetry tick still preserves isAutoMode == false
        RadarStateRepository.updateThreatState(
            RadarThreatState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(RadarTarget(targetId = 1, rangeMeters = 45f, approachSpeedMps = 12f, threatLevel = ThreatLevel.APPROACHING)),
                lastUpdateRealtimeMs = 1000L,
                source = RadarSource.BLE
            )
        )
        assertFalse(RadarStateRepository.getState().isAutoMode)

        // 3. Explicit setAutoMode() restores isAutoMode == true and resumes SmartRadarLightEngine
        RadarLightController.setAutoMode()
        assertTrue(RadarLightController.isAutoMode.value)
        assertTrue(RadarStateRepository.getState().isAutoMode)
        assertFalse(SmartRadarLightEngine.isManualOverridden)
    }

    /**
     * TST-CON-048.2 / REQ-CON-048.2 (ATT-8450):
     * Offline manual mode selection updates preferredMode without live GATT dispatch, so UI never
     * highlights OFF when user configures SOLID/DAY_FLASH offline.
     */
    @Test
    fun testRadarLightController_offlineManualMode_updatesPreferredModeWithoutOffHighlight() {
        val dispatched = RadarLightController.setManualLightMode(RadarLightMode.SOLID)
        assertFalse("Offline dispatch must return false", dispatched)
        assertFalse(RadarLightController.isAutoMode.value)
        assertEquals(
            "Live currentMode remains OFF while disconnected",
            RadarLightMode.OFF,
            RadarLightController.currentMode.value
        )
        assertEquals(
            "Configured preferredMode must update to SOLID offline",
            RadarLightMode.SOLID,
            RadarLightController.preferredMode.value
        )

        // Switching back to Automatik retains last preferred manual mode and sets isAutoMode = true
        RadarLightController.setAutoMode()
        assertTrue(RadarLightController.isAutoMode.value)
        assertEquals(RadarLightMode.SOLID, RadarLightController.preferredMode.value)
    }

    /**
     * TST-CON-048.2 / REQ-CON-048.2 (ATT-8450):
     * Cold-start hydrateFromPreferences() populates isAutoMode and preferredMode from
     * TuningPreferencesDataStore before any workout starts.
     */
    @Test
    fun testRadarLightController_hydrateFromPreferences_loadsPersistedSelectionBeforeWorkoutStart() {
        val mockDataStore = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockDataStore.getTuningConfig() } returns TuningConfig(
            radarLightControlMode = RadarLightControlMode.FIXED_WORKOUT_MODE,
            radarLightDefaultMode = RadarLightMode.NIGHT_FLASH
        )
        TuningPreferencesDataStore.setInstanceForTesting(mockDataStore)
        val mockContext = mockk<Context>(relaxed = true)

        assertTrue(RadarLightController.hydrateFromPreferences(mockContext))
        assertFalse(RadarLightController.isAutoMode.value)
        assertEquals(RadarLightMode.NIGHT_FLASH, RadarLightController.preferredMode.value)

        // Subsequent workout start applies hydrated mode once hardware connects
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)
        RadarLightController.onWorkoutStarted(mockContext, isCycling = true)

        assertEquals(RadarLightMode.NIGHT_FLASH, RadarLightController.currentMode.value)
        verify { mockDevice.setLightMode(RadarLightMode.NIGHT_FLASH) }
    }

    /**
     * TST-CON-048.2 / REQ-CON-048.2 (ATT-8450):
     * Disconnecting an StVZO radar must reset isStvzo so subsequent offline EditDeviceDialog views
     * do not inherit a stale StVZO flag.
     */
    @Test
    fun testRadarLightController_unregisterRadarDevice_resetsIsStvzo() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = true)
        assertTrue(RadarLightController.isStvzo.value)

        RadarLightController.unregisterRadarDevice(mockDevice)
        assertFalse(RadarLightController.isLightControlAvailable.value)
        assertFalse("isStvzo must reset to false on disconnect", RadarLightController.isStvzo.value)
    }

    /**
     * TST-CON-059.1 / REQ-CON-059.1 (ATT-8673):
     * Switching from manual light mode to Automatik outside a workout, mid-ride (after starting in manual mode),
     * and while paused immediately applies the computed automatic mode across Daytime, Night/Tunnel, StVZO,
     * live threat, and offline states without leaking sensor listeners while paused.
     */
    @Test
    fun testSetAutoMode_outsideMidRideAndPaused_immediatelyAppliesAutoWithoutPausedSensorLeak_tstCon059_1() {
        var fakeNowMs = 1000L
        mockkStatic(android.os.SystemClock::class)
        every { android.os.SystemClock.elapsedRealtime() } answers { fakeNowMs }
        try {
            val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
            every { mockDevice.setLightMode(any()) } returns true
            RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)

            // 1. Outside active workout (Daytime Stage 0): manual SOLID -> setAutoMode() immediately dispatches OFF
            assertTrue(RadarLightController.setManualLightMode(RadarLightMode.SOLID))
            assertEquals(RadarLightMode.SOLID, RadarLightController.currentMode.value)
            assertFalse(SmartRadarLightEngine.isAutomationEnabled)

            RadarLightController.setAutoMode()
            assertTrue(RadarLightController.isAutoMode.value)
            assertTrue(SmartRadarLightEngine.isAutomationEnabled)
            assertFalse(SmartRadarLightEngine.isManualOverridden)
            assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)
            assertEquals(RadarLightMode.OFF, RadarStateRepository.lightState.value.lightMode)
            verify { mockDevice.setLightMode(RadarLightMode.OFF) }

            // 2. Outside workout with live FAST_APPROACHING threat in Daytime: manual PELOTON -> setAutoMode() -> DAY_FLASH
            fakeNowMs = 2000L
            RadarStateRepository.updateThreatState(
                RadarThreatState(
                    connectionState = RadarConnectionState.CONNECTED,
                    overallThreatLevel = ThreatLevel.FAST_APPROACHING,
                    targets = listOf(RadarTarget(1, 30f, 22f, ThreatLevel.FAST_APPROACHING)),
                    lastUpdateRealtimeMs = fakeNowMs,
                    source = RadarSource.BLE
                )
            )
            assertTrue(RadarLightController.setManualLightMode(RadarLightMode.PELOTON))
            RadarLightController.setAutoMode()
            assertEquals(RadarLightMode.DAY_FLASH, RadarLightController.currentMode.value)
            verify { mockDevice.setLightMode(RadarLightMode.DAY_FLASH) }

            // 3. Outside workout in Night (DUSK_NIGHT) with clear road after cooldown: manual DAY_FLASH -> setAutoMode() -> PELOTON
            fakeNowMs = 20_000L
            RadarStateRepository.updateThreatState(
                RadarThreatState(
                    connectionState = RadarConnectionState.CONNECTED,
                    overallThreatLevel = ThreatLevel.NONE,
                    targets = emptyList(),
                    lastUpdateRealtimeMs = fakeNowMs,
                    source = RadarSource.BLE
                )
            )
            SmartRadarLightEngine.onLocationAndTimeChanged(52.52, 13.405, epochTimeMs = 1782083160000L, nowMs = fakeNowMs)
            assertEquals(SolarElevationCalculator.SolarProfile.DUSK_NIGHT, SmartRadarLightEngine.currentSolarProfile)
            assertTrue(RadarLightController.setManualLightMode(RadarLightMode.DAY_FLASH))
            RadarLightController.setAutoMode()
            assertEquals(RadarLightMode.PELOTON, RadarLightController.currentMode.value)
            verify { mockDevice.setLightMode(RadarLightMode.PELOTON) }

            // 4. StVZO hardware in Night/Tunnel: manual OFF -> setAutoMode() clamps PELOTON to SOLID
            RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = true)
            assertTrue(RadarLightController.setManualLightMode(RadarLightMode.OFF))
            RadarLightController.setAutoMode()
            assertEquals(RadarLightMode.SOLID, RadarLightController.currentMode.value)
            verify { mockDevice.setLightMode(RadarLightMode.SOLID) }

            // 5. Mid-ride switch from Manual workout start -> setAutoMode() starts SmartRadarLightEngine sensors,
            //    while calling setAutoMode() while PAUSED dispatches baseline with ZERO sensor listener registration
            RadarLightController.reset()
            val mockSensorManager = mockk<SensorManager>(relaxed = true)
            val mockLightSensor = mockk<Sensor>(relaxed = true)
            val mockProxSensor = mockk<Sensor>(relaxed = true)
            every { mockSensorManager.getDefaultSensor(Sensor.TYPE_LIGHT) } returns mockLightSensor
            every { mockSensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY) } returns mockProxSensor
            every { mockSensorManager.registerListener(any(), any<Sensor>(), any()) } returns true
            val mockContext = mockk<Context>(relaxed = true)
            every { mockContext.applicationContext } returns mockContext
            every { mockContext.getSystemService(Context.SENSOR_SERVICE) } returns mockSensorManager

            RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)
            assertTrue(RadarLightController.setManualLightMode(RadarLightMode.SOLID))
            RadarLightController.onWorkoutStarted(mockContext, isCycling = true)
            assertFalse("Engine must not start sensors while workout started in manual mode", SmartRadarLightEngine.isListening)

            // Mid-ride switch to Automatik starts sensors AND transitions light from SOLID -> OFF
            RadarLightController.setAutoMode()
            assertTrue("Mid-ride setAutoMode must start SmartRadarLightEngine sensor listeners", SmartRadarLightEngine.isListening)
            assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)

            // Pause workout -> sensors stop; switch manual SOLID -> setAutoMode() while paused dispatches OFF without re-registering sensors
            RadarLightController.onWorkoutPaused()
            assertFalse(SmartRadarLightEngine.isListening)
            assertTrue(SmartRadarLightEngine.isWorkoutPaused)
            assertTrue(RadarLightController.setManualLightMode(RadarLightMode.SOLID))
            assertEquals(RadarLightMode.SOLID, RadarLightController.currentMode.value)

            RadarLightController.setAutoMode()
            assertEquals("Paused setAutoMode must still immediately update light mode", RadarLightMode.OFF, RadarLightController.currentMode.value)
            assertFalse("Paused setAutoMode must NOT re-register ambient/proximity sensors", SmartRadarLightEngine.isListening)

            // Resume workout -> sensors cleanly re-register
            RadarLightController.onWorkoutResumed(mockContext)
            assertTrue("Resuming workout must re-register SmartRadarLightEngine sensors", SmartRadarLightEngine.isListening)
            assertFalse(SmartRadarLightEngine.isWorkoutPaused)

            // 6. Offline setAutoMode() preserves gated OFF mutation without poisoning lastDispatchedMode
            RadarLightController.reset()
            RadarLightController.setManualLightMode(RadarLightMode.SOLID)
            RadarLightController.setAutoMode()
            assertTrue(RadarLightController.isAutoMode.value)
            assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)
            assertEquals(null, SmartRadarLightEngine.lastDispatchedMode)
        } finally {
            unmockkStatic(android.os.SystemClock::class)
        }
    }

    /**
     * TST-CON-059.2 / REQ-CON-059.2 (ATT-8673):
     * Debounced cycleNextMode() (`DAY_FLASH -> OFF -> AUTO` flush dispatch & rapid `OFF -> AUTO -> PELOTON -> SOLID`
     * single-write coalescing) plus Night/Tunnel onWorkoutStopped() post-stop non-resuscitation.
     */
    @Test
    fun testCycleNextMode_debouncedOffToAutoAndPostStopNonResuscitation_tstCon059_2() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        val dispatchedModes = mutableListOf<RadarLightMode>()
        every { mockDevice.setLightMode(any()) } answers {
            dispatchedModes.add(firstArg())
            true
        }
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)

        // 1. DAY_FLASH -> cycleNextMode() [OFF debounced] -> cycleNextMode() [AUTO] within < 400ms
        assertTrue(RadarLightController.setManualLightMode(RadarLightMode.DAY_FLASH))
        dispatchedModes.clear()

        val stepOff = RadarLightController.cycleNextMode()
        assertFalse(stepOff.isAuto)
        assertEquals(RadarLightMode.OFF, stepOff.mode)
        assertTrue("Debounced step must not dispatch before flush", dispatchedModes.isEmpty())

        val stepAuto = RadarLightController.cycleNextMode()
        assertTrue(stepAuto.isAuto)
        assertTrue(RadarLightController.isAutoMode.value)
        assertTrue("Debounced OFF -> AUTO must not dispatch before 400ms flush", dispatchedModes.isEmpty())

        // Flush debounce: hardware MUST receive OFF (not remain stuck on DAY_FLASH!)
        RadarLightController.flushDebounce()
        assertEquals(listOf(RadarLightMode.OFF), dispatchedModes)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)
        assertTrue(SmartRadarLightEngine.isAutomationEnabled)
        assertFalse(SmartRadarLightEngine.isManualOverridden)

        // 2. Rapid OFF -> AUTO -> PELOTON -> SOLID coalesces to strictly 1 hardware write (SOLID)
        assertTrue(RadarLightController.setManualLightMode(RadarLightMode.OFF))
        dispatchedModes.clear()
        RadarLightController.cycleNextMode() // AUTO
        RadarLightController.cycleNextMode() // PELOTON
        val stepSolid = RadarLightController.cycleNextMode() // SOLID
        assertEquals(RadarLightMode.SOLID, stepSolid.mode)
        assertTrue("Zero hardware writes permitted during rapid taps", dispatchedModes.isEmpty())

        RadarLightController.flushDebounce()
        assertEquals("Rapid OFF->AUTO->PELOTON->SOLID must emit strictly 1 write (SOLID)", listOf(RadarLightMode.SOLID), dispatchedModes)

        // 3. Night/Tunnel onWorkoutStopped() non-resuscitation (< 1500ms & > 1500ms after prior dispatch)
        RadarLightController.reset()
        dispatchedModes.clear()
        val mockContext = mockk<Context>(relaxed = true)
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)
        SmartRadarLightEngine.onLocationAndTimeChanged(52.52, 13.405, epochTimeMs = 1782083160000L, nowMs = 5000L)
        RadarLightController.onWorkoutStarted(mockContext, isCycling = true)
        RadarLightController.setAutoMode()
        assertEquals(RadarLightMode.PELOTON, RadarLightController.currentMode.value)

        dispatchedModes.clear()
        RadarLightController.onWorkoutStopped(mockContext)
        assertEquals("Stop in night AUTO mode must emit ONLY OFF with zero spurious PELOTON", listOf(RadarLightMode.OFF), dispatchedModes)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)
        assertFalse("Automation must be disabled after stop", SmartRadarLightEngine.isAutomationEnabled)
        assertFalse("Pending rate-limit dispatch must be cleared on stop", SmartRadarLightEngine.hasPendingDispatch())
        assertFalse("Flushing pending dispatch post-stop must never resuscitate light", SmartRadarLightEngine.flushPendingDispatch(nowMs = 100_000L))
        assertEquals(listOf(RadarLightMode.OFF), dispatchedModes)
    }

    /**
     * TST-CON-059.4 / REQ-CON-059.4 (ATT-8673):
     * Switching to Automatik during active braking & 2.0s hold never preempts brake light,
     * and hold expiry immediately transitions to the computed automatic mode without stalling on stale preBrakeMode.
     */
    @Test
    fun testSetAutoMode_duringActiveBrakeLight_preservesBrakeAndAppliesAutoAfterHold_tstCon059_4() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)

        // Start in manual SOLID, then trigger hard braking -> DAY_FLASH
        assertTrue(RadarLightController.setManualLightMode(RadarLightMode.SOLID))
        assertTrue(RadarLightController.triggerBrakeLight(active = true, brakeMode = RadarLightMode.DAY_FLASH, nowMs = 1000L))
        assertTrue(RadarLightController.isBrakeActive)
        assertEquals(RadarLightMode.DAY_FLASH, RadarLightController.currentMode.value)

        // Switch to Automatik during active braking -> MUST NOT preempt brake light
        RadarLightController.setAutoMode()
        assertTrue(RadarLightController.isAutoMode.value)
        assertTrue(RadarLightController.isBrakeActive)
        assertEquals("Active brake light must NOT be preempted by setAutoMode()", RadarLightMode.DAY_FLASH, RadarLightController.currentMode.value)
        assertEquals(RadarLightMode.DAY_FLASH, RadarStateRepository.lightState.value.lightMode)

        // Release brake into 2.0s hold window
        RadarLightController.triggerBrakeLight(active = false, nowMs = 1500L)
        assertFalse("setAutomationLightMode must return false while brake hold active", RadarLightController.setAutomationLightMode(RadarLightMode.OFF))
        assertEquals(RadarLightMode.DAY_FLASH, RadarLightController.currentMode.value)

        // Hold expires at 3500ms -> immediately dispatches computed automatic Daytime Stage 0 (OFF), NOT stale SOLID
        assertTrue(RadarLightController.checkAndRestorePreBrakeMode(nowMs = 3500L))
        assertFalse(RadarLightController.isBrakeActive)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)
        assertEquals(RadarLightMode.OFF, RadarStateRepository.lightState.value.lightMode)
        verify { mockDevice.setLightMode(RadarLightMode.OFF) }
    }

    /**
     * TST-CON-065.1 / REQ-CON-065.1, REQ-CON-065.2 (ATT-9814):
     * Verifies resolveIsCycling() across null binder + live BANALService BIKE/RUN/CONFLICT/user-locked OTHER/
     * unlocked radar-connected states, and verifies onWorkoutResumed(ctx) heals stale isCyclingSession=false
     * when BANALService == BIKE while preserving non-cycling on UNKNOWN/RUN/CONFLICT.
     */
    @Test
    fun testResolveIsCyclingAndResumeHealing_handlesBindRaceConflictAndUserLock_tstCon065_1() {
        val mockSensorManager = mockk<SensorManager>(relaxed = true)
        val mockLightSensor = mockk<Sensor>(relaxed = true)
        val mockLinAcc = mockk<Sensor>(relaxed = true)
        val mockGravity = mockk<Sensor>(relaxed = true)
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_LIGHT) } returns mockLightSensor
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) } returns mockLinAcc
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY) } returns mockGravity
        every { mockSensorManager.registerListener(any(), any<Sensor>(), any()) } returns true

        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.applicationContext } returns mockContext
        every { mockContext.getSystemService(Context.SENSOR_SERVICE) } returns mockSensorManager

        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true

        val mockBanal = mockk<com.atrainingtracker.banalservice.BANALService>(relaxed = true)
        var fakeNowMs = 1_000L
        mockkStatic(android.os.SystemClock::class)
        every { android.os.SystemClock.elapsedRealtime() } answers { fakeNowMs }
        SmartRadarLightEngine.coroutineDispatcher = kotlinx.coroutines.Dispatchers.Unconfined
        try {
            com.atrainingtracker.banalservice.BANALService.setServiceInstanceForTesting(mockBanal)

            // 1. null binder + live BANALService BIKE -> true
            every { mockBanal.bSportType } returns com.atrainingtracker.banalservice.BSportType.BIKE
            every { mockBanal.authoritativeBSportType } returns com.atrainingtracker.banalservice.BSportType.BIKE
            every { mockBanal.isUserSportLocked } returns false
            assertTrue("null binder with live BIKE must resolve true", RadarLightController.resolveIsCycling(null))

            // 2. RUN_SPEED + BIKE_RADAR CONFLICT swallowed by getBSportType() into UNKNOWN -> MUST return false!
            RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)
            every { mockBanal.bSportType } returns com.atrainingtracker.banalservice.BSportType.UNKNOWN
            every { mockBanal.authoritativeBSportType } returns com.atrainingtracker.banalservice.BSportType.CONFLICT
            every { mockBanal.isUserSportLocked } returns false
            assertFalse("CONFLICT swallowed as UNKNOWN must NEVER resolve to cycling", RadarLightController.resolveIsCycling(null))

            // 3. Tier-1 user-locked OTHER (UNKNOWN) -> MUST return false even with registered radar!
            every { mockBanal.authoritativeBSportType } returns com.atrainingtracker.banalservice.BSportType.UNKNOWN
            every { mockBanal.isUserSportLocked } returns true
            assertFalse("Tier-1 user-locked OTHER must return false even with connected radar", RadarLightController.resolveIsCycling(null))

            // 4. Unlocked, non-CONFLICT UNKNOWN with registered radar -> true; without radar -> false
            every { mockBanal.isUserSportLocked } returns false
            every { mockBanal.effectiveBSportType } returns com.atrainingtracker.banalservice.BSportType.UNKNOWN
            assertTrue("Unlocked UNKNOWN with registered radar must resolve true", RadarLightController.resolveIsCycling(null))
            RadarLightController.unregisterRadarDevice(mockDevice)
            assertFalse("Unlocked UNKNOWN without radar must resolve false", RadarLightController.resolveIsCycling(null))

            // 5. Stale isCyclingSession = false healed on onWorkoutResumed(ctx) when BANALService == BIKE
            RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)
            RadarLightController.onPreferencesUpdated(
                TuningConfig(radarLightControlMode = RadarLightControlMode.SMART_AUTOMATION)
            )
            RadarLightController.onWorkoutStarted(mockContext, isCycling = false)
            assertFalse(SmartBrakeLightDetector.isListening)
            assertFalse(SmartRadarLightEngine.isWorkoutActive)
            RadarLightController.onWorkoutPaused()

            // First try resume while CONFLICT -> must stay non-cycling
            every { mockBanal.bSportType } returns com.atrainingtracker.banalservice.BSportType.UNKNOWN
            every { mockBanal.authoritativeBSportType } returns com.atrainingtracker.banalservice.BSportType.CONFLICT
            RadarLightController.onWorkoutResumed(mockContext)
            assertFalse("CONFLICT on resume must keep non-cycling", SmartBrakeLightDetector.isListening)

            // Now pause & resume while BANALService == BIKE -> heals stale false and starts SmartRadarLightEngine
            RadarLightController.onWorkoutPaused()
            every { mockBanal.bSportType } returns com.atrainingtracker.banalservice.BSportType.BIKE
            every { mockBanal.authoritativeBSportType } returns com.atrainingtracker.banalservice.BSportType.BIKE
            RadarLightController.onWorkoutResumed(mockContext)
            assertTrue("Resume with live BIKE must heal stale false and start brake detector", SmartBrakeLightDetector.isListening)
            assertTrue("Resume with live BIKE must start SmartRadarLightEngine", SmartRadarLightEngine.isWorkoutActive)

            // Threat escalation works end-to-end via RadarStateRepository -> SmartRadarLightEngine -> RadarLightController
            fakeNowMs = 10_000L
            RadarStateRepository.updateThreatState(
                RadarThreatState(
                    connectionState = RadarConnectionState.CONNECTED,
                    overallThreatLevel = ThreatLevel.APPROACHING,
                    targets = listOf(RadarTarget(1, 50f, 12f, ThreatLevel.APPROACHING)),
                    lastUpdateRealtimeMs = fakeNowMs,
                    source = RadarSource.BLE
                )
            )
            assertEquals(RadarLightMode.SOLID, RadarLightController.currentMode.value)
            fakeNowMs = 15_000L
            RadarStateRepository.updateThreatState(
                RadarThreatState(
                    connectionState = RadarConnectionState.CONNECTED,
                    overallThreatLevel = ThreatLevel.FAST_APPROACHING,
                    targets = listOf(RadarTarget(1, 25f, 22f, ThreatLevel.FAST_APPROACHING)),
                    lastUpdateRealtimeMs = fakeNowMs,
                    source = RadarSource.BLE
                )
            )
            assertEquals(RadarLightMode.DAY_FLASH, RadarLightController.currentMode.value)
        } finally {
            SmartRadarLightEngine.coroutineDispatcher = kotlinx.coroutines.Dispatchers.Default
            unmockkStatic(android.os.SystemClock::class)
            com.atrainingtracker.banalservice.BANALService.setServiceInstanceForTesting(null)
        }
    }

    /**
     * TST-CON-065.1 / REQ-CON-065.2 (ATT-9814):
     * Verifies isWorkoutSessionOpen isolates idle READY, updates paused sessions without registering sensors,
     * handles BIKE -> RUN -> BIKE demotion/re-promotion (incl. MANUAL preservation), and promotes open
     * sessions on mid-ride registerRadarDevice() strictly on BIKE && !CONFLICT.
     */
    @Test
    fun testSessionStateMachine_readyNoOp_pausedSync_bikeRunBikeDemotion_andMidRideRegister_tstCon065_1() {
        val mockSensorManager = mockk<SensorManager>(relaxed = true)
        val mockLightSensor = mockk<Sensor>(relaxed = true)
        val mockLinAcc = mockk<Sensor>(relaxed = true)
        val mockGravity = mockk<Sensor>(relaxed = true)
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_LIGHT) } returns mockLightSensor
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) } returns mockLinAcc
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY) } returns mockGravity
        every { mockSensorManager.registerListener(any(), any<Sensor>(), any()) } returns true

        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.applicationContext } returns mockContext
        every { mockContext.getSystemService(Context.SENSOR_SERVICE) } returns mockSensorManager

        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)
        RadarLightController.onPreferencesUpdated(
            TuningConfig(
                radarLightControlMode = RadarLightControlMode.FIXED_WORKOUT_MODE,
                radarLightDefaultMode = RadarLightMode.SOLID
            )
        )

        // 1. Idle READY: onActiveSportTypeChanged MUST be a complete no-op
        RadarLightController.onActiveSportTypeChanged(mockContext, isCycling = true, isPaused = false)
        assertFalse("Idle READY must never start brake detector", SmartBrakeLightDetector.isListening)
        assertEquals("Idle READY must never dispatch light mode", RadarLightMode.OFF, RadarLightController.currentMode.value)

        // 2. BIKE -> RUN demotion clears brake hold & turns light OFF, preserving open session for RUN -> BIKE
        RadarLightController.onWorkoutStarted(mockContext, isCycling = true)
        assertEquals(RadarLightMode.SOLID, RadarLightController.currentMode.value)
        RadarLightController.triggerBrakeLight(active = true, brakeMode = RadarLightMode.DAY_FLASH, nowMs = 1000L)
        assertTrue(RadarLightController.isBrakeActive)

        RadarLightController.onActiveSportTypeChanged(mockContext, isCycling = false, isPaused = false)
        assertFalse("BIKE -> RUN demotion must clear active brake hold", RadarLightController.isBrakeActive)
        assertFalse("BIKE -> RUN demotion must stop brake detector", SmartBrakeLightDetector.isListening)
        assertEquals("BIKE -> RUN demotion must turn light OFF in non-MANUAL mode", RadarLightMode.OFF, RadarLightController.currentMode.value)
        verify(exactly = 0) { mockDevice.disconnectLight() }

        // RUN -> BIKE re-promotion succeeds because session & appContext were preserved
        RadarLightController.onActiveSportTypeChanged(mockContext, isCycling = true, isPaused = false)
        assertTrue("RUN -> BIKE re-promotion must restart brake detector", SmartBrakeLightDetector.isListening)
        assertEquals(RadarLightMode.SOLID, RadarLightController.currentMode.value)

        // 3. MANUAL mode preserved across BIKE -> RUN demotion
        RadarLightController.onPreferencesUpdated(TuningConfig(radarLightControlMode = RadarLightControlMode.MANUAL))
        RadarLightController.setLightMode(RadarLightMode.PELOTON)
        RadarLightController.onActiveSportTypeChanged(mockContext, isCycling = false, isPaused = false)
        assertEquals("MANUAL mode light must not be forced OFF on demotion", RadarLightMode.PELOTON, RadarLightController.currentMode.value)

        // 4. Paused workout: mid-ride registerRadarDevice() with BANALService == BIKE updates isCyclingSession without starting sensors
        RadarLightController.onWorkoutStopped(mockContext)
        RadarLightController.reset()
        RadarLightController.onPreferencesUpdated(
            TuningConfig(radarLightControlMode = RadarLightControlMode.SMART_AUTOMATION)
        )
        RadarLightController.onWorkoutStarted(mockContext, isCycling = false)
        RadarLightController.onWorkoutPaused()

        val mockBanal = mockk<com.atrainingtracker.banalservice.BANALService>(relaxed = true)
        every { mockBanal.bSportType } returns com.atrainingtracker.banalservice.BSportType.BIKE
        every { mockBanal.authoritativeBSportType } returns com.atrainingtracker.banalservice.BSportType.BIKE
        try {
            com.atrainingtracker.banalservice.BANALService.setServiceInstanceForTesting(mockBanal)
            RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)
            assertFalse("Paused registerRadarDevice must NOT start IMU sensors", SmartBrakeLightDetector.isListening)
            assertFalse("Paused registerRadarDevice must NOT start ambient light sensors", SmartRadarLightEngine.isListening)

            // Resume with no BANALService (simulating preserved isCyclingSession = true from paused promotion!)
            com.atrainingtracker.banalservice.BANALService.setServiceInstanceForTesting(null)
            RadarLightController.onWorkoutResumed(mockContext)
            assertTrue("Resuming after paused radar promotion must activate brake detector", SmartBrakeLightDetector.isListening)
            assertTrue("Resuming after paused radar promotion must activate SmartRadarLightEngine", SmartRadarLightEngine.isWorkoutActive)
        } finally {
            com.atrainingtracker.banalservice.BANALService.setServiceInstanceForTesting(null)
        }
    }

    /**
     * ERR-04 & RES-04 (ATT-10131): Verifies debounced light dispatch logs a warning when
     * Handler.postDelayed returns false (no silent swallowing) and reset() cancels child coroutines.
     */
    @Test
    fun testDebouncedDispatchFailureLogsWarning_andResetCancelsPersistenceChildren_err04_res04() {
        val mockDevice = mockk<BTLERadarDevice>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)

        val mockHandler = mockk<android.os.Handler>(relaxed = true)
        every { mockHandler.postDelayed(any(), any()) } returns false
        RadarLightController.setHandlerForTesting(mockHandler)

        RadarLightController.cycleNextMode()
        verify(atLeast = 1) {
            Log.w(
                "RadarLightController",
                match<String> { it.contains("postDelayed returned false") && it.contains("debounced light mode dispatch") }
            )
        }

        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        RadarLightController.setPersistenceScopeForTesting(testScope)
        val pendingJob = testScope.launch {
            CompletableDeferred<Unit>().await()
        }
        assertTrue("Child job should be active before reset()", pendingJob.isActive)

        RadarLightController.reset()
        assertTrue("reset() must cancel pending child coroutines on persistenceScope", pendingJob.isCancelled)
        assertTrue("Parent SupervisorJob must remain alive after cancelChildren()", testScope.isActive)

        var postResetRan = false
        testScope.launch { postResetRan = true }
        assertTrue("Post-reset launch on SupervisorJob scope must still execute", postResetRan)

        // Controller defaultPersistenceScope must remain usable after reset()
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)
        assertTrue("Controller must accept registrations cleanly after reset()", RadarLightController.isLightControlAvailable.value)
    }

    /**
     * TST-CON-061.1 / REQ-CON-061.1 (`ATT-9813` Gate 3 Rev 1):
     * Unregistering a non-active offline radar device MUST early-return without wiping the active
     * radar's [RadarStateRepository.lightState] or stopping [SmartBrakeLightDetector].
     */
    @Test
    fun testUnregisterNonActiveRadarDevice_preservesActiveLightStateAndBrakeDetector_tstCon061_1() {
        val mockSensorManager = mockk<SensorManager>(relaxed = true)
        val mockLightSensor = mockk<Sensor>(relaxed = true)
        val mockLinAcc = mockk<Sensor>(relaxed = true)
        val mockGravity = mockk<Sensor>(relaxed = true)
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_LIGHT) } returns mockLightSensor
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) } returns mockLinAcc
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY) } returns mockGravity
        every { mockSensorManager.registerListener(any(), any<Sensor>(), any()) } returns true

        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.applicationContext } returns mockContext
        every { mockContext.getSystemService(Context.SENSOR_SERVICE) } returns mockSensorManager

        val activeRadar = mockk<BTLERadarDevice>(relaxed = true)
        val offlineRadar = mockk<BTLERadarDevice>(relaxed = true)
        every { activeRadar.setLightMode(any()) } returns true

        RadarLightController.onPreferencesUpdated(
            TuningConfig(
                radarLightControlMode = RadarLightControlMode.SMART_AUTOMATION,
                radarBrakeLightEnabled = true
            )
        )
        RadarLightController.registerRadarDevice(activeRadar, lightSupported = true, isStvzo = false, hasHardwareBrakeSensor = false)
        RadarLightController.onWorkoutStarted(mockContext, isCycling = true)

        val activeModeBefore = RadarStateRepository.lightState.value.lightMode
        assertTrue("Active radar light control must be available", RadarLightController.isLightControlAvailable.value)
        assertTrue("Repository light state must report lightSupported=true", RadarStateRepository.lightState.value.isLightControlSupported)
        assertTrue("SmartBrakeLightDetector must be listening during cycling workout", SmartBrakeLightDetector.isListening)

        // Offline secondary radar shuts down and calls unregisterRadarDevice(offlineRadar)
        RadarLightController.unregisterRadarDevice(offlineRadar)

        assertTrue("Non-active unregister must preserve isLightControlAvailable", RadarLightController.isLightControlAvailable.value)
        assertTrue("Non-active unregister must preserve repository isLightControlSupported", RadarStateRepository.lightState.value.isLightControlSupported)
        assertEquals("Non-active unregister must preserve active light mode", activeModeBefore, RadarStateRepository.lightState.value.lightMode)
        assertTrue("Non-active unregister must not stop SmartBrakeLightDetector", SmartBrakeLightDetector.isListening)

        // Active radar itself unregisters -> cleanly tears down light state and brake detector
        RadarLightController.unregisterRadarDevice(activeRadar)
        assertFalse(RadarLightController.isLightControlAvailable.value)
        assertFalse(RadarStateRepository.lightState.value.isLightControlSupported)
        assertEquals(RadarLightMode.OFF, RadarStateRepository.lightState.value.lightMode)
        assertFalse(SmartBrakeLightDetector.isListening)
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-CON-073.5")
    fun nonActiveUnregisterPreservesLiveLightAndHydrateAsyncRethrowsCancellation_tstCon073_5() {
        // 1. Non-active radar unregister preserves live radar light & SmartBrakeLightDetector (REQ-CON-061.1 / REQ-CON-072.5)
        val activeRadar = mockk<BTLERadarDevice>(relaxed = true)
        val nonActiveRadar = mockk<BTLERadarDevice>(relaxed = true)
        RadarLightController.registerRadarDevice(activeRadar, lightSupported = true, isStvzo = false, hasHardwareBrakeSensor = false)
        val liveMode = RadarStateRepository.lightState.value.lightMode
        RadarLightController.unregisterRadarDevice(nonActiveRadar)
        assertTrue(RadarLightController.isLightControlAvailable.value)
        assertEquals(liveMode, RadarStateRepository.lightState.value.lightMode)
        RadarLightController.unregisterRadarDevice(activeRadar)

        // 2. Cancelled coroutine inside hydrateFromPreferencesAsync() must rethrow CancellationException (never swallow it)
        val mockCtx = mockk<android.content.Context>(relaxed = true)
        val tmpDir = java.io.File(System.getProperty("java.io.tmpdir") ?: "/tmp")
        every { mockCtx.applicationContext } returns mockCtx
        every { mockCtx.filesDir } returns tmpDir
        val mockStore = mockk<com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore>(relaxed = true)
        every { mockStore.tuningConfigFlow } returns kotlinx.coroutines.flow.flow {
            throw kotlinx.coroutines.CancellationException("cancelled")
        }
        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.setInstanceForTesting(mockStore)
        try {
            var caughtCancellation = false
            try {
                kotlinx.coroutines.runBlocking {
                    RadarLightController.hydrateFromPreferencesAsync(mockCtx)
                }
            } catch (_: kotlinx.coroutines.CancellationException) {
                caughtCancellation = true
            }
            assertTrue("hydrateFromPreferencesAsync must rethrow CancellationException", caughtCancellation)
        } finally {
            com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.setInstanceForTesting(null)
        }
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-CON-078.2")
    fun testHardwareThreatFlashPolicyDispatchDefaultsOverridesAndDeduplication_tstCon078_2() {
        RadarLightController.reset()
        val threatFlashCalls = mutableListOf<Boolean>()
        val mockDevice = mockk<RadarLightDeviceClient>(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true
        every { mockDevice.supportsHardwareThreatFlash() } returns true
        every { mockDevice.setHardwareThreatFlashEnabled(any()) } answers {
            threatFlashCalls.add(firstArg())
            true
        }

        // 1. Registering non-StVZO RearVue 820 syncs initial policy (default AUTO -> inAuto=false)
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)
        assertTrue(RadarLightController.supportsHardwareThreatFlash.value)
        assertEquals(listOf(false), threatFlashCalls)

        // 2. OFF -> AUTO -> SOLID with defaults: OFF(false, dedup), AUTO(false, dedup), SOLID(true)
        threatFlashCalls.clear()
        RadarLightController.setManualLightMode(RadarLightMode.OFF)
        RadarLightController.setAutoMode()
        assertTrue("OFF -> AUTO with both defaulting false must deduplicate to 0 writes", threatFlashCalls.isEmpty())
        RadarLightController.setManualLightMode(RadarLightMode.SOLID)
        assertEquals("Transitioning to fixed SOLID must enable hardware threat flash (true)", listOf(true), threatFlashCalls)

        // 3. Toggling inOff=true immediately syncs 1 when in OFF while AUTO sends 0 and SOLID sends 1
        threatFlashCalls.clear()
        RadarLightController.setManualLightMode(RadarLightMode.OFF)
        assertEquals(listOf(false), threatFlashCalls)
        threatFlashCalls.clear()
        RadarLightController.setHardwareThreatFlashPolicy(inOff = true, inAuto = false, inFixed = true)
        assertEquals("Enabling inOff while in OFF must immediately dispatch true", listOf(true), threatFlashCalls)
        threatFlashCalls.clear()
        RadarLightController.setAutoMode()
        assertEquals("Switching to AUTO (inAuto=false) must dispatch false", listOf(false), threatFlashCalls)
        threatFlashCalls.clear()
        RadarLightController.setManualLightMode(RadarLightMode.PELOTON)
        assertEquals("Switching to fixed PELOTON (inFixed=true) must dispatch true", listOf(true), threatFlashCalls)

        // 4. Stale-policy echo suppression prevents spurious 0x04 writes during concurrent DataStore save
        threatFlashCalls.clear()
        val desiredPolicy = RadarHardwareThreatFlashPolicy(inOff = false, inAuto = true, inFixed = false)
        val (selGen, polGen) = RadarLightAtomicSaveLatch.begin(isAuto = true, policy = desiredPolicy)
        RadarLightController.setHardwareThreatFlashPolicy(desiredPolicy.inOff, desiredPolicy.inAuto, desiredPolicy.inFixed)
        RadarLightController.setAutoMode(persist = false)
        threatFlashCalls.clear()
        // Simulate stale pre-edit DataStore config echoing inAuto=false, inFixed=true
        RadarLightController.onPreferencesUpdated(
            com.atrainingtracker.trainingtracker.settings.TuningConfig(
                radarLightControlMode = com.atrainingtracker.trainingtracker.settings.RadarLightControlMode.SMART_AUTOMATION,
                radarHardwareThreatFlashInOff = true,
                radarHardwareThreatFlashInAuto = false,
                radarHardwareThreatFlashInFixed = true
            )
        )
        assertTrue("Stale DataStore policy echo must be suppressed with 0 spurious 0x04 writes", threatFlashCalls.isEmpty())
        assertTrue(RadarLightController.effectiveHardwareThreatFlash)
        RadarLightAtomicSaveLatch.finish(selGen, polGen)

        // 5. Same-instance reconnect unconditionally resets dedup state and re-syncs 0x04
        threatFlashCalls.clear()
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)
        assertEquals("Same-instance reconnect must reset dedup and re-sync threat flash", listOf(true), threatFlashCalls)

        // 6. Async 0x04 GATT write failure clears retry latch for active device so same-polarity retry succeeds
        RadarLightController.setHardwareThreatFlashPolicy(inOff = false, inAuto = false, inFixed = true)
        RadarLightController.setAutoMode()
        threatFlashCalls.clear()
        val otherDevice = mockk<RadarLightDeviceClient>(relaxed = true)
        RadarLightController.onHardwareThreatFlashWriteFailed(otherDevice)
        RadarLightController.setManualLightMode(RadarLightMode.OFF)
        assertTrue("Unrelated device write failure must NOT clear active device retry latch", threatFlashCalls.isEmpty())
        RadarLightController.onHardwareThreatFlashWriteFailed(mockDevice)
        RadarLightController.setAutoMode()
        assertEquals("Async 0x04 write failure must allow same-polarity retry dispatch", listOf(false), threatFlashCalls)
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-CON-078.3")
    fun testOnWorkoutPaused_flushesPendingDebouncedOffAndAutoWhilePreservingEscalation_tstCon078_3() {
        RadarLightController.reset()
        val dispatchedModes = mutableListOf<RadarLightMode>()
        val threatFlashCalls = mutableListOf<Boolean>()
        val mockDevice = mockk<RadarLightDeviceClient>(relaxed = true)
        every { mockDevice.supportsHardwareThreatFlash() } returns true
        every { mockDevice.setLightMode(any()) } answers { dispatchedModes.add(firstArg()); true }
        every { mockDevice.setHardwareThreatFlashEnabled(any()) } answers { threatFlashCalls.add(firstArg()); true }
        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.applicationContext } returns mockContext

        // 1. cycleNextMode() stepping to OFF + onWorkoutPaused() before 400ms debounce flushes OFF & threatFlash=false (even over active brake hold)
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)
        RadarLightController.onWorkoutStarted(mockContext, isCycling = true)
        RadarLightController.setManualLightMode(RadarLightMode.DAY_FLASH)
        RadarLightController.triggerBrakeLight(active = true, brakeMode = RadarLightMode.DAY_FLASH, nowMs = 1000L)
        dispatchedModes.clear()
        threatFlashCalls.clear()

        val stepOff = RadarLightController.cycleNextMode()
        assertEquals(RadarLightMode.OFF, stepOff.mode)
        assertTrue("Debounced OFF must not dispatch before pause/flush", dispatchedModes.isEmpty())

        RadarLightController.onWorkoutPaused()
        assertEquals("onWorkoutPaused must flush pending debounced OFF (taking precedence over preBrakeMode)", listOf(RadarLightMode.OFF), dispatchedModes)
        assertEquals("Flushed OFF must disable hardware threat flash (0x04=0)", listOf(false), threatFlashCalls)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)

        // 2. cycleNextMode() stepping to AUTO + onWorkoutPaused() flushes AUTO & keeps SmartRadarLightEngine threat escalation live during auto-pause
        RadarLightController.onWorkoutResumed(mockContext, isCycling = true)
        RadarLightController.setManualLightMode(RadarLightMode.OFF)
        dispatchedModes.clear()
        val stepAuto = RadarLightController.cycleNextMode()
        assertTrue("Next step from OFF must be AUTO", stepAuto.isAuto)
        RadarLightController.onWorkoutPaused()
        assertTrue("Flushed AUTO must enable SmartRadarLightEngine automation", SmartRadarLightEngine.isAutomationEnabled)
        assertFalse("Flushed AUTO must clear manual override", SmartRadarLightEngine.isManualOverridden)
        assertTrue("Auto-pause must mark engine paused (stopping lux/prox listeners)", SmartRadarLightEngine.isWorkoutPaused)
        assertFalse("Ambient light/prox listeners must be stopped while paused", SmartRadarLightEngine.isListening)

        // Vehicle approaching during auto-pause MUST still escalate (REQ-CON-031.4.4)
        dispatchedModes.clear()
        val futureNowMs = System.currentTimeMillis() + 10_000L
        SmartRadarLightEngine.onThreatStateChanged(
            RadarThreatState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(RadarTarget(1, 50f, 15f, ThreatLevel.APPROACHING)),
                lastUpdateRealtimeMs = futureNowMs,
                source = RadarSource.BLE
            ),
            nowMs = futureNowMs
        )
        assertTrue(
            "Approaching vehicle during auto-pause must escalate light mode (dispatched=$dispatchedModes)",
            dispatchedModes.any { it != RadarLightMode.OFF }
        )
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-CON-078.2")
    fun testManualOffPersistsAcrossParkedUnsolicitedSolidWithoutRearmingThreatFlash_tstCon078_2() {
        RadarLightController.reset()
        val dispatchedModes = mutableListOf<RadarLightMode>()
        val threatFlashCalls = mutableListOf<Boolean>()
        val mockDevice = mockk<RadarLightDeviceClient>(relaxed = true)
        every { mockDevice.supportsHardwareThreatFlash() } returns true
        every { mockDevice.setLightMode(any()) } answers { dispatchedModes.add(firstArg()); true }
        every { mockDevice.setHardwareThreatFlashEnabled(any()) } answers { threatFlashCalls.add(firstArg()); true }

        // 1. Bakery scenario: user cycles to manual OFF while auto-paused (inOff=false, inFixed=true)
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false, hasHardwareBrakeSensor = true)
        RadarLightController.onWorkoutStarted(context = null, isCycling = true)
        RadarLightController.setManualLightMode(RadarLightMode.DAY_FLASH, persist = false)
        dispatchedModes.clear()
        threatFlashCalls.clear()

        val stepOff = RadarLightController.cycleNextMode()
        assertEquals(RadarLightMode.OFF, stepOff.mode)
        assertFalse(stepOff.isAuto)
        RadarLightController.onWorkoutPaused()

        assertTrue(RadarLightController.isManualOffOverrideActive)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)
        assertFalse(RadarLightController.effectiveHardwareThreatFlash)
        assertEquals(listOf(false), threatFlashCalls)
        threatFlashCalls.clear()

        // Unsolicited SOLID notification arrives while parked -> MUST be suppressed, keeping OFF & threatFlash=false (0 re-arm writes)
        assertFalse(RadarLightController.updateHardwareLightMode(RadarLightMode.SOLID))
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)
        assertEquals(RadarLightMode.OFF, RadarStateRepository.lightState.value.lightMode)
        assertFalse(RadarLightController.effectiveHardwareThreatFlash)
        assertTrue("Suppressed unsolicited SOLID must dispatch 0 hardware threat-flash writes", threatFlashCalls.isEmpty())
        verify(atLeast = 1) {
            android.util.Log.i("RadarLightController", match<String> { it.contains("Ignoring unsolicited hardware light mode SOLID") })
        }

        // 2. Mid-ride BLE disconnect + reconnect preserves manual OFF override & continues blocking unsolicited SOLID
        RadarLightController.unregisterRadarDevice(mockDevice)
        assertTrue("unregisterRadarDevice must preserve manual OFF override intent", RadarLightController.isManualOffOverrideActive)
        threatFlashCalls.clear()
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false, hasHardwareBrakeSensor = true)
        assertEquals(listOf(false), threatFlashCalls)
        threatFlashCalls.clear()
        assertFalse(RadarLightController.updateHardwareLightMode(RadarLightMode.SOLID))
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)
        assertTrue(threatFlashCalls.isEmpty())

        // Rider's first tap after bakery stop MUST step OFF -> AUTO (NOT SOLID -> NIGHT_FLASH)
        val firstTap = RadarLightController.cycleNextMode()
        assertTrue("First tap after parked OFF must enter AUTO", firstTap.isAuto)
        assertFalse("Stepping to AUTO must clear manual OFF override", RadarLightController.isManualOffOverrideActive)

        // 3. Cold-start / persisted FIXED_WORKOUT_MODE + OFF via onPreferencesUpdated arms manual OFF guard
        RadarLightController.setManualLightMode(RadarLightMode.OFF, persist = false)
        RadarLightController.onWorkoutStopped()
        assertFalse("onWorkoutStopped must clear manual OFF override", RadarLightController.isManualOffOverrideActive)
        RadarLightController.onPreferencesUpdated(
            com.atrainingtracker.trainingtracker.settings.TuningConfig(
                radarLightControlMode = com.atrainingtracker.trainingtracker.settings.RadarLightControlMode.FIXED_WORKOUT_MODE,
                radarLightDefaultMode = RadarLightMode.OFF,
                radarHardwareThreatFlashInOff = false,
                radarHardwareThreatFlashInFixed = true
            )
        )
        assertTrue("Persisted FIXED_WORKOUT_MODE + OFF must arm manual OFF override", RadarLightController.isManualOffOverrideActive)
        assertFalse(RadarLightController.updateHardwareLightMode(RadarLightMode.SOLID))
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)

        // 4. RadarLightControlMode.MANUAL MUST clear manual OFF override so physical device button presses work + log Log.i
        RadarLightController.onPreferencesUpdated(
            com.atrainingtracker.trainingtracker.settings.TuningConfig(
                radarLightControlMode = com.atrainingtracker.trainingtracker.settings.RadarLightControlMode.MANUAL,
                radarLightDefaultMode = RadarLightMode.OFF
            )
        )
        assertFalse("MANUAL control mode must NOT block physical button presses", RadarLightController.isManualOffOverrideActive)
        assertTrue(RadarLightController.updateHardwareLightMode(RadarLightMode.SOLID))
        assertEquals(RadarLightMode.SOLID, RadarLightController.currentMode.value)
        verify(atLeast = 1) {
            android.util.Log.i("RadarLightController", match<String> { it.contains("Hardware light mode updated: OFF -> SOLID") })
        }

        // 5. Transient software brake-light preemption on non-RearVue radar preserves manual OFF override
        // when peripheral client calls updateHardwareLightMode(mode, false) & unsolicited frames arrive during hold
        val legacyDevice = mockk<RadarLightDeviceClient>(relaxed = true)
        every { legacyDevice.setLightMode(any()) } answers {
            RadarLightController.updateHardwareLightMode(firstArg(), false)
            true
        }
        RadarLightController.registerRadarDevice(
            legacyDevice,
            lightSupported = true,
            isStvzo = false,
            hasHardwareBrakeSensor = false
        )
        RadarLightController.setManualLightMode(RadarLightMode.OFF, persist = false)
        assertTrue(RadarLightController.isManualOffOverrideActive)
        assertTrue(
            RadarLightController.triggerBrakeLight(active = true, brakeMode = RadarLightMode.DAY_FLASH, nowMs = 1_000L)
        )
        assertTrue(
            "Client brake callback during isBrakeActive must NOT clear manual OFF override",
            RadarLightController.isManualOffOverrideActive
        )
        RadarLightController.updateHardwareLightMode(RadarLightMode.SOLID, true)
        assertTrue(
            "Unsolicited frame during brake hold must NOT clear manual OFF override",
            RadarLightController.isManualOffOverrideActive
        )
        assertTrue(RadarLightController.checkAndRestorePreBrakeMode(nowMs = 4_000L))
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)
        assertTrue(RadarLightController.isManualOffOverrideActive)
        assertFalse(
            "Post-brake unsolicited SOLID must still be suppressed",
            RadarLightController.updateHardwareLightMode(RadarLightMode.SOLID)
        )
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)
    }
}
