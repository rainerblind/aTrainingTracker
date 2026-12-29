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

import android.content.Context
import android.content.Intent
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarH10OfflineController
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawTelemetryPruner
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawTelemetryRecorder
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarVeritySenseOfflineController
import com.atrainingtracker.banalservice.devices.raw.SmartphoneRawTelemetryRecorder
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.database.ErtsPostWorkoutRecomputer
import com.atrainingtracker.trainingtracker.database.hrv.HrvPostWorkoutRecomputer
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrRepository
import com.atrainingtracker.trainingtracker.exporter.ExportManager
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.WorkoutPostProcessingNotificationManager.PostProcessingStage
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Real-SUT verification of ERTS post-workout toggle gating through `TrackerService.endWorkout()`
 * -> `WorkoutPostProcessingCoordinator.enqueueFromEndWorkout()` -> `DefaultPostProcessingSteps`
 * (`REQ-FIL-017.4`, `REQ-PRO-143.1`, `TST-FIL-017.4`, `TST-PRO-142.1`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class TrackerServiceErtsFinalizationTest {

    private class RealEndWorkoutService(
        private val appContext: Context,
        workoutRepo: WorkoutRepository,
        sportRepo: SportTypesRepository,
        deviceRepo: DeviceDataRepository,
        rrRepo: WorkoutRrRepository
    ) : TrackerService() {
        init {
            mWorkoutRepository = workoutRepo
            mSportTypesRepository = sportRepo
            mDeviceDataRepository = deviceRepo
            mWorkoutRrRepository = rrRepo
        }

        override fun getApplicationContext(): Context = appContext
        override fun getPackageName(): String = appContext.packageName
        override fun sendBroadcast(intent: Intent?) {}
        override fun saveLap(workoutId: Long, lapNr: Long, lapTime: Int, lapDistance: Double, averageSpeed: Double) {}
    }

    private lateinit var context: Context
    private lateinit var mockRepo: WorkoutRepository
    private lateinit var service: RealEndWorkoutService

    private val noopHostController = object : WorkoutPostProcessingCoordinator.HostController {
        override fun startForegroundHost(context: Context): Boolean = true
        override fun stopForegroundHost(context: Context) {}
        override fun onStageStarted(
            context: Context,
            stage: PostProcessingStage,
            currentStep: Int,
            totalSteps: Int
        ) {}
        override fun onBatchCompleted(context: Context, hadWarning: Boolean) {}
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkoutPostProcessingCoordinator.resetForTesting()
        VehicleDrivingStopTrimCoordinator.resetForTesting()

        mockRepo = mockk(relaxed = true)
        val mockSportRepo = mockk<SportTypesRepository>(relaxed = true)
        val mockDeviceRepo = mockk<DeviceDataRepository>(relaxed = true)
        val mockRrRepo = mockk<WorkoutRrRepository>(relaxed = true)
        every { mockSportRepo.getBSportType(any()) } returns BSportType.RUN

        WorkoutRepository.resetForTesting(mockRepo)
        mockkStatic(PolarH10OfflineController::class)
        mockkStatic(PolarVeritySenseOfflineController::class)
        mockkObject(HrvPostWorkoutRecomputer)
        mockkObject(ErtsPostWorkoutRecomputer)
        mockkStatic(PolarRawTelemetryPruner::class)
        mockkStatic(SettingsDataStoreJavaHelper::class)
        mockkStatic(LocalBroadcastManager::class)
        mockkConstructor(ExportManager::class)

        every { LocalBroadcastManager.getInstance(any()) } returns mockk(relaxed = true)
        every { PolarH10OfflineController.isRecordingArmed() } returns false
        every { PolarVeritySenseOfflineController.isRecordingArmed() } returns false
        every { PolarRawTelemetryPruner.pruneExpiredSidecarsAsync(any()) } just Runs
        coEvery { HrvPostWorkoutRecomputer.recomputeWorkout(any(), any()) } returns true
        coEvery { ErtsPostWorkoutRecomputer.recomputeWorkout(any(), any()) } returns true
        every { anyConstructed<ExportManager>().workoutFinished(any()) } just Runs

        service = RealEndWorkoutService(context, mockRepo, mockSportRepo, mockDeviceRepo, mockRrRepo)
    }

    @After
    fun tearDown() {
        WorkoutPostProcessingCoordinator.resetForTesting()
        VehicleDrivingStopTrimCoordinator.resetForTesting()
        WorkoutRepository.resetForTesting(null)
        unmockkAll()
    }

    @Test
    @Tst("TST-PRO-142.1", "TST-FIL-017.4")
    fun testFinalization_withToggleDisabled_neverInvokesErtsRecomputer() = runTest {
        every { SettingsDataStoreJavaHelper.isPostWorkoutErtsSmoothingEnabled(any()) } returns false
        WorkoutPostProcessingCoordinator.dispatcher = StandardTestDispatcher(testScheduler)
        WorkoutPostProcessingCoordinator.hostControllerOverride = noopHostController

        val workoutId = 123L
        val baseFileName = "2026-11-30_120000"

        service.endWorkout(null, workoutId, baseFileName, null)
        advanceUntilIdle()

        coVerify(exactly = 1) { HrvPostWorkoutRecomputer.recomputeWorkout(any(), workoutId) }
        coVerify(exactly = 0) { ErtsPostWorkoutRecomputer.recomputeWorkout(any(), any()) }
        coVerify(exactly = 1) { mockRepo.reloadWorkoutData(workoutId) }
    }

    @Test
    @Tst("TST-PRO-142.1", "TST-FIL-017.4")
    fun testFinalization_withToggleEnabled_invokesErtsRecomputerBetweenHrvAndReloadExport() = runTest {
        every { SettingsDataStoreJavaHelper.isPostWorkoutErtsSmoothingEnabled(any()) } returns true
        WorkoutPostProcessingCoordinator.dispatcher = StandardTestDispatcher(testScheduler)
        WorkoutPostProcessingCoordinator.hostControllerOverride = noopHostController

        val workoutId = 456L
        val baseFileName = "2026-11-30_130000"
        val callOrder = mutableListOf<String>()

        coEvery { HrvPostWorkoutRecomputer.recomputeWorkout(any(), workoutId) } coAnswers {
            callOrder.add("HRV")
            true
        }
        coEvery { ErtsPostWorkoutRecomputer.recomputeWorkout(any(), workoutId) } coAnswers {
            callOrder.add("ERTS")
            true
        }
        coEvery { mockRepo.reloadWorkoutData(workoutId) } coAnswers {
            callOrder.add("RELOAD")
        }
        every { anyConstructed<ExportManager>().workoutFinished(baseFileName) } answers {
            callOrder.add("EXPORT_FINISHED")
        }

        service.endWorkout(null, workoutId, baseFileName, null)
        advanceUntilIdle()

        coVerify(exactly = 1) { ErtsPostWorkoutRecomputer.recomputeWorkout(any(), workoutId) }
        assertEquals(listOf("HRV", "ERTS", "RELOAD", "EXPORT_FINISHED"), callOrder)
    }
}
