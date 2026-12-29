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
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Real-SUT verification of `TrackerService.endWorkout()` -> `WorkoutPostProcessingCoordinator`
 * export gating (`REQ-SET-105.5`, `REQ-TRK-091`, `REQ-PRO-143.1`, `TST-SET-107.4`, `TST-PRO-142.1`).
 *
 * Drives real [TrackerService.endWorkout] and real [WorkoutPostProcessingCoordinator]
 * (`DefaultPostProcessingSteps`), asserting strict stage ordering (`POLAR_H10_BACKFILL` ->
 * `PHYSIOLOGY_RECOMPUTE` -> `HRV_RECOMPUTE` -> `RELOAD_WORKOUT` -> `EXPORT_WORKOUT_FINISHED` ->
 * deferred `EXPORT_WORKOUT`) and fault isolation on backfill failure.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class TrackerServiceExportGatingTest {

    private class RealEndWorkoutService(
        private val appContext: Context,
        workoutRepo: WorkoutRepository,
        sportRepo: SportTypesRepository,
        deviceRepo: DeviceDataRepository,
        rrRepo: WorkoutRrRepository
    ) : TrackerService() {
        val sentBroadcasts = mutableListOf<Intent>()

        init {
            mWorkoutRepository = workoutRepo
            mSportTypesRepository = sportRepo
            mDeviceDataRepository = deviceRepo
            mWorkoutRrRepository = rrRepo
        }

        override fun getApplicationContext(): Context = appContext
        override fun getPackageName(): String = appContext.packageName
        override fun sendBroadcast(intent: Intent?) {
            if (intent != null) sentBroadcasts.add(intent)
        }
        override fun saveLap(workoutId: Long, lapNr: Long, lapTime: Int, lapDistance: Double, averageSpeed: Double) {
            // Avoid SQLite lap persistence in export-gating test
        }
    }

    private lateinit var context: Context
    private lateinit var mockRepo: WorkoutRepository
    private lateinit var mockSportRepo: SportTypesRepository
    private lateinit var mockDeviceRepo: DeviceDataRepository
    private lateinit var mockRrRepo: WorkoutRrRepository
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
        mockSportRepo = mockk(relaxed = true)
        mockDeviceRepo = mockk(relaxed = true)
        mockRrRepo = mockk(relaxed = true)
        every { mockSportRepo.getBSportType(any()) } returns BSportType.BIKE

        WorkoutRepository.resetForTesting(mockRepo)
        mockkStatic(PolarH10OfflineController::class)
        mockkObject(PolarH10OfflineController)
        mockkStatic(PolarVeritySenseOfflineController::class)
        mockkStatic(PostWorkoutPhysiologyRecomputer::class)
        mockkObject(HrvPostWorkoutRecomputer)
        mockkObject(ErtsPostWorkoutRecomputer)
        mockkStatic(PolarRawTelemetryPruner::class)
        mockkStatic(SettingsDataStoreJavaHelper::class)
        mockkStatic(LocalBroadcastManager::class)
        mockkConstructor(ExportManager::class)

        every { LocalBroadcastManager.getInstance(any()) } returns mockk(relaxed = true)
        every { PolarRawTelemetryPruner.pruneExpiredSidecarsAsync(any()) } just Runs
        every { PolarVeritySenseOfflineController.isRecordingArmed() } returns false
        every { SettingsDataStoreJavaHelper.isPostWorkoutErtsSmoothingEnabled(any()) } returns false
        every { PostWorkoutPhysiologyRecomputer.recomputeAfterHrBackfill(any(), any(), any()) } returns true
        coEvery { HrvPostWorkoutRecomputer.recomputeWorkout(any(), any()) } returns true
        coEvery { ErtsPostWorkoutRecomputer.recomputeWorkout(any(), any()) } returns true
        every { anyConstructed<ExportManager>().workoutFinished(any()) } just Runs
        every { anyConstructed<ExportManager>().exportWorkout(any()) } just Runs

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
    @Tst("TST-PRO-142.1", "TST-SET-107.4")
    fun testEndWorkout_withArmedPolarH10_executesBackfillAndRecomputeBeforeExportManager() = runTest {
        val workoutId = 7762L
        val baseFileName = "2026-11-15_120000"
        val callOrder = mutableListOf<String>()

        WorkoutPostProcessingCoordinator.dispatcher = StandardTestDispatcher(testScheduler)
        WorkoutPostProcessingCoordinator.hostControllerOverride = noopHostController

        every { PolarH10OfflineController.isRecordingArmed() } returns true
        every { PolarH10OfflineController.getEffectiveAnchorStartTimeMs() } returns 1_700_000_000_000L
        every { PolarH10OfflineController.getArmedSessionToken() } returns 42L
        coEvery {
            PolarH10OfflineController.stopAndBackfillWorkout(
                context = any(),
                workoutId = workoutId,
                baseFileName = baseFileName,
                startTimeMs = 1_700_000_000_000L,
                showOwnNotification = false,
                expectedArmedToken = 42L,
                endTimeMs = any(),
                runPostBackfillRecompute = false
            )
        } coAnswers {
            callOrder.add("POLAR_H10_BACKFILL")
            true
        }
        every {
            PostWorkoutPhysiologyRecomputer.recomputeAfterHrBackfill(any(), workoutId, baseFileName)
        } answers {
            callOrder.add("PHYSIOLOGY_RECOMPUTE")
            true
        }
        coEvery { HrvPostWorkoutRecomputer.recomputeWorkout(any(), workoutId) } coAnswers {
            callOrder.add("HRV_RECOMPUTE")
            true
        }
        coEvery { mockRepo.reloadWorkoutData(workoutId) } coAnswers {
            callOrder.add("RELOAD_WORKOUT")
        }
        every { anyConstructed<ExportManager>().workoutFinished(baseFileName) } answers {
            callOrder.add("EXPORT_WORKOUT_FINISHED")
        }

        // Act: Invoke real TrackerService.endWorkout() — must enqueue post-processing and broadcast immediately
        service.endWorkout(null, workoutId, baseFileName, null)

        assertTrue(
            "TrackerService.endWorkout() must broadcast TRACKING_FINISHED_INTENT immediately",
            service.sentBroadcasts.any { it.action == TrackerService.TRACKING_FINISHED_INTENT }
        )
        assertTrue(
            "WorkoutPostProcessingCoordinator must track active post-processing before drain completes",
            WorkoutPostProcessingCoordinator.isPostProcessingActive(workoutId)
        )
        assertTrue(
            "ExportManager.workoutFinished must NOT run before post-processing drains",
            callOrder.isEmpty()
        )

        // Drain real WorkoutPostProcessingCoordinator + DefaultPostProcessingSteps
        advanceUntilIdle()

        assertEquals(
            listOf(
                "POLAR_H10_BACKFILL",
                "PHYSIOLOGY_RECOMPUTE",
                "HRV_RECOMPUTE",
                "RELOAD_WORKOUT",
                "EXPORT_WORKOUT_FINISHED"
            ),
            callOrder
        )
        assertFalse(WorkoutPostProcessingCoordinator.isPostProcessingActive(workoutId))
    }

    @Test
    @Tst("TST-PRO-142.1")
    fun testEndWorkout_deferredExportRunsStrictlyAfterBackfillAndHrvRecompute() = runTest {
        val workoutId = 7763L
        val baseFileName = "2026-11-15_130000"
        val callOrder = mutableListOf<String>()
        val backfillGate = CompletableDeferred<Unit>()
        val freshWorkout = mockk<WorkoutData>(relaxed = true)
        every { freshWorkout.copy(syncToHealthConnect = true) } returns freshWorkout

        WorkoutPostProcessingCoordinator.dispatcher = StandardTestDispatcher(testScheduler)
        WorkoutPostProcessingCoordinator.hostControllerOverride = noopHostController

        every { PolarH10OfflineController.isRecordingArmed() } returns true
        every { PolarH10OfflineController.getEffectiveAnchorStartTimeMs() } returns 1_700_000_010_000L
        every { PolarH10OfflineController.getArmedSessionToken() } returns 99L
        coEvery {
            PolarH10OfflineController.stopAndBackfillWorkout(
                any(), workoutId, baseFileName, any(), any(), any(), any(), any()
            )
        } coAnswers {
            backfillGate.await()
            callOrder.add("POLAR_H10_BACKFILL")
            true
        }
        coEvery { HrvPostWorkoutRecomputer.recomputeWorkout(any(), workoutId) } coAnswers {
            callOrder.add("HRV_RECOMPUTE")
            true
        }
        every { anyConstructed<ExportManager>().workoutFinished(baseFileName) } answers {
            callOrder.add("EXPORT_WORKOUT_FINISHED")
        }
        coEvery { mockRepo.loadFreshWorkoutForExport(workoutId) } returns freshWorkout
        every { anyConstructed<ExportManager>().exportWorkout(freshWorkout) } answers {
            callOrder.add("DEFERRED_EXPORT_WORKOUT")
        }

        service.endWorkout(null, workoutId, baseFileName, null)
        assertTrue(
            "User Save during active post-processing must defer export",
            WorkoutPostProcessingCoordinator.deferExportIfPostProcessing(workoutId, syncToHealthConnect = true)
        )

        backfillGate.complete(Unit)
        advanceUntilIdle()

        assertEquals(
            listOf("POLAR_H10_BACKFILL", "HRV_RECOMPUTE", "EXPORT_WORKOUT_FINISHED", "DEFERRED_EXPORT_WORKOUT"),
            callOrder
        )
    }

    @Test
    @Tst("TST-PRO-142.1")
    fun testEndWorkout_polarBackfillFailure_isIsolatedAndStillCompletesHrvAndExport() = runTest {
        val workoutId = 7764L
        val baseFileName = "2026-11-15_140000"
        val callOrder = mutableListOf<String>()
        var reportedWarning = false

        WorkoutPostProcessingCoordinator.dispatcher = StandardTestDispatcher(testScheduler)
        WorkoutPostProcessingCoordinator.hostControllerOverride = object : WorkoutPostProcessingCoordinator.HostController {
            override fun startForegroundHost(context: Context): Boolean = true
            override fun stopForegroundHost(context: Context) {}
            override fun onStageStarted(
                context: Context,
                stage: PostProcessingStage,
                currentStep: Int,
                totalSteps: Int
            ) {}
            override fun onBatchCompleted(context: Context, hadWarning: Boolean) {
                reportedWarning = hadWarning
            }
        }

        every { PolarH10OfflineController.isRecordingArmed() } returns true
        every { PolarH10OfflineController.getEffectiveAnchorStartTimeMs() } returns 1_700_000_020_000L
        every { PolarH10OfflineController.getArmedSessionToken() } returns 7L
        coEvery {
            PolarH10OfflineController.stopAndBackfillWorkout(
                any(), workoutId, baseFileName, any(), any(), any(), any(), any()
            )
        } throws IllegalStateException("Simulated BLE timeout")
        coEvery { HrvPostWorkoutRecomputer.recomputeWorkout(any(), workoutId) } coAnswers {
            callOrder.add("HRV_RECOMPUTE")
            true
        }
        every { anyConstructed<ExportManager>().workoutFinished(baseFileName) } answers {
            callOrder.add("EXPORT_WORKOUT_FINISHED")
        }

        service.endWorkout(null, workoutId, baseFileName, null)
        advanceUntilIdle()

        assertTrue("Backfill exception must surface as batch warning", reportedWarning)
        assertEquals(listOf("HRV_RECOMPUTE", "EXPORT_WORKOUT_FINISHED"), callOrder)
    }
}
