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

package com.atrainingtracker.trainingtracker.tracker

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorManager
import android.util.Log
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BANALService.BANALServiceComm
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.DeviceManager
import com.atrainingtracker.banalservice.devices.bluetooth_le.BTLERadarDevice
import com.atrainingtracker.banalservice.devices.radar.RadarLightController
import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.banalservice.devices.radar.RadarStateRepository
import com.atrainingtracker.banalservice.devices.radar.SmartBrakeLightDetector
import com.atrainingtracker.banalservice.devices.radar.SmartRadarLightEngine
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.settings.RadarLightControlMode
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.tracker.autopause.AutoPauseConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit tests verifying bind-race-safe cycling resolution and post-discovery/mid-ride radar light
 * synchronization in [TrackerService] (`ATT-9814`, `REQ-CON-065.1`, `REQ-CON-065.2`, `TST-CON-065.2`).
 */
// Linked test specs: TST-CON-065
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TrackerServiceRadarCyclingTest {

    private class TestableTrackerService : TrackerService() {
        var fakeSensorManager: SensorManager? = null
        override fun hasBackgroundLocationPermission(): Boolean = true
        override fun hasLocationPermission(): Boolean = true
        override fun createNewWorkout(): Long = 42L
        override fun showTrackingInterruptedNotification() {}
        override fun performStopSelf() {}
        override fun performStartForeground(id: Int, notification: Notification?, foregroundServiceType: Int) {}
        override fun bindService(service: Intent, conn: android.content.ServiceConnection, flags: Int): Boolean = true
        override fun unbindService(conn: android.content.ServiceConnection) {}
        override fun getApplicationContext(): Context = this
        override fun getSystemService(name: String): Any? =
            if (name == Context.SENSOR_SERVICE && fakeSensorManager != null) fakeSensorManager else super.getSystemService(name)
    }

    private lateinit var service: TestableTrackerService
    private lateinit var mockDevice: BTLERadarDevice
    private lateinit var mockSensorManager: SensorManager

    @Before
    fun setUp() {
        RadarLightController.reset()
        RadarStateRepository.reset()
        SmartRadarLightEngine.reset()
        SmartBrakeLightDetector.isEnabled = true

        BANALService.setServiceInstanceForTesting(null)
        BANALService.setServiceContextForTesting(null)
        setStaticDeviceManager(null)

        mockSensorManager = mockk(relaxed = true)
        val mockLightSensor = mockk<Sensor>(relaxed = true)
        val mockLinAcc = mockk<Sensor>(relaxed = true)
        val mockGravity = mockk<Sensor>(relaxed = true)
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_LIGHT) } returns mockLightSensor
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) } returns mockLinAcc
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY) } returns mockGravity
        every { mockSensorManager.registerListener(any(), any<Sensor>(), any()) } returns true
        every { mockSensorManager.registerListener(any(), any<Sensor>(), any(), any<android.os.Handler>()) } returns true

        mockDevice = mockk(relaxed = true)
        every { mockDevice.setLightMode(any()) } returns true

        service = Robolectric.buildService(TestableTrackerService::class.java).get()
        service.fakeSensorManager = mockSensorManager

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false
        every { TrainingApplication.isManualPauseLocked() } returns false
        every { TrainingApplication.getTrackingMode() } returns com.atrainingtracker.trainingtracker.TrackingMode.TRACKING

        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.getAutoPauseConfig(any()) } returns AutoPauseConfig()

        mockkObject(com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.Companion)
        every { com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.hasInitializedInstance() } returns false

        val mockSportRepo = mockk<SportTypesRepository>(relaxed = true)
        every { mockSportRepo.getBSportType(any()) } returns BSportType.UNKNOWN
        every { mockSportRepo.isIndoorSportType(any()) } returns false
        setField(service, "mSportTypesRepository", mockSportRepo)

        val mockDeviceRepo = mockk<DeviceDataRepository>(relaxed = true)
        setField(service, "mDeviceDataRepository", mockDeviceRepo)

        val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        setField(service, "mWorkoutRepository", mockWorkoutRepo)
    }

    @After
    fun tearDown() {
        BANALService.setServiceInstanceForTesting(null)
        BANALService.setServiceContextForTesting(null)
        setStaticDeviceManager(null)
        RadarLightController.reset()
        RadarStateRepository.reset()
        SmartRadarLightEngine.reset()
        unmockkAll()
    }

    @Test
    fun onStartCommand_withNullBinderAndLiveBanalBike_activatesSmartRadarLightEngine_tstCon065_2() {
        val mockBanal = mockk<BANALService>(relaxed = true)
        every { mockBanal.bSportType } returns BSportType.BIKE
        every { mockBanal.authoritativeBSportType } returns BSportType.BIKE
        every { mockBanal.isUserSportLocked } returns false
        BANALService.setServiceInstanceForTesting(mockBanal)

        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)
        RadarLightController.onPreferencesUpdated(
            TuningConfig(radarLightControlMode = RadarLightControlMode.SMART_AUTOMATION)
        )

        // mBanalService is null (simulating async bindService() not yet connected)
        setField(service, "mBanalService", null)
        val startIntent = Intent().putExtra(TrackerService.START_TYPE, TrackerService.StartType.START_NORMAL.name)
        service.onStartCommand(startIntent, 0, 1)

        assertTrue("SmartRadarLightEngine must start on START_NORMAL even while mBanalService == null", SmartRadarLightEngine.isWorkoutActive)
        assertTrue("SmartBrakeLightDetector must start listening when BANALService active sport is BIKE", SmartBrakeLightDetector.isListening)
    }

    @Test
    fun onServiceConnected_andOnSearchingFinished_promoteInitiallyUnknownSessionToCycling_tstCon065_2() {
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)
        RadarLightController.onPreferencesUpdated(
            TuningConfig(
                radarLightControlMode = RadarLightControlMode.FIXED_WORKOUT_MODE,
                radarLightDefaultMode = RadarLightMode.DAY_FLASH
            )
        )

        // Workout starts as non-cycling (no bike sport yet)
        RadarLightController.onWorkoutStarted(service, isCycling = false)
        assertFalse(SmartBrakeLightDetector.isListening)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)

        // Now BANALService binder connects reporting BSportType.BIKE
        val mockComm = mockk<BANALServiceComm>(relaxed = true)
        every { mockComm.bSportType } returns BSportType.BIKE
        every { mockComm.userSelectedBSportType } returns null
        every { mockComm.databaseIdsOfActiveRemoteDevices } returns listOf(77L)
        every { mockComm.gcDataString } returns ""

        service.banalConnectionForTesting.onServiceConnected(ComponentName("pkg", "cls"), mockComm)

        assertTrue("onServiceConnected must promote open session to cycling", SmartBrakeLightDetector.isListening)
        assertEquals(RadarLightMode.DAY_FLASH, RadarLightController.currentMode.value)
        verify(exactly = 1) { mockDevice.setLightMode(RadarLightMode.DAY_FLASH) }

        // Demote via onSearchingFinished when sport switches to RUN
        every { mockComm.bSportType } returns BSportType.RUN
        service.onSearchingFinished()
        assertFalse("onSearchingFinished with RUN must stop brake listening", SmartBrakeLightDetector.isListening)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)
    }

    @Test
    fun updateActiveSessionDevices_afterSearchingFinished_syncsMidRideRadarWhileRespectingPause_tstCon065_2() {
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)
        RadarLightController.onPreferencesUpdated(
            TuningConfig(radarLightControlMode = RadarLightControlMode.SMART_AUTOMATION)
        )
        RadarLightController.onWorkoutStarted(service, isCycling = false)
        setField(service, "mWorkoutID", 42L)
        setField(service, "mSearching", false) // Post-mSearching == false window!

        val mockComm = mockk<BANALServiceComm>(relaxed = true)
        every { mockComm.bSportType } returns BSportType.BIKE
        every { mockComm.userSelectedBSportType } returns null
        every { mockComm.databaseIdsOfActiveRemoteDevices } returns listOf(501L)
        every { mockComm.getBestSensorData(any()) } returns null
        setField(service, "mBanalService", mockComm)

        // 1. While PAUSED, newly connected BLE radar ID detected on 1-Hz tick updates session without starting sensors
        every { TrainingApplication.isPaused() } returns true
        RadarLightController.onWorkoutPaused()
        service.sampleAndWriteToDb(mockComm)
        assertFalse("Paused 1-Hz tick must NOT register ambient/IMU sensors", SmartBrakeLightDetector.isListening)
        assertFalse("Paused 1-Hz tick must NOT register SmartRadarLightEngine listeners", SmartRadarLightEngine.isListening)

        // Resuming now activates cycling because paused sync updated isCyclingSession = true
        every { TrainingApplication.isPaused() } returns false
        RadarLightController.onWorkoutResumed(service)
        assertTrue("Resume after paused radar discovery must start SmartBrakeLightDetector", SmartBrakeLightDetector.isListening)
        assertTrue("Resume after paused radar discovery must start SmartRadarLightEngine", SmartRadarLightEngine.isWorkoutActive)
    }

    @Test
    fun multisportTransitionReceiver_demotesBikeToRunAndRepromotesRunToBike_andRespectsConflict_tstCon065_2() {
        RadarLightController.registerRadarDevice(mockDevice, lightSupported = true, isStvzo = false)
        RadarLightController.onPreferencesUpdated(
            TuningConfig(
                radarLightControlMode = RadarLightControlMode.FIXED_WORKOUT_MODE,
                radarLightDefaultMode = RadarLightMode.SOLID
            )
        )
        RadarLightController.onWorkoutStarted(service, isCycling = true)
        assertTrue(SmartBrakeLightDetector.isListening)
        assertEquals(RadarLightMode.SOLID, RadarLightController.currentMode.value)

        val mockComm = mockk<BANALServiceComm>(relaxed = true)
        every { mockComm.userSelectedBSportType } returns null
        setField(service, "mBanalService", mockComm)

        // BIKE -> RUN multisport transition demotes radar light cleanly
        every { mockComm.bSportType } returns BSportType.RUN
        service.mMultisportTransitionReceiver.onReceive(service, Intent(BANALService.MULTISPORT_TRANSITION_INTENT))
        assertFalse(SmartBrakeLightDetector.isListening)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)

        // RUN_SPEED + BIKE_RADAR CONFLICT (getBSportType() == UNKNOWN, authoritative == CONFLICT) stays non-cycling
        val dmConflict = mockk<DeviceManager>(relaxed = true)
        every { dmConflict.sportType } returns BSportType.CONFLICT
        setStaticDeviceManager(dmConflict)
        every { mockComm.bSportType } returns BSportType.UNKNOWN
        service.mMultisportTransitionReceiver.onReceive(service, Intent(BANALService.MULTISPORT_TRANSITION_INTENT))
        assertFalse("CONFLICT must stay non-cycling", SmartBrakeLightDetector.isListening)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)

        // RUN -> BIKE multisport transition re-promotes cycling light cleanly
        setStaticDeviceManager(null)
        every { mockComm.bSportType } returns BSportType.BIKE
        service.mMultisportTransitionReceiver.onReceive(service, Intent(BANALService.MULTISPORT_TRANSITION_INTENT))
        assertTrue("RUN -> BIKE brick transition must re-activate cycling lighting", SmartBrakeLightDetector.isListening)
        assertEquals(RadarLightMode.SOLID, RadarLightController.currentMode.value)
    }

    private fun setField(target: Any, fieldName: String, value: Any?) {
        var cls: Class<*>? = target.javaClass
        while (cls != null) {
            try {
                val f = cls.getDeclaredField(fieldName)
                f.isAccessible = true
                f.set(target, value)
                return
            } catch (_: NoSuchFieldException) {
                cls = cls.superclass
            }
        }
        throw NoSuchFieldException(fieldName)
    }

    private fun setStaticDeviceManager(dm: DeviceManager?) {
        val field = BANALService::class.java.getDeclaredField("cDeviceManager")
        field.isAccessible = true
        field.set(null, dm)
    }
}
