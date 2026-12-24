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

@file:Suppress("MaxLineLength", "WildcardImport", "EmptyFunctionBlock")

package com.atrainingtracker.trainingtracker.tracker

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.os.Looper
import android.util.Log
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BANALService.BANALServiceComm
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarH10OfflineController
import com.atrainingtracker.banalservice.sensor.SensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager
import com.atrainingtracker.trainingtracker.database.hrv.HrvPostWorkoutRecomputer
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrRepository
import com.atrainingtracker.trainingtracker.exporter.ExportManager
import com.atrainingtracker.trainingtracker.exporter.db.ExportStatusDatabaseManager
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.autopause.AutoPauseConfig
import com.atrainingtracker.trainingtracker.tracker.autopause.AutoPauseManager
import com.atrainingtracker.trainingtracker.tracker.autopause.AutoPauseState
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import io.mockk.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Golden Master Characterisation Test Suite for TrackerService State Machine,
 * 1-Hz Sampling Dispatching, and Export Gating Parity.
 *
 * Traceability:
 * - REQ-ARC-008.1: TrackerService State Machine, Lifecycle & 1-Hz Sampling
 * - TST-ARC-008.1: TrackerService State Machine & 1-Hz Tick Dispatching
 * - ATT-7902: Core Service Characterisation Test Scaffolding
 * - ATT-7918: Export Gating Parity
 * - REQ-TRK-009, REQ-UI-038, TST-REG-007: Live Pause Total Time Sync
 */
// Linked test specs: TST-REG-007
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class TrackerServiceStateMachineCharacterisationTest {

    private class TestableTrackerService : TrackerService() {
        val sentBroadcasts = mutableListOf<Intent>()
        var stoppedSelf = false
        var interruptedNotificationShown = false

        override fun hasBackgroundLocationPermission(): Boolean = true
        override fun hasLocationPermission(): Boolean = true
        override fun createNewWorkout(): Long = TEST_WORKOUT_ID
        override fun bindService(service: Intent, conn: ServiceConnection, flags: Int): Boolean = true
        override fun registerTransientReceivers() {}
        override fun unregisterTransientReceivers() {}
        override fun unregisterReceiver(receiver: BroadcastReceiver?) {}
        override fun unbindService(conn: ServiceConnection) {}
        override fun performSuperOnDestroy() {}
        override fun showTrackingInterruptedNotification() {
            interruptedNotificationShown = true
        }
        override fun performStopSelf() {
            stoppedSelf = true
        }
        @Suppress("EmptyFunctionBlock")
        override fun performStartForeground(id: Int, notification: Notification?, foregroundServiceType: Int) {
            // No-op stub for characterisation test
        }
        override fun sendBroadcast(intent: Intent?) {
            if (intent != null) {
                sentBroadcasts.add(intent)
            }
        }
    }

    private class DirectExecutorService : AbstractExecutorService() {
        private var isShutDown = false
        override fun shutdown() { isShutDown = true }
        override fun shutdownNow(): List<Runnable> = emptyList()
        override fun isShutdown(): Boolean = isShutDown
        override fun isTerminated(): Boolean = isShutDown
        override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
        override fun execute(command: Runnable) { command.run() }
    }

    private lateinit var context: Context
    private lateinit var service: TestableTrackerService
    private lateinit var mockBanalComm: BANALServiceComm
    private lateinit var mockKnownLocationsDb: KnownLocationsDatabaseManager
    private lateinit var mockWorkoutRepo: WorkoutRepository
    private lateinit var mockSportTypesRepo: SportTypesRepository
    private lateinit var mockDeviceDataRepo: DeviceDataRepository
    private lateinit var mockKnownLocationsRepo: KnownLocationsRepository
    private lateinit var mockWorkoutRrRepo: WorkoutRrRepository
    private lateinit var directExecutor: DirectExecutorService

    companion object {
        private const val TEST_WORKOUT_ID = 555L
        private const val TEST_BASE_FILE_NAME = "2026-11-15_090000"
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        configureTrainingApplicationContext()
        configureStaticMocks()
        configureRepositoriesAndBanalMock()

        service = TestableTrackerService()
        val attachMethod: Method = ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", Context::class.java)
        attachMethod.isAccessible = true
        attachMethod.invoke(service, context)

        injectServiceDependencies()
    }

    private fun configureTrainingApplicationContext() {
        setStaticField(TrainingApplication::class.java, "cAppContext", context)
        setStaticField(TrainingApplication::class.java, "cSharedPreferences", PreferenceManager.getDefaultSharedPreferences(context))
        TrainingApplication.setAutoPaused(false, context)
        TrainingApplication.setManualPauseLock(false, context)
    }

    private fun configureStaticMocks() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0

        mockkStatic(KnownLocationsDatabaseManager::class)
        mockKnownLocationsDb = mockk(relaxed = true)
        every { KnownLocationsDatabaseManager.getInstance(any<Context>()) } returns mockKnownLocationsDb

        mockkStatic(ExportStatusDatabaseManager::class)
        every { ExportStatusDatabaseManager.getInstance(any()) } returns mockk(relaxed = true)

        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.isPostWorkoutErtsSmoothingEnabled(any()) } returns false
        every { SettingsDataStoreJavaHelper.getAutoPauseConfig(any()) } returns AutoPauseConfig()
    }

    private fun configureRepositoriesAndBanalMock() {
        mockWorkoutRepo = mockk(relaxed = true)
        WorkoutRepository.resetForTesting(mockWorkoutRepo)
        BANALServiceRepository.resetForTesting(mockk(relaxed = true))

        mockSportTypesRepo = mockk(relaxed = true)
        every { mockSportTypesRepo.getBSportType(any()) } returns BSportType.BIKE
        mockDeviceDataRepo = mockk(relaxed = true)
        mockKnownLocationsRepo = mockk(relaxed = true)
        mockWorkoutRrRepo = mockk(relaxed = true)

        mockBanalComm = mockk(relaxed = true)
        every { mockBanalComm.getBestSensorData(any<SensorType>()) } returns null
        every { mockBanalComm.allSensorData } returns emptyList()
        every { mockBanalComm.getBSportType() } returns BSportType.BIKE
        every { mockBanalComm.sportTypeId } returns 1L
    }

    private fun injectServiceDependencies() {
        directExecutor = DirectExecutorService()
        setServiceField(service, "mDbExecutor", directExecutor)
        setServiceField(service, "mRrFlushExecutor", directExecutor)
        setServiceField(service, "mScheduler", mockk<ScheduledExecutorService>(relaxed = true))
        setServiceField(service, "mBanalService", mockBanalComm)
        setServiceField(service, "mSportTypesRepository", mockSportTypesRepo)
        setServiceField(service, "mDeviceDataRepository", mockDeviceDataRepo)
        setServiceField(service, "mKnownLocationsRepository", mockKnownLocationsRepo)
        setServiceField(service, "mWorkoutRrRepository", mockWorkoutRrRepo)
        setServiceField(service, "mWorkoutID", TEST_WORKOUT_ID)
        setServiceField(service, "mBaseFileName", TEST_BASE_FILE_NAME)
        setServiceField(service, "mTableInitializationFuture", CompletableFuture.completedFuture(null))
    }

    private fun setServiceField(target: TrackerService, fieldName: String, value: Any?) {
        val field: Field = TrackerService::class.java.getDeclaredField(fieldName)
        field.isAccessible = true
        field.set(target, value)
    }

    private fun setStaticField(clazz: Class<*>, fieldName: String, value: Any?) {
        val field: Field = clazz.getDeclaredField(fieldName)
        field.isAccessible = true
        field.set(null, value)
    }

    @After
    fun tearDown() {
        WorkoutPostProcessingCoordinator.resetForTesting()
        BANALServiceRepository.resetForTesting(null)
        WorkoutRepository.resetForTesting(null)
        TrainingApplication.setAutoPaused(false, context)
        TrainingApplication.setManualPauseLock(false, context)
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)

        val appContextField = TrainingApplication::class.java.getDeclaredField("cAppContext")
        appContextField.isAccessible = true
        appContextField.set(null, null)

        val prefField = TrainingApplication::class.java.getDeclaredField("cSharedPreferences")
        prefField.isAccessible = true
        prefField.set(null, null)

        unmockkAll()
    }

    /**
     * Characterisation Test 1: TrackingMode Central Transitions
     * Validates that TrackingMode cycles cleanly across READY, TRACKING, and PAUSED.
     */
    @Test
    fun testTrackingModeTransitions_assertContract() {
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        assertEquals(TrackingMode.READY, TrainingApplication.getTrackingMode())
        assertFalse(TrainingApplication.isTracking())
        assertTrue(TrainingApplication.isPaused()) // Invariant: isPaused() is true when not TRACKING

        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        assertEquals(TrackingMode.TRACKING, TrainingApplication.getTrackingMode())
        assertTrue(TrainingApplication.isTracking())
        assertFalse(TrainingApplication.isPaused())

        TrainingApplication.setTrackingModeForTesting(TrackingMode.PAUSED)
        assertEquals(TrackingMode.PAUSED, TrainingApplication.getTrackingMode())
        assertTrue(TrainingApplication.isTracking()) // isTracking() returns true if not READY
        assertTrue(TrainingApplication.isPaused())

        TrainingApplication.resetTrackingStateOnAbort()
        assertEquals(TrackingMode.READY, TrainingApplication.getTrackingMode())
        assertFalse(TrainingApplication.isTracking())
        assertTrue(TrainingApplication.isPaused())
    }

    /**
     * Characterisation Test 2: 1-Hz Tick Runnable Gating When Stopping
     * Asserts that when mIsStopping is true, the 1-Hz tracker runnable immediately exits.
     */
    @Test
    fun test1HzTrackerRunnable_whenStopping_exitsWithoutSampling() {
        val isStoppingField: Field = TrackerService::class.java.getDeclaredField("mIsStopping")
        isStoppingField.isAccessible = true
        isStoppingField.set(service, true)

        val trackerField: Field = TrackerService::class.java.getDeclaredField("tracker")
        trackerField.isAccessible = true
        val trackerRunnable = trackerField.get(service) as Runnable

        trackerRunnable.run()

        verify(exactly = 0) { mockBanalComm.getBestSensorData(any<SensorType>()) }
    }

    /**
     * Characterisation Test 3: 1-Hz Sampling in Active Tracking Mode
     * Asserts that in TRACKING mode, sampleAndWriteToDb queries TIME_TOTAL, GPS coordinates,
     * and updates active tracking metrics.
     */
    @Test
    fun testSampleAndWriteToDb_activeTracking_queriesSensorsAndPersists() {
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)

        val totalTimeData = SensorData<Int>(SensorType.TIME_TOTAL, 120, "02:00", "clock")
        val latData = SensorData<Number>(SensorType.LATITUDE, 48.137, "48.137", "gps")
        val lonData = SensorData<Number>(SensorType.LONGITUDE, 11.576, "11.576", "gps")

        every { mockBanalComm.getBestSensorData(SensorType.TIME_TOTAL) } returns totalTimeData
        every { mockBanalComm.getBestSensorData(SensorType.LATITUDE) } returns latData
        every { mockBanalComm.getBestSensorData(SensorType.LONGITUDE) } returns lonData

        val method: Method = TrackerService::class.java.getDeclaredMethod("sampleAndWriteToDb")
        method.isAccessible = true
        method.invoke(service)

        val timeTotalField: Field = TrackerService::class.java.getDeclaredField("mTimeTotal_s")
        timeTotalField.isAccessible = true
        val timeTotal = timeTotalField.get(service) as Int
        assertEquals(120, timeTotal)
    }

    /**
     * Characterisation Test 4 (REQ-TRK-009, REQ-STB-020.1, TST-STB-020.1): 1-Hz Sampling in Paused Mode
     * Asserts that when paused, steady-state sampleAndWriteToDb captures TIME_TOTAL and updates
     * total time in repository without logging active samples, cloning _allWorkouts, or broadcasting
     * steady-state 1-Hz WORKOUT_UPDATED_INTENT.
     */
    @Test
    fun testSampleAndWriteToDb_paused_updatesTotalTimeAndSuppressesSteadyStateBroadcast_TST_STB_020_1() {
        TrainingApplication.setTrackingModeForTesting(TrackingMode.PAUSED)

        val totalTimeData = SensorData<Int>(SensorType.TIME_TOTAL, 300, "05:00", "clock")
        every { mockBanalComm.getBestSensorData(SensorType.TIME_TOTAL) } returns totalTimeData

        val receivedLocalBroadcasts = mutableListOf<Intent>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent != null) {
                    receivedLocalBroadcasts.add(intent)
                }
            }
        }
        val localBroadcastManager = LocalBroadcastManager.getInstance(context)
        localBroadcastManager.registerReceiver(receiver, IntentFilter(TrackerService.WORKOUT_UPDATED_INTENT))

        try {
            val method: Method = TrackerService::class.java.getDeclaredMethod("sampleAndWriteToDb")
            method.isAccessible = true
            repeat(5) {
                method.invoke(service)
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            verify(timeout = 1000, atLeast = 5) {
                mockWorkoutRepo.updateWorkoutTotalTime(TEST_WORKOUT_ID, 300)
            }
            verify(exactly = 0) {
                mockWorkoutRepo.recordLiveSample(any(), any(), any(), any(), any(), any(), any(), any())
                mockWorkoutRepo.updateExtremaValueInMemory(any(), any(), any(), any(), any())
            }
            assertEquals(
                "Steady-state paused ticks must emit 0 WORKOUT_UPDATED_INTENT broadcasts",
                0,
                receivedLocalBroadcasts.size
            )
        } finally {
            localBroadcastManager.unregisterReceiver(receiver)
        }
    }

    /**
     * TST-STB-020.1 / REQ-STB-020.1 & REQ-STB-020.2:
     * Verifies discrete lifecycle edges emit single WORKOUT_UPDATED_INTENT broadcasts while steady-state
     * active & paused 1-Hz ticks emit 0 broadcasts and 0 updateExtremaValueInMemory calls.
     */
    @Test
    fun testTrackerService_discreteLifecycleEdges_andZero1HzChurn_TST_STB_020_1() {
        setServiceField(service, "mLiveSession", LiveWorkoutSession(TEST_WORKOUT_ID, TrackerService.IMPORTANT_SENSOR_TYPES))

        val receivedLocalBroadcasts = mutableListOf<Intent>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent != null) {
                    receivedLocalBroadcasts.add(intent)
                }
            }
        }
        val localBroadcastManager = LocalBroadcastManager.getInstance(context)
        localBroadcastManager.registerReceiver(receiver, IntentFilter(TrackerService.WORKOUT_UPDATED_INTENT))

        try {
            // 1. Session init / resume emits exactly 1 edge broadcast.
            TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
            service.notifyTrackingStarted(TEST_WORKOUT_ID)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, receivedLocalBroadcasts.size)

            // 2. 60 active 1-Hz ticks with changing HR/SPEED extrema emit 0 broadcasts & 0 in-memory clones.
            val sampleMethod = TrackerService::class.java.getDeclaredMethod("sampleAndWriteToDb")
            sampleMethod.isAccessible = true
            for (sec in 1..60) {
                every { mockBanalComm.getBestSensorData(SensorType.TIME_TOTAL) } returns
                    SensorData(SensorType.TIME_TOTAL, sec, "$sec", "clock")
                every { mockBanalComm.getBestSensorData(SensorType.HR) } returns
                    SensorData<Number>(SensorType.HR, 130 + (sec % 40), "hr", "hr")
                every { mockBanalComm.getBestSensorData(SensorType.SPEED_mps) } returns
                    SensorData<Number>(SensorType.SPEED_mps, 6.0 + (sec % 5), "spd", "gps")
                sampleMethod.invoke(service)
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, receivedLocalBroadcasts.size)
            verify(exactly = 0) {
                mockWorkoutRepo.updateExtremaValueInMemory(any(), any(), any(), any(), any())
            }
            verify(exactly = 60) {
                mockWorkoutRepo.recordLiveSample(any(), eq(TEST_WORKOUT_ID), any(), any(), any(), any(), any(), any())
            }

            // 3. TRACKING -> PAUSED edge emits 1 broadcast, followed by 0 across 10 steady paused ticks.
            TrainingApplication.setTrackingModeForTesting(TrackingMode.PAUSED)
            sampleMethod.invoke(service)
            repeat(10) { sampleMethod.invoke(service) }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(2, receivedLocalBroadcasts.size)

            // 4. PAUSED -> TRACKING edge emits 1 broadcast, followed by 0 steady active ticks.
            TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
            sampleMethod.invoke(service)
            repeat(5) { sampleMethod.invoke(service) }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(3, receivedLocalBroadcasts.size)

            // 5. Live saveLap outside endWorkout emits 1 broadcast; stop-lap with 5-arg saveLap emits 0.
            service.saveLap(1L, 120, 1000.0, 8.3)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(4, receivedLocalBroadcasts.size)
            setServiceField(service, "mIsStopping", true)
            service.saveLap(TEST_WORKOUT_ID, 2L, 60, 500.0, 8.3)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(4, receivedLocalBroadcasts.size)
            setServiceField(service, "mIsStopping", false)

            // 6. Sport updates (searching finished & user sport change) each emit 1 edge broadcast when active;
            // suppressed when stopping or workoutId <= 0.
            service.onSearchingFinished()
            val sportChangeMethod = TrackerService::class.java.getDeclaredMethod("onUserSelectedSportTypeChanged")
            sportChangeMethod.isAccessible = true
            sportChangeMethod.invoke(service)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(6, receivedLocalBroadcasts.size)

            setServiceField(service, "mIsStopping", true)
            service.onSearchingFinished()
            sportChangeMethod.invoke(service)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(6, receivedLocalBroadcasts.size)

            setServiceField(service, "mIsStopping", false)
            setServiceField(service, "mWorkoutID", 0L)
            service.onSearchingFinished()
            sportChangeMethod.invoke(service)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(6, receivedLocalBroadcasts.size)
        } finally {
            localBroadcastManager.unregisterReceiver(receiver)
        }
    }

    /**
     * TST-STB-020.4 / REQ-STB-020.5:
     * Sustained 3,600-tick (1-hour) 1-Hz sampling NFR stress test proving zero updateExtremaValueInMemory
     * clones and zero steady-state WORKOUT_UPDATED_INTENT broadcasts while LiveWorkoutSession extrema remain intact.
     */
    @Test
    fun testTrackerService_sustained3600Ticks_zeroExtremaClonesAndZeroReloadBroadcasts_TST_STB_020_4() {
        val liveSession = LiveWorkoutSession(TEST_WORKOUT_ID, TrackerService.IMPORTANT_SENSOR_TYPES)
        setServiceField(service, "mLiveSession", liveSession)
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        service.notifyTrackingStarted(TEST_WORKOUT_ID)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val receivedLocalBroadcasts = mutableListOf<Intent>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent != null) {
                    receivedLocalBroadcasts.add(intent)
                }
            }
        }
        val localBroadcastManager = LocalBroadcastManager.getInstance(context)
        localBroadcastManager.registerReceiver(receiver, IntentFilter(TrackerService.WORKOUT_UPDATED_INTENT))

        try {
            val sampleMethod = TrackerService::class.java.getDeclaredMethod("sampleAndWriteToDb")
            sampleMethod.isAccessible = true

            var tick = 0
            every { mockBanalComm.getBestSensorData(SensorType.TIME_TOTAL) } answers {
                SensorData(SensorType.TIME_TOTAL, tick, "$tick", "clock")
            }
            every { mockBanalComm.getBestSensorData(SensorType.HR) } answers {
                SensorData<Number>(SensorType.HR, 120 + (tick % 65), "hr", "hr")
            }
            every { mockBanalComm.getBestSensorData(SensorType.POWER) } answers {
                SensorData<Number>(SensorType.POWER, 180 + (tick % 120), "w", "pwr")
            }
            every { mockBanalComm.getBestSensorData(SensorType.SPEED_mps) } answers {
                SensorData<Number>(SensorType.SPEED_mps, 7.0 + (tick % 6), "m/s", "gps")
            }
            for (sec in 1..3600) {
                tick = sec
                sampleMethod.invoke(service)
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertEquals("3,600 active 1-Hz ticks must dispatch 0 WORKOUT_UPDATED_INTENT broadcasts", 0, receivedLocalBroadcasts.size)
            verify(exactly = 0) {
                mockWorkoutRepo.updateExtremaValueInMemory(any(), any(), any(), any(), any())
            }
            val hrStats = liveSession.sensorStats[SensorType.HR]
            assertNotNull(hrStats)
            assertEquals(120.0, hrStats!!.min, 0.001)
            assertEquals(184.0, hrStats.max, 0.001)
        } finally {
            localBroadcastManager.unregisterReceiver(receiver)
        }
    }

    /**
     * Characterisation Test 5: Auto-Pause State Transitions & Resume Trigger
     * Asserts that when paused in AUTO_PAUSED state, TrackerService.sampleAndWriteToDb evaluates
     * speed telemetry via mAutoPauseManager, transitions back to TRACKING, and broadcasts
     * TrainingApplication.REQUEST_RESUME_FROM_PAUSED.
     */
    @Test
    fun testAutoPauseManager_transitionsAndBroadcastsResume() {
        TrainingApplication.setTrackingModeForTesting(TrackingMode.PAUSED)
        TrainingApplication.setAutoPaused(true, context)
        TrainingApplication.setManualPauseLock(false, context)

        val autoPauseManagerField: Field = TrackerService::class.java.getDeclaredField("mAutoPauseManager")
        autoPauseManagerField.isAccessible = true
        val autoPauseManager = autoPauseManagerField.get(service) as AutoPauseManager

        assertEquals(AutoPauseState.TRACKING, autoPauseManager.currentState)
        autoPauseManager.setState(AutoPauseState.AUTO_PAUSED)
        assertEquals(AutoPauseState.AUTO_PAUSED, autoPauseManager.currentState)

        every { SettingsDataStoreJavaHelper.getAutoPauseConfig(any()) } returns AutoPauseConfig(
            bikeEnabled = true,
            bikeSpeedThreshold = 2, // 2 km/h
            bikeResumeDebounceSec = 1
        )
        every { mockBanalComm.getBestSensorData(SensorType.SPEED_mps) } returns SensorData<Number>(
            SensorType.SPEED_mps,
            5.0,
            "18.0",
            "gps"
        )

        val method: Method = TrackerService::class.java.getDeclaredMethod("sampleAndWriteToDb", BANALServiceComm::class.java)
        method.isAccessible = true
        method.invoke(service, mockBanalComm)

        assertEquals(AutoPauseState.TRACKING, autoPauseManager.currentState)
        assertTrue(
            "TrackerService must broadcast REQUEST_RESUME_FROM_PAUSED when AutoPause triggers resume",
            service.sentBroadcasts.any { it.action == TrainingApplication.REQUEST_RESUME_FROM_PAUSED }
        )
    }

    /**
     * Characterisation Test 6: Decoupled Post-Processing & Export Gating Parity (`ATT-7918`, `ATT-9154`, `REQ-TRK-091.1`)
     * Invokes genuine `TrackerService.endWorkout()` and asserts that:
     * 1. `TRACKING_FINISHED_INTENT` is broadcast immediately after enqueueing `WorkoutPostProcessingCoordinator`
     *    without blocking synchronously on Polar backfill / HRV / ERTS / ExportManager.
     * 2. The captured `PostProcessingRequest` carries `h10Armed = true` and the coordinator executes
     *    Polar H10 backfill -> HRV recompute -> `WorkoutRepository.reloadWorkoutData` -> `ExportManager.workoutFinished`
     *    in strict order asynchronously.
     */
    @Test
    fun testExportGatingParity_endWorkoutOrderEnforcement() = kotlinx.coroutines.test.runTest {
        val callSequence = mutableListOf<String>()
        val testDispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler)

        PolarH10OfflineController.resetForTesting()
        com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarVeritySenseOfflineController.resetForTesting()
        PolarH10OfflineController.setArmedForTesting(true)
        PolarH10OfflineController.setSessionStartTimeMs(1_700_000_000_000L)
        val expectedH10Token = PolarH10OfflineController.getArmedSessionToken()

        WorkoutPostProcessingCoordinator.resetForTesting()
        WorkoutPostProcessingCoordinator.dispatcher = testDispatcher
        WorkoutPostProcessingCoordinator.hostControllerOverride = object : WorkoutPostProcessingCoordinator.HostController {
            override fun startForegroundHost(context: Context): Boolean = true
            override fun stopForegroundHost(context: Context) {}
            override fun onStageStarted(
                context: Context,
                stage: WorkoutPostProcessingNotificationManager.PostProcessingStage,
                currentStep: Int,
                totalSteps: Int
            ) {}
            override fun onBatchCompleted(context: Context, hadWarning: Boolean) {}
        }
        WorkoutPostProcessingCoordinator.stepsOverride = object : WorkoutPostProcessingCoordinator.PostProcessingSteps {
            override suspend fun runPolarH10Backfill(
                context: Context,
                request: WorkoutPostProcessingCoordinator.PostProcessingRequest
            ): Boolean {
                assertEquals(TEST_WORKOUT_ID, request.workoutId)
                assertEquals(TEST_BASE_FILE_NAME, request.baseFileName)
                assertEquals(expectedH10Token, request.h10ArmedToken)
                callSequence.add("POLAR_BACKFILL")
                return true
            }

            override suspend fun runPolarVerityBackfill(
                context: Context,
                request: WorkoutPostProcessingCoordinator.PostProcessingRequest
            ): Boolean = true

            override suspend fun runHrvRecompute(context: Context, workoutId: Long): Boolean {
                assertEquals(TEST_WORKOUT_ID, workoutId)
                callSequence.add("HRV_RECOMPUTE")
                return true
            }

            override suspend fun runErtsRecompute(context: Context, workoutId: Long): Boolean = true

            override suspend fun reloadWorkout(context: Context, workoutId: Long) {
                assertEquals(TEST_WORKOUT_ID, workoutId)
                callSequence.add("WORKOUT_REFRESH")
            }

            override suspend fun markExportWorkoutFinished(context: Context, baseFileName: String) {
                assertEquals(TEST_BASE_FILE_NAME, baseFileName)
                callSequence.add("EXPORT_FINISHED")
            }

            override suspend fun loadFreshWorkoutForExport(
                context: Context,
                workoutId: Long
            ): com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData? = null

            override suspend fun triggerDeferredExport(
                context: Context,
                workoutData: com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
            ) {}
        }

        try {
            // Invoke genuine production TrackerService.endWorkout()
            service.endWorkout()

            // Immediately after endWorkout() returns, FINISHED=1 & TRACKING_FINISHED_INTENT are already dispatched
            // while blocking post-processing has NOT run synchronously!
            verify(exactly = 1) { mockWorkoutRepo.markWorkoutFinishedBlocking(TEST_WORKOUT_ID) }
            assertTrue(
                "endWorkout() must broadcast TRACKING_FINISHED_INTENT immediately",
                service.sentBroadcasts.any {
                    it.action == TrackerService.TRACKING_FINISHED_INTENT &&
                        it.getLongExtra(TrackerService.WORKOUT_ID, -1L) == TEST_WORKOUT_ID
                }
            )
            assertTrue("Blocking post-processing must NOT run synchronously inside endWorkout()", callSequence.isEmpty())

            // Drain async post-processing queue and verify strict stage order
            testScheduler.advanceUntilIdle()
            assertEquals(
                listOf("POLAR_BACKFILL", "HRV_RECOMPUTE", "WORKOUT_REFRESH", "EXPORT_FINISHED"),
                callSequence
            )
        } finally {
            WorkoutPostProcessingCoordinator.resetForTesting()
            PolarH10OfflineController.resetForTesting()
            com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarVeritySenseOfflineController.resetForTesting()
        }
    }

    // TST-FIL-046.1: TrackerService.onSearchingFinished() propagates auto-resolved walking BSportType.RUN to BANALService
    @Test
    fun testOnSearchingFinished_propagatesResolvedWalkingBSportTypeToBanalService_TST_FIL_046_1() {
        every { mockSportTypesRepo.getBSportType(any()) } returns BSportType.RUN

        service.onSearchingFinished()

        verify(atLeast = 1) { mockBanalComm.setResolvedBSportType(BSportType.RUN) }
    }

    @Test
    @Tst("TST-STB-050.1")
    fun testDelayedDbExecutorAutoPauseBroadcast_preventsSplitBrainAndCancelsStalePause() {
        val queuedTasks = java.util.ArrayDeque<Runnable>()
        val manualDbExecutor = object : AbstractExecutorService() {
            override fun shutdown() {}
            override fun shutdownNow(): MutableList<Runnable> = mutableListOf()
            override fun isShutdown(): Boolean = false
            override fun isTerminated(): Boolean = false
            override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
            override fun execute(command: Runnable) { queuedTasks.addLast(command) }
        }
        setServiceField(service, "mDbExecutor", manualDbExecutor)
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        TrainingApplication.setAutoPaused(false, context)
        TrainingApplication.setManualPauseLock(false, context)
        every { SettingsDataStoreJavaHelper.getAutoPauseConfig(any()) } returns AutoPauseConfig(
            bikeEnabled = true,
            bikeSpeedThreshold = 4, // 4 km/h = 1.11 m/s
            bikeDebounceSec = 2,
            bikeResumeDebounceSec = 2
        )
        val sampleMethod = TrackerService::class.java.getDeclaredMethod("sampleAndWriteToDb", BANALServiceComm::class.java)
        sampleMethod.isAccessible = true

        // 1. Two 0.0 m/s ticks enter AUTO_PAUSED and enqueue REQUEST_PAUSE_TRACKING onto blocked mDbExecutor
        every { mockBanalComm.getBestSensorData(SensorType.SPEED_mps) } returns SensorData<Number>(SensorType.SPEED_mps, 0.0, "0.0", "gps")
        sampleMethod.invoke(service, mockBanalComm)
        assertEquals(AutoPauseState.PAUSE_DEBOUNCE_PENDING, service.autoPauseManager.currentState)
        sampleMethod.invoke(service, mockBanalComm)
        assertEquals(AutoPauseState.AUTO_PAUSED, service.autoPauseManager.currentState)
        assertTrue(
            "REQUEST_PAUSE_TRACKING must still be queued on manual mDbExecutor",
            service.sentBroadcasts.none { it.action == TrainingApplication.REQUEST_PAUSE_TRACKING }
        )

        // 2. Tick N+1 arrives with 6.0 m/s while mDbExecutor is still delayed -> enters RESUME_DEBOUNCE_PENDING (isAutoPaused == true), must NOT reset to TRACKING!
        every { mockBanalComm.getBestSensorData(SensorType.SPEED_mps) } returns SensorData<Number>(SensorType.SPEED_mps, 6.0, "21.6", "gps")
        sampleMethod.invoke(service, mockBanalComm)
        assertEquals(
            "In-flight pause broadcast must NOT cause evaluateAutoPauseTick to falsely call onManualResume",
            AutoPauseState.RESUME_DEBOUNCE_PENDING,
            service.autoPauseManager.currentState
        )
        assertTrue(service.autoPauseManager.isAutoPaused())

        // 3. mDbExecutor now drains (delayed 1.3s) and delivers REQUEST_PAUSE_TRACKING -> TrainingApplication becomes PAUSED
        while (queuedTasks.isNotEmpty()) queuedTasks.removeFirst().run()
        assertEquals(
            1,
            service.sentBroadcasts.count { it.action == TrainingApplication.REQUEST_PAUSE_TRACKING }
        )
        TrainingApplication.setTrackingModeForTesting(TrackingMode.PAUSED)
        TrainingApplication.setAutoPaused(true, context)

        // 4. Tick N+2 with 6.0 m/s completes 2-tick resume debounce and broadcasts REQUEST_RESUME_FROM_PAUSED (zero deadlock!)
        sampleMethod.invoke(service, mockBanalComm)
        assertEquals(AutoPauseState.TRACKING, service.autoPauseManager.currentState)
        assertEquals(
            1,
            service.sentBroadcasts.count { it.action == TrainingApplication.REQUEST_RESUME_FROM_PAUSED }
        )

        // 5. Scenario B: motion resumes for 2 full ticks BEFORE delayed mDbExecutor drains -> stale pause is cancelled!
        service.sentBroadcasts.clear()
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        TrainingApplication.setAutoPaused(false, context)
        every { mockBanalComm.getBestSensorData(SensorType.SPEED_mps) } returns SensorData<Number>(SensorType.SPEED_mps, 0.0, "0.0", "gps")
        sampleMethod.invoke(service, mockBanalComm)
        sampleMethod.invoke(service, mockBanalComm)
        assertEquals(AutoPauseState.AUTO_PAUSED, service.autoPauseManager.currentState)

        every { mockBanalComm.getBestSensorData(SensorType.SPEED_mps) } returns SensorData<Number>(SensorType.SPEED_mps, 6.0, "21.6", "gps")
        sampleMethod.invoke(service, mockBanalComm)
        sampleMethod.invoke(service, mockBanalComm)
        assertEquals(AutoPauseState.TRACKING, service.autoPauseManager.currentState)
        // Drain delayed mDbExecutor AFTER motion already resumed -> 0 stale pause & 0 spurious resume broadcasts
        while (queuedTasks.isNotEmpty()) queuedTasks.removeFirst().run()
        assertEquals(0, service.sentBroadcasts.count { it.action == TrainingApplication.REQUEST_PAUSE_TRACKING })
        assertEquals(0, service.sentBroadcasts.count { it.action == TrainingApplication.REQUEST_RESUME_FROM_PAUSED })
    }

    @Test
    @Tst("TST-STB-050.2")
    fun testExternalAutoPauseDesync_selfHealsAndEmitsResume_withSymmetricResumeGrace() {
        TrainingApplication.setTrackingModeForTesting(TrackingMode.PAUSED)
        TrainingApplication.setAutoPaused(true, context)
        TrainingApplication.setManualPauseLock(false, context)
        service.autoPauseManager.setState(AutoPauseState.TRACKING)

        every { SettingsDataStoreJavaHelper.getAutoPauseConfig(any()) } returns AutoPauseConfig(
            bikeEnabled = true,
            bikeSpeedThreshold = 4, // 4 km/h = 1.11 m/s
            bikeResumeDebounceSec = 2
        )
        every { mockBanalComm.getBestSensorData(SensorType.SPEED_mps) } returns SensorData<Number>(SensorType.SPEED_mps, 6.0, "21.6", "gps")
        val sampleMethod = TrackerService::class.java.getDeclaredMethod("sampleAndWriteToDb", BANALServiceComm::class.java)
        sampleMethod.isAccessible = true

        // Tick 1: reconciles TRACKING -> AUTO_PAUSED and counts resumeDebounceCounter = 1 (RESUME_DEBOUNCE_PENDING, REQ-TRK-111.2)
        sampleMethod.invoke(service, mockBanalComm)
        assertEquals(AutoPauseState.RESUME_DEBOUNCE_PENDING, service.autoPauseManager.currentState)
        assertTrue(service.autoPauseManager.isAutoPaused())
        assertEquals(0, service.sentBroadcasts.count { it.action == TrainingApplication.REQUEST_RESUME_FROM_PAUSED })

        // Tick 2: completes 2-tick resume debounce and emits REQUEST_RESUME_FROM_PAUSED
        sampleMethod.invoke(service, mockBanalComm)
        assertEquals(AutoPauseState.TRACKING, service.autoPauseManager.currentState)
        assertEquals(1, service.sentBroadcasts.count { it.action == TrainingApplication.REQUEST_RESUME_FROM_PAUSED })

        // Tick 3 (symmetric resume race: Main Looper hasn't flipped isAutoPaused yet) -> 1-tick grace keeps TRACKING
        sampleMethod.invoke(service, mockBanalComm)
        assertEquals(AutoPauseState.TRACKING, service.autoPauseManager.currentState)
        assertEquals(1, service.sentBroadcasts.count { it.action == TrainingApplication.REQUEST_RESUME_FROM_PAUSED })

        // Tick 4 & 5 (if broadcast was truly lost and isAutoPaused stays stuck true) -> self-heals & re-emits resume!
        sampleMethod.invoke(service, mockBanalComm)
        assertEquals(AutoPauseState.RESUME_DEBOUNCE_PENDING, service.autoPauseManager.currentState)
        assertTrue(service.autoPauseManager.isAutoPaused())
        sampleMethod.invoke(service, mockBanalComm)
        assertEquals(AutoPauseState.TRACKING, service.autoPauseManager.currentState)
        assertEquals(2, service.sentBroadcasts.count { it.action == TrainingApplication.REQUEST_RESUME_FROM_PAUSED })
    }
}
