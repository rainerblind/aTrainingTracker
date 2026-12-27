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

package com.atrainingtracker.trainingtracker.ui.hrv

import android.app.Application
import android.content.ContentValues
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.ProtocolType
import com.atrainingtracker.banalservice.devices.RrBeatEvent
import com.atrainingtracker.banalservice.devices.RrBeatListener
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.filters.FilteredSensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.TrackingMode
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit & Contract tests for [HrvRampTestViewModel] implementing TST-TRK-072 (TST-TRK-072.1 .. TST-TRK-072.4).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HrvRampTestViewModelTest {

    private lateinit var application: Application
    private lateinit var banalRepository: BANALServiceRepository
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        application = ApplicationProvider.getApplicationContext()
        BANALServiceRepository.resetForTesting(null)
        banalRepository = BANALServiceRepository.getInstance(application)
    }

    @After
    fun tearDown() {
        BANALServiceRepository.resetForTesting(null)
        Dispatchers.resetMain()
        com.atrainingtracker.trainingtracker.TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
    }

    @Test
    fun testProtocolConfiguration_CyclingAndRunningPresets_TST_TRK_072_1() = runTest(testDispatcher) {
        val viewModel = HrvRampTestViewModel(application, banalRepository, testDispatcher)

        // 1. Initial State defaults
        val defaultState = viewModel.uiState.value
        assertEquals(HrvTestPhase.CONFIG, defaultState.phase)
        assertEquals(HrvTestSport.CYCLING, defaultState.config.sport)
        assertEquals(HrvTestProtocolType.GUIDED_STEP, defaultState.config.protocolType)
        assertEquals(240, defaultState.config.stepDurationSec)
        assertEquals(100.0, defaultState.config.startingTarget, 0.001)
        assertEquals(15.0, defaultState.config.stepIncrement, 0.001)

        // 2. Switch to Running Preset
        viewModel.setSport(HrvTestSport.RUNNING)
        val runningState = viewModel.uiState.value
        assertEquals(HrvTestSport.RUNNING, runningState.config.sport)
        assertEquals(8.0, runningState.config.startingTarget, 0.001)
        assertEquals(0.5, runningState.config.stepIncrement, 0.001)
        assertEquals(8.0, runningState.targetIntensity, 0.001)

        // 3. Clamped Step Duration (minimum 180 s)
        viewModel.setStepDurationSec(120) // Attempts below 180
        assertEquals(180, viewModel.uiState.value.config.stepDurationSec)

        // 4. Protocol Type update
        viewModel.setProtocolType(HrvTestProtocolType.GUIDED_RAMP)
        assertEquals(HrvTestProtocolType.GUIDED_RAMP, viewModel.uiState.value.config.protocolType)
    }

    @Test
    fun testPreFlightSensorQualityTiers_TST_TRK_072_2() = runTest(testDispatcher) {
        val viewModel = HrvRampTestViewModel(application, banalRepository, testDispatcher)

        // 1. High Quality: RR stream present, artifact rate <= 3.0%
        viewModel.evaluatePreFlightQuality(artifactRate = 1.8, hasRrStream = true, isSmoothed = false)
        assertEquals(SensorQualityTier.HIGH, viewModel.uiState.value.sensorQualityTier)
        assertTrue(viewModel.uiState.value.canStartTest)
        assertEquals(R.string.hrv_test_preflight_pass, viewModel.uiState.value.preFlightMessageResId)

        // 2. Moderate Quality: artifact rate between 3.0% and 5.0%
        viewModel.evaluatePreFlightQuality(artifactRate = 4.2, hasRrStream = true, isSmoothed = false)
        assertEquals(SensorQualityTier.MODERATE, viewModel.uiState.value.sensorQualityTier)
        assertTrue(viewModel.uiState.value.canStartTest)
        assertEquals(R.string.hrv_test_preflight_warning, viewModel.uiState.value.preFlightMessageResId)

        // 3. Unsuitable: artifact rate > 5.0%
        viewModel.evaluatePreFlightQuality(artifactRate = 6.5, hasRrStream = true, isSmoothed = false)
        assertEquals(SensorQualityTier.UNSUITABLE, viewModel.uiState.value.sensorQualityTier)
        assertFalse(viewModel.uiState.value.canStartTest)
        assertEquals(R.string.hrv_test_preflight_fail, viewModel.uiState.value.preFlightMessageResId)

        // 4. Unsuitable: No RR stream (e.g. optical wrist sensor)
        viewModel.evaluatePreFlightQuality(artifactRate = 0.0, hasRrStream = false, isSmoothed = false)
        assertEquals(SensorQualityTier.UNSUITABLE, viewModel.uiState.value.sensorQualityTier)
        assertFalse(viewModel.uiState.value.canStartTest)
        assertEquals(R.string.hrv_test_preflight_no_sensor, viewModel.uiState.value.preFlightMessageResId)

        // 5. Unsuitable: Firmware smoothing detected
        viewModel.evaluatePreFlightQuality(artifactRate = 1.0, hasRrStream = true, isSmoothed = true)
        assertEquals(SensorQualityTier.UNSUITABLE, viewModel.uiState.value.sensorQualityTier)
        assertFalse(viewModel.uiState.value.canStartTest)
        assertEquals(R.string.hrv_test_preflight_fail, viewModel.uiState.value.preFlightMessageResId)
    }

    @Test
    fun testLifecycleStateMachine_WarmupToTestingToCooldown_TST_TRK_072_1() = runTest(testDispatcher) {
        val viewModel = HrvRampTestViewModel(application, banalRepository, testDispatcher)

        // Pre-flight pass
        viewModel.evaluatePreFlightQuality(artifactRate = 1.5, hasRrStream = true, isSmoothed = false)

        // Configure short warmup (2s) and short step (3s) for deterministic progression
        viewModel.setWarmupDurationSec(2)
        viewModel.setStepDurationSec(180) // Clamped to 180

        viewModel.startProtocol(autoStartTimer = false)
        assertEquals(HrvTestPhase.WARMUP, viewModel.uiState.value.phase)
        assertEquals(100.0, viewModel.uiState.value.targetIntensity, 0.001)
        assertEquals(2, viewModel.uiState.value.stepRemainingSec)

        // Tick 1
        viewModel.processTick()
        assertEquals(HrvTestPhase.WARMUP, viewModel.uiState.value.phase)
        assertEquals(1, viewModel.uiState.value.stepRemainingSec)

        // Tick 2: Warmup finishes, transitions to TESTING Step 1
        viewModel.processTick()
        assertEquals(HrvTestPhase.TESTING, viewModel.uiState.value.phase)
        assertEquals(1, viewModel.uiState.value.currentStepNumber)
        assertEquals(100.0, viewModel.uiState.value.targetIntensity, 0.001)

        // Transition to cooldown
        viewModel.transitionToCooldown()
        assertEquals(HrvTestPhase.COOLDOWN, viewModel.uiState.value.phase)
        assertEquals(50.0, viewModel.uiState.value.targetIntensity, 0.001) // 50% recovery load

        // Finish test
        viewModel.finishTest()
        assertEquals(HrvTestPhase.FINISHED, viewModel.uiState.value.phase)
        assertTrue(viewModel.uiState.value.isCompleted)
    }

    @Test
    fun testStepProgressionPacingIncrements_TST_TRK_072_4() = runTest(testDispatcher) {
        val viewModel = HrvRampTestViewModel(application, banalRepository, testDispatcher)
        viewModel.evaluatePreFlightQuality(artifactRate = 1.0, hasRrStream = true, isSmoothed = false)
        viewModel.setWarmupDurationSec(0) // Skip warm-up directly to testing
        viewModel.setStartingTarget(120.0)
        viewModel.setStepIncrement(20.0)

        viewModel.startProtocol(autoStartTimer = false)
        assertEquals(HrvTestPhase.TESTING, viewModel.uiState.value.phase)
        assertEquals(1, viewModel.uiState.value.currentStepNumber)
        assertEquals(120.0, viewModel.uiState.value.targetIntensity, 0.001)

        // Simulate step countdown expiring (simulate remaining seconds down to 0)
        val stepSec = viewModel.uiState.value.stepRemainingSec
        for (i in 0 until stepSec) {
            viewModel.processTick()
        }

        // Must advance to Step 2 with +20 W increment
        assertEquals(2, viewModel.uiState.value.currentStepNumber)
        assertEquals(140.0, viewModel.uiState.value.targetIntensity, 0.001)
    }

    @Test
    fun testEarlySubExhaustionAutoCompletionDetection_TST_TRK_072_3() = runTest(testDispatcher) {
        val viewModel = HrvRampTestViewModel(application, banalRepository, testDispatcher)
        viewModel.evaluatePreFlightQuality(artifactRate = 1.0, hasRrStream = true, isSmoothed = false)
        viewModel.setWarmupDurationSec(0)
        viewModel.startProtocol(autoStartTimer = false)

        assertEquals(HrvTestPhase.TESTING, viewModel.uiState.value.phase)
        assertFalse(viewModel.uiState.value.earlyCompletionDetected)

        // 1. Transient dip below 0.45 for 30s
        for (i in 1..30) {
            viewModel.processTick(injectedDfaA1 = 0.42)
        }
        assertEquals(30, viewModel.uiState.value.sub45DurationSec)
        assertFalse(viewModel.uiState.value.earlyCompletionDetected)

        // 2. Recovery above 0.45 resets counter
        viewModel.processTick(injectedDfaA1 = 0.52)
        assertEquals(0, viewModel.uiState.value.sub45DurationSec)
        assertFalse(viewModel.uiState.value.earlyCompletionDetected)

        // 3. Sustained drop for 59s
        for (i in 1..59) {
            viewModel.processTick(injectedDfaA1 = 0.41)
        }
        assertEquals(59, viewModel.uiState.value.sub45DurationSec)
        assertFalse(viewModel.uiState.value.earlyCompletionDetected)
        assertEquals(HrvTestPhase.TESTING, viewModel.uiState.value.phase)

        // 4. 60th second: triggers early completion alert!
        viewModel.processTick(injectedDfaA1 = 0.40)
        assertEquals(60, viewModel.uiState.value.sub45DurationSec)
        assertTrue(viewModel.uiState.value.earlyCompletionDetected)
        assertEquals(HrvTestPhase.EARLY_COMPLETION, viewModel.uiState.value.phase)
    }

    @Test
    fun testDynamicCutoffWithCustomizedT2_TST_TRK_072_3() = runTest(testDispatcher) {
        val viewModel = HrvRampTestViewModel(application, banalRepository, testDispatcher)
        viewModel.evaluatePreFlightQuality(artifactRate = 1.0, hasRrStream = true, isSmoothed = false)
        viewModel.setWarmupDurationSec(0)
        viewModel.startProtocol(autoStartTimer = false)

        // Set custom anaerobic threshold T2 = 0.60f -> cutoff = 0.60 - 0.05 = 0.55f
        viewModel.dfaA1ThresholdT2 = 0.60f

        assertEquals(HrvTestPhase.TESTING, viewModel.uiState.value.phase)
        assertFalse(viewModel.uiState.value.earlyCompletionDetected)

        // Value of 0.53 is below cutoff 0.55 (even though above legacy 0.45)
        for (i in 1..59) {
            viewModel.processTick(injectedDfaA1 = 0.53)
        }
        assertEquals(59, viewModel.uiState.value.sub45DurationSec)
        assertFalse(viewModel.uiState.value.earlyCompletionDetected)

        // 60th tick triggers early completion alert based on dynamic cutoff
        viewModel.processTick(injectedDfaA1 = 0.53)
        assertEquals(60, viewModel.uiState.value.sub45DurationSec)
        assertTrue(viewModel.uiState.value.earlyCompletionDetected)
        assertEquals(HrvTestPhase.EARLY_COMPLETION, viewModel.uiState.value.phase)
    }

    @Test
    fun testContinuousRampPacingProgression_TST_TRK_072_1() = runTest(testDispatcher) {
        val viewModel = HrvRampTestViewModel(application, banalRepository, testDispatcher)
        viewModel.evaluatePreFlightQuality(artifactRate = 1.0, hasRrStream = true, isSmoothed = false)
        viewModel.setProtocolType(HrvTestProtocolType.GUIDED_RAMP)
        viewModel.setWarmupDurationSec(0)
        viewModel.setStartingTarget(100.0)

        viewModel.startProtocol(autoStartTimer = false)
        assertEquals(HrvTestPhase.TESTING, viewModel.uiState.value.phase)
        assertEquals(100.0, viewModel.uiState.value.targetIntensity, 0.001)

        // Advance 60 seconds (1 minute at +15 W/min slope)
        for (i in 1..60) {
            viewModel.processTick()
        }

        // At 60 seconds elapsed, target must be 100 + 15 = 115 W
        assertEquals(115.0, viewModel.uiState.value.targetIntensity, 0.001)

        // Advance another 60 seconds (2 minutes at +15 W/min slope)
        for (i in 1..60) {
            viewModel.processTick()
        }
        assertEquals(130.0, viewModel.uiState.value.targetIntensity, 0.001)
    }

    @Test
    fun testCancelProtocol_TST_TRK_072_1() = runTest(testDispatcher) {
        val viewModel = HrvRampTestViewModel(application, banalRepository, testDispatcher)
        viewModel.evaluatePreFlightQuality(artifactRate = 1.0, hasRrStream = true, isSmoothed = false)
        viewModel.setWarmupDurationSec(0)
        viewModel.startProtocol(autoStartTimer = false)
        assertEquals(HrvTestPhase.TESTING, viewModel.uiState.value.phase)

        viewModel.cancelTest()
        assertEquals(HrvTestPhase.CONFIG, viewModel.uiState.value.phase)
        assertFalse(viewModel.uiState.value.isCompleted)
        assertFalse(viewModel.uiState.value.earlyCompletionDetected)
    }

    @Test
    fun testStartProtocolAndTagging_TST_TRK_072_6() = runTest(testDispatcher) {
        val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        val viewModel = HrvRampTestViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            workoutRepository = mockWorkoutRepo,
            dispatcher = testDispatcher,
            ioDispatcher = testDispatcher
        )

        viewModel.evaluatePreFlightQuality(artifactRate = 1.0, hasRrStream = true, isSmoothed = false)
        viewModel.setProtocolType(HrvTestProtocolType.GUIDED_STEP)
        viewModel.setStepDurationSec(240)
        viewModel.setStepIncrement(15.0)

        viewModel.tagActiveWorkoutWithProtocol(targetWorkoutId = 42L)
        testDispatcher.scheduler.advanceUntilIdle()

        val slot = slot<ContentValues>()
        verify { mockWorkoutRepo.updateWorkoutSummary(42L, capture(slot)) }
        assertEquals("GUIDED_STEP", slot.captured.getAsString(WorkoutSummariesDatabaseManager.WorkoutSummaries.METHOD))
        val expectedStepName = runCatching { application.getString(R.string.hrv_workout_name_step) }.getOrDefault("HRV Step Test (DFA α1)")
        verify { mockWorkoutRepo.updateWorkoutName(42L, expectedStepName) }
        assertTrue(slot.captured.getAsString(WorkoutSummariesDatabaseManager.WorkoutSummaries.GOAL).contains("stepDurationSec=240"))
        assertTrue(viewModel.isWorkoutTagged)
    }

    @Test
    fun testFinishTest_tagsWorkoutAndSetsCompleted_TST_TRK_072_6() = runTest(testDispatcher) {
        val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        val viewModel = HrvRampTestViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            workoutRepository = mockWorkoutRepo,
            dispatcher = testDispatcher,
            ioDispatcher = testDispatcher
        )

        viewModel.setProtocolType(HrvTestProtocolType.GUIDED_RAMP)
        viewModel.tagActiveWorkoutWithProtocol(targetWorkoutId = 99L)
        testDispatcher.scheduler.advanceUntilIdle()
        viewModel.finishTest()
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isCompleted)
        assertEquals(HrvTestPhase.FINISHED, viewModel.uiState.value.phase)
        val slot = slot<ContentValues>()
        verify { mockWorkoutRepo.updateWorkoutSummary(99L, capture(slot)) }
        assertEquals("GUIDED_RAMP", slot.captured.getAsString(WorkoutSummariesDatabaseManager.WorkoutSummaries.METHOD))
        val expectedRampName = runCatching { application.getString(R.string.hrv_workout_name_ramp) }.getOrDefault("HRV Ramp Test (DFA α1)")
        verify { mockWorkoutRepo.updateWorkoutName(99L, expectedRampName) }
    }

    @Test
    fun testWarmupCompletionAndCooldownLapSplits_TST_TRK_072_10a() = runTest(testDispatcher) {
        com.atrainingtracker.trainingtracker.TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        val shadowApp = org.robolectric.Shadows.shadowOf(application)
        shadowApp.clearBroadcastIntents()

        val viewModel = HrvRampTestViewModel(application, banalRepository, testDispatcher)
        viewModel.evaluatePreFlightQuality(artifactRate = 1.0, hasRrStream = true, isSmoothed = false)
        viewModel.setWarmupDurationSec(2)
        viewModel.startProtocol(autoStartTimer = false)

        assertEquals(HrvTestPhase.WARMUP, viewModel.uiState.value.phase)
        assertTrue(shadowApp.broadcastIntents.none { it.action == com.atrainingtracker.trainingtracker.TrainingApplication.REQUEST_NEW_LAP })

        // Warmup Tick 1 (1s remaining)
        viewModel.processTick()
        assertTrue(shadowApp.broadcastIntents.none { it.action == com.atrainingtracker.trainingtracker.TrainingApplication.REQUEST_NEW_LAP })

        // Warmup Tick 2 (expires -> transitions to TESTING)
        viewModel.processTick()
        assertEquals(HrvTestPhase.TESTING, viewModel.uiState.value.phase)
        val lapIntentsWarmup = shadowApp.broadcastIntents.filter { it.action == com.atrainingtracker.trainingtracker.TrainingApplication.REQUEST_NEW_LAP }
        assertEquals(1, lapIntentsWarmup.size)
        assertEquals(application.packageName, lapIntentsWarmup.first().`package`)

        // Transition to Cooldown
        viewModel.transitionToCooldown()
        assertEquals(HrvTestPhase.COOLDOWN, viewModel.uiState.value.phase)
        val lapIntentsAfterCooldown = shadowApp.broadcastIntents.filter { it.action == com.atrainingtracker.trainingtracker.TrainingApplication.REQUEST_NEW_LAP }
        assertEquals(2, lapIntentsAfterCooldown.size)
    }

    @Test
    fun testCooldownTimerExpirationBroadcastsStopTracking_TST_TRK_072_10b() = runTest(testDispatcher) {
        com.atrainingtracker.trainingtracker.TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        val shadowApp = org.robolectric.Shadows.shadowOf(application)
        shadowApp.clearBroadcastIntents()

        val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        val viewModel = HrvRampTestViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            workoutRepository = mockWorkoutRepo,
            dispatcher = testDispatcher,
            ioDispatcher = testDispatcher
        )
        viewModel.evaluatePreFlightQuality(artifactRate = 1.0, hasRrStream = true, isSmoothed = false)
        viewModel.setWarmupDurationSec(0)
        viewModel.startProtocol(autoStartTimer = false)

        viewModel.transitionToCooldown()
        assertEquals(HrvTestPhase.COOLDOWN, viewModel.uiState.value.phase)
        assertTrue(shadowApp.broadcastIntents.none { it.action == com.atrainingtracker.trainingtracker.TrainingApplication.REQUEST_STOP_TRACKING })

        // Cooldown timer expires
        val cooldownSec = viewModel.uiState.value.stepRemainingSec
        for (i in 0 until cooldownSec) {
            viewModel.processTick()
        }
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(HrvTestPhase.FINISHED, viewModel.uiState.value.phase)
        assertTrue(viewModel.uiState.value.isCompleted)
        val stopIntents = shadowApp.broadcastIntents.filter { it.action == com.atrainingtracker.trainingtracker.TrainingApplication.REQUEST_STOP_TRACKING }
        assertEquals(1, stopIntents.size)
        assertEquals(application.packageName, stopIntents.first().`package`)
    }

    @Test
    fun testEarlyCompletionToCooldownRestartsTimerAndBroadcastsStopTracking_TST_TRK_072_10c() = runTest(testDispatcher) {
        com.atrainingtracker.trainingtracker.TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        val shadowApp = org.robolectric.Shadows.shadowOf(application)
        shadowApp.clearBroadcastIntents()

        val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        val viewModel = HrvRampTestViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            workoutRepository = mockWorkoutRepo,
            dispatcher = testDispatcher,
            ioDispatcher = testDispatcher
        )
        viewModel.evaluatePreFlightQuality(artifactRate = 1.0, hasRrStream = true, isSmoothed = false)
        viewModel.setWarmupDurationSec(0)
        viewModel.startProtocol(autoStartTimer = true)

        assertEquals(HrvTestPhase.TESTING, viewModel.uiState.value.phase)
        assertFalse(viewModel.uiState.value.earlyCompletionDetected)

        // 1. Trigger early completion by injecting alpha1 below cutoff for 60 seconds
        for (i in 1..60) {
            viewModel.processTick(injectedDfaA1 = 0.40)
        }
        assertEquals(HrvTestPhase.EARLY_COMPLETION, viewModel.uiState.value.phase)
        assertTrue(viewModel.uiState.value.earlyCompletionDetected)

        // 2. Transition to cooldown, which must restart timerJob
        viewModel.transitionToCooldown()
        assertEquals(HrvTestPhase.COOLDOWN, viewModel.uiState.value.phase)
        assertTrue(shadowApp.broadcastIntents.none { it.action == com.atrainingtracker.trainingtracker.TrainingApplication.REQUEST_STOP_TRACKING })

        val cooldownDuration = viewModel.uiState.value.stepRemainingSec
        assertTrue(cooldownDuration > 0)

        // 3. Advance virtual time past cooldown duration
        testDispatcher.scheduler.advanceTimeBy((cooldownDuration + 1) * 1000L)
        testDispatcher.scheduler.advanceUntilIdle()

        // 4. Verify completion and broadcast
        assertEquals(HrvTestPhase.FINISHED, viewModel.uiState.value.phase)
        assertTrue(viewModel.uiState.value.isCompleted)
        val stopIntents = shadowApp.broadcastIntents.filter { it.action == com.atrainingtracker.trainingtracker.TrainingApplication.REQUEST_STOP_TRACKING }
        assertEquals(1, stopIntents.size)
        assertEquals(application.packageName, stopIntents.first().`package`)
    }

    @Test
    fun testFinishTestBroadcastsStopTracking_TST_TRK_072_10b() = runTest(testDispatcher) {
        com.atrainingtracker.trainingtracker.TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        val shadowApp = org.robolectric.Shadows.shadowOf(application)
        shadowApp.clearBroadcastIntents()

        val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        val viewModel = HrvRampTestViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            workoutRepository = mockWorkoutRepo,
            dispatcher = testDispatcher,
            ioDispatcher = testDispatcher
        )
        viewModel.finishTest()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(HrvTestPhase.FINISHED, viewModel.uiState.value.phase)
        val stopIntents = shadowApp.broadcastIntents.filter { it.action == com.atrainingtracker.trainingtracker.TrainingApplication.REQUEST_STOP_TRACKING }
        assertEquals(1, stopIntents.size)
        assertEquals(application.packageName, stopIntents.first().`package`)
    }

    @Test
    fun testOfflineOrNotTrackingDoesNotBroadcast_TST_TRK_072_10b() = runTest(testDispatcher) {
        com.atrainingtracker.trainingtracker.TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        val shadowApp = org.robolectric.Shadows.shadowOf(application)
        shadowApp.clearBroadcastIntents()

        val viewModel = HrvRampTestViewModel(application, banalRepository, testDispatcher)
        viewModel.evaluatePreFlightQuality(artifactRate = 1.0, hasRrStream = true, isSmoothed = false)
        viewModel.setWarmupDurationSec(1)
        viewModel.startProtocol(autoStartTimer = false)

        // Warmup expires
        viewModel.processTick()
        assertEquals(HrvTestPhase.TESTING, viewModel.uiState.value.phase)
        assertTrue(shadowApp.broadcastIntents.none { it.action == com.atrainingtracker.trainingtracker.TrainingApplication.REQUEST_NEW_LAP })

        // Transition to cooldown
        viewModel.transitionToCooldown()
        assertTrue(shadowApp.broadcastIntents.none { it.action == com.atrainingtracker.trainingtracker.TrainingApplication.REQUEST_NEW_LAP })

        // Finish test
        viewModel.finishTest()
        assertTrue(shadowApp.broadcastIntents.none { it.action == com.atrainingtracker.trainingtracker.TrainingApplication.REQUEST_STOP_TRACKING })
    }

    @Test
    fun testLiveSpeedTelemetryIngestion_TST_TRK_072_4() = runTest(testDispatcher) {
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
        val sensorDataFlow = MutableStateFlow<List<FilteredSensorData<*>>>(emptyList())
        every { mockBanalRepo.allFilteredSensorData } returns sensorDataFlow

        val viewModel = HrvRampTestViewModel(
            application = application,
            banalServiceRepository = mockBanalRepo,
            dispatcher = testDispatcher
        )

        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(null, viewModel.uiState.value.currentSpeedKmh)

        // Ingest 5.0 m/s (5.0 * 3.6 = 18.0 km/h)
        val speedData = FilteredSensorData(
            SensorType.SPEED_mps,
            5.0,
            "5.0",
            "SpeedSensor",
            FilterType.INSTANTANEOUS,
            0.0
        )
        sensorDataFlow.value = listOf(speedData)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(18.0, viewModel.uiState.value.currentSpeedKmh!!, 0.001)
    }

    @Test
    fun testRampTestIgnoresPinnedPerDeviceHrvTelemetry_TST_HRV_050_4() = runTest(testDispatcher) {
        // REQ-HRV-050.4 / TST-HRV-050.4
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
        val sensorDataFlow = MutableStateFlow<List<FilteredSensorData<*>>>(emptyList())
        every { mockBanalRepo.allFilteredSensorData } returns sensorDataFlow

        val viewModel = HrvRampTestViewModel(
            application = application,
            banalServiceRepository = mockBanalRepo,
            dispatcher = testDispatcher
        )
        testDispatcher.scheduler.advanceUntilIdle()

        // Emit Best Sensor (deviceName = null) followed by pinned Verity Sense (deviceName != null)
        sensorDataFlow.value = listOf(
            FilteredSensorData(SensorType.HRV_DFA_A1, 0.82, "0.82", null, FilterType.INSTANTANEOUS, 1.0),
            FilteredSensorData(SensorType.HRV_ARTIFACT_RATE, 1.2, "1.2%", null, FilterType.INSTANTANEOUS, 1.0),
            FilteredSensorData(SensorType.HRV_DFA_A1, 1.45, "1.45", "Polar Verity Sense", FilterType.INSTANTANEOUS, 1.0),
            FilteredSensorData(SensorType.HRV_ARTIFACT_RATE, 18.0, "18.0%", "Polar Verity Sense", FilterType.INSTANTANEOUS, 1.0)
        )
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(0.82, viewModel.uiState.value.currentDfaA1!!, 0.001)
        assertEquals(1.2, viewModel.uiState.value.currentArtifactRate!!, 0.001)
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-CON-070.2")
    fun testPolarStreamingLease_scopedStrictlyToActiveRampPhasesAndReleasedOnIdleOrCleared_TST_CON_070_2() =
        runTest(testDispatcher) {
            com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarStreamingLifecycleCoordinator.resetForTesting()
            try {
                val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
                every { mockBanalRepo.allFilteredSensorData } returns MutableStateFlow(emptyList())
                val vm = HrvRampTestViewModel(
                    application = application,
                    banalServiceRepository = mockBanalRepo,
                    dispatcher = testDispatcher
                )
                assertFalse(
                    "CONFIG phase must hold zero consumer lease",
                    com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarStreamingLifecycleCoordinator.hasActiveLiveConsumer()
                )

                vm.evaluatePreFlightQuality(artifactRate = 1.5, hasRrStream = true, isSmoothed = false)
                vm.startProtocol(autoStartTimer = false)
                assertTrue(
                    "Active ramp phase must hold Polar consumer lease",
                    com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarStreamingLifecycleCoordinator.hasActiveLiveConsumer()
                )

                vm.transitionToCooldown()
                assertTrue(
                    "COOLDOWN phase must retain Polar consumer lease",
                    com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarStreamingLifecycleCoordinator.hasActiveLiveConsumer()
                )

                vm.finishTest()
                assertFalse(
                    "FINISHED phase must release Polar consumer lease",
                    com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarStreamingLifecycleCoordinator.hasActiveLiveConsumer()
                )

                vm.cancelTest()
                vm.evaluatePreFlightQuality(artifactRate = 1.5, hasRrStream = true, isSmoothed = false)
                vm.startProtocol(autoStartTimer = false)
                assertTrue(
                    com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarStreamingLifecycleCoordinator.hasActiveLiveConsumer()
                )
                vm.cancelTest()
                assertFalse(
                    "cancelTest() returning to CONFIG must release Polar consumer lease",
                    com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarStreamingLifecycleCoordinator.hasActiveLiveConsumer()
                )

                vm.startProtocol(autoStartTimer = false)
                assertTrue(
                    com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarStreamingLifecycleCoordinator.hasActiveLiveConsumer()
                )
                HrvRampTestViewModel::class.java
                    .getDeclaredMethod("onCleared")
                    .apply { isAccessible = true }
                    .invoke(vm)
                assertFalse(
                    "onCleared() must unconditionally release Polar consumer lease",
                    com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarStreamingLifecycleCoordinator.hasActiveLiveConsumer()
                )
            } finally {
                com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarStreamingLifecycleCoordinator.resetForTesting()
            }
        }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-STB-054.1")
    fun testOnCleared_unbindsBANALServiceRepositoryBalancedRefCount() = runTest(testDispatcher) {
        val refField = BANALServiceRepository::class.java
            .getDeclaredField("bindReferenceCount").apply { isAccessible = true }
        val before = refField.getInt(banalRepository)

        val vm = HrvRampTestViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            dispatcher = testDispatcher
        )
        assertEquals(before + 1, refField.getInt(banalRepository))

        HrvRampTestViewModel::class.java
            .getDeclaredMethod("onCleared")
            .apply { isAccessible = true }
            .invoke(vm)
        assertEquals("HrvRampTestViewModel.onCleared() must unbind BANALServiceRepository", before, refField.getInt(banalRepository))
    }

    @Test
    @Tst("TST-STB-059.1")
    fun testRunningRampSlopePhysics_uses025KmhPerMinAndTagsRunningGoal() = runTest(testDispatcher) {
        val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        val viewModel = HrvRampTestViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            dispatcher = testDispatcher,
            workoutRepository = mockWorkoutRepo,
            ioDispatcher = testDispatcher
        )

        viewModel.evaluatePreFlightQuality(artifactRate = 1.0, hasRrStream = true, isSmoothed = false)
        viewModel.setSport(HrvTestSport.RUNNING)
        viewModel.setProtocolType(HrvTestProtocolType.GUIDED_RAMP)
        viewModel.setWarmupDurationSec(0)

        viewModel.startProtocol(autoStartTimer = false)
        assertEquals(8.0, viewModel.uiState.value.targetIntensity, 0.001)

        for (i in 1..60) {
            viewModel.processTick()
        }
        assertEquals(8.25, viewModel.uiState.value.targetIntensity, 0.001)

        for (i in 1..60) {
            viewModel.processTick()
        }
        assertEquals(8.50, viewModel.uiState.value.targetIntensity, 0.001)

        viewModel.tagActiveWorkoutWithProtocol(targetWorkoutId = 77L)
        testDispatcher.scheduler.advanceUntilIdle()

        val slot = slot<ContentValues>()
        verify { mockWorkoutRepo.updateWorkoutSummary(77L, capture(slot)) }
        assertEquals("GUIDED_RAMP", slot.captured.getAsString(WorkoutSummariesDatabaseManager.WorkoutSummaries.METHOD))
        assertEquals("rampSlopeKmhPerMin=0.25", slot.captured.getAsString(WorkoutSummariesDatabaseManager.WorkoutSummaries.GOAL))
    }

    @Test
    @Tst("TST-STB-059.1")
    fun testTaggingOffloadedToIoDispatcher_andTerminalStopSurvivesImmediateOnCleared() = runTest(testDispatcher) {
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        val shadowApp = org.robolectric.Shadows.shadowOf(application)
        shadowApp.clearBroadcastIntents()

        val ioTestDispatcher = StandardTestDispatcher(TestCoroutineScheduler())
        val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        val events = mutableListOf<String>()
        every { mockWorkoutRepo.updateWorkoutSummary(any<Long>(), any<ContentValues>()) } answers {
            events.add("db_summary")
            1
        }
        every { mockWorkoutRepo.updateWorkoutName(any<Long>(), any<String>()) } answers {
            events.add("db_name")
        }

        val viewModel = HrvRampTestViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            dispatcher = testDispatcher,
            workoutRepository = mockWorkoutRepo,
            ioDispatcher = ioTestDispatcher
        )

        // Periodic tagging must not run on Main/testDispatcher until ioTestDispatcher advances
        viewModel.tagActiveWorkoutWithProtocol(targetWorkoutId = 123L, isTerminal = false)
        testDispatcher.scheduler.runCurrent()
        assertEquals(0, events.size)
        assertFalse(viewModel.isWorkoutTagged)

        // Advance IO dispatcher -> executes DB writes off-Main
        ioTestDispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf("db_summary", "db_name"), events)
        assertTrue(viewModel.isWorkoutTagged)

        // Terminal tagging + stop callback must survive immediate onCleared() (NonCancellable)
        val callbackOrder = mutableListOf<String>()
        events.clear()
        viewModel.tagActiveWorkoutWithProtocol(
            targetWorkoutId = 123L,
            isTerminal = true,
            onComplete = { callbackOrder.add("stop_after_db:${events.size}") }
        )
        HrvRampTestViewModel::class.java
            .getDeclaredMethod("onCleared")
            .apply { isAccessible = true }
            .invoke(viewModel)

        ioTestDispatcher.scheduler.advanceUntilIdle()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf("db_summary", "db_name"), events)
        assertEquals(listOf("stop_after_db:2"), callbackOrder)
    }

    @Test
    @Tst("TST-STB-059.2")
    fun testOnCleared_cancelsTuningJob_andPreFlightBlocksSmoothedStreams() = runTest(testDispatcher) {
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
        val sensorDataFlow = MutableStateFlow<List<FilteredSensorData<*>>>(emptyList())
        val listenerSlot = slot<RrBeatListener>()
        every { mockBanalRepo.allFilteredSensorData } returns sensorDataFlow
        every { mockBanalRepo.addRrBeatListener(capture(listenerSlot)) } returns Unit
        every { mockBanalRepo.resolveHrvDeviceStatus(null) } returns BANALServiceRepository.HrvDeviceStatus(
            signalQualityStatus = HrvSignalQualityStatus.SMOOTHED_STREAM,
            artifactRatePercent = 0.5
        )

        val t2Flow = MutableStateFlow(0.50f)
        val mockTuningStore = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockTuningStore.dfaA1ThresholdT2Flow } returns t2Flow

        val viewModel = HrvRampTestViewModel(
            application = application,
            banalServiceRepository = mockBanalRepo,
            dispatcher = testDispatcher,
            tuningPreferencesDataStore = mockTuningStore,
            ioDispatcher = testDispatcher
        )
        testDispatcher.scheduler.advanceUntilIdle()

        // 1. Live resolveHrvDeviceStatus(SMOOTHED_STREAM) must block CONFIG start even with low artifact rate
        sensorDataFlow.value = listOf(
            FilteredSensorData(SensorType.HR, 65, "65", "Strap", FilterType.INSTANTANEOUS, 1.0),
            FilteredSensorData(SensorType.HRV_ARTIFACT_RATE, 0.5, "0.5%", null, FilterType.INSTANTANEOUS, 1.0)
        )
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(SensorQualityTier.UNSUITABLE, viewModel.uiState.value.sensorQualityTier)
        assertFalse(viewModel.uiState.value.canStartTest)
        assertEquals(R.string.hrv_test_preflight_fail, viewModel.uiState.value.preFlightMessageResId)

        // 2. When service status is VALID, >= 30 flat quantized RR beats must still trigger local HrvSignalQualityAnalyzer block
        every { mockBanalRepo.resolveHrvDeviceStatus(null) } returns BANALServiceRepository.HrvDeviceStatus(
            signalQualityStatus = HrvSignalQualityStatus.VALID,
            artifactRatePercent = 0.0
        )
        for (i in 0 until 35) {
            listenerSlot.captured.onRrBeat(
                RrBeatEvent(
                    beatTimestampMs = 1_000L + i * 800L,
                    rrMs = 800.0,
                    rawCounter = i,
                    protocol = ProtocolType.BLE
                )
            )
        }
        assertEquals(SensorQualityTier.UNSUITABLE, viewModel.uiState.value.sensorQualityTier)
        assertFalse(viewModel.uiState.value.canStartTest)

        // 3. tuningJob updates dfaA1ThresholdT2 before onCleared(), and stops after onCleared()
        t2Flow.value = 0.58f
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(0.58f, viewModel.dfaA1ThresholdT2, 0.001f)

        HrvRampTestViewModel::class.java
            .getDeclaredMethod("onCleared")
            .apply { isAccessible = true }
            .invoke(viewModel)

        t2Flow.value = 0.42f
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(0.58f, viewModel.dfaA1ThresholdT2, 0.001f)
    }

    @Test
    @Tst("TST-STB-059.3")
    fun testCancelTestStopsTrackingClearsBufferAndTagEpoch_andDisconnectClearsStaleTelemetry() = runTest(testDispatcher) {
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        val shadowApp = org.robolectric.Shadows.shadowOf(application)
        shadowApp.clearBroadcastIntents()

        val ioTestDispatcher = StandardTestDispatcher(TestCoroutineScheduler())
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
        val sensorDataFlow = MutableStateFlow<List<FilteredSensorData<*>>>(emptyList())
        val listenerSlot = slot<RrBeatListener>()
        every { mockBanalRepo.allFilteredSensorData } returns sensorDataFlow
        every { mockBanalRepo.addRrBeatListener(capture(listenerSlot)) } returns Unit
        every { mockBanalRepo.resolveHrvDeviceStatus(null) } returns BANALServiceRepository.HrvDeviceStatus(
            signalQualityStatus = HrvSignalQualityStatus.VALID,
            artifactRatePercent = 0.5
        )
        val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)

        val viewModel = HrvRampTestViewModel(
            application = application,
            banalServiceRepository = mockBanalRepo,
            dispatcher = testDispatcher,
            workoutRepository = mockWorkoutRepo,
            ioDispatcher = ioTestDispatcher
        )
        testDispatcher.scheduler.advanceUntilIdle()

        // Concurrent multi-thread beat bursts must stay bounded <= 180 with zero exceptions
        val errorRef = AtomicReference<Throwable?>(null)
        val threads = 4
        val latch = CountDownLatch(threads)
        val executor = Executors.newFixedThreadPool(threads)
        try {
            for (t in 0 until threads) {
                executor.execute {
                    try {
                        for (i in 0 until 80) {
                            val rr = 780.0 + ((t * 7 + i * 13) % 45)
                            listenerSlot.captured.onRrBeat(
                                RrBeatEvent(
                                    beatTimestampMs = 1_000L + (t * 80 + i) * 800L,
                                    rrMs = rr,
                                    rawCounter = t * 80 + i,
                                    protocol = ProtocolType.BLE
                                )
                            )
                        }
                    } catch (e: Throwable) {
                        errorRef.compareAndSet(null, e)
                    } finally {
                        latch.countDown()
                    }
                }
            }
            assertTrue(latch.await(10, TimeUnit.SECONDS))
        } finally {
            executor.shutdownNow()
        }
        assertEquals(null, errorRef.get())
        assertEquals(180, viewModel.bufferedBeatCountForTesting())

        // Start active test, queue in-flight periodic tag, then cancelTest() before IO completes
        viewModel.evaluatePreFlightQuality(artifactRate = 1.0, hasRrStream = true, isSmoothed = false)
        viewModel.setWarmupDurationSec(0)
        viewModel.startProtocol(autoStartTimer = false)
        viewModel.tagActiveWorkoutWithProtocol(targetWorkoutId = 55L, isTerminal = false)
        viewModel.processTick()

        viewModel.cancelTest()
        ioTestDispatcher.scheduler.advanceUntilIdle()

        // Active cancel must stop tracking, clear buffer, discard stale epoch tag, reset counters, and preserve canStartTest
        assertEquals(HrvTestPhase.CONFIG, viewModel.uiState.value.phase)
        assertEquals(0, viewModel.bufferedBeatCountForTesting())
        assertFalse("Stale tag job finishing after cancelTest() must not set isWorkoutTagged", viewModel.isWorkoutTagged)
        assertEquals(0, viewModel.uiState.value.totalElapsedSec)
        assertTrue("cancelTest() must preserve sensor readiness for immediate restart (TST-CON-070.2)", viewModel.uiState.value.canStartTest)
        val stopIntents = shadowApp.broadcastIntents.filter { it.action == TrainingApplication.REQUEST_STOP_TRACKING }
        assertEquals(1, stopIntents.size)

        // Emit live telemetry, then disconnect (emptyList) -> all stale telemetry must clear to null & revert CONFIG to UNSUITABLE
        sensorDataFlow.value = listOf(
            FilteredSensorData(SensorType.HR, 145, "145", "Strap", FilterType.INSTANTANEOUS, 1.0),
            FilteredSensorData(SensorType.POWER, 220.0, "220", "PM", FilterType.INSTANTANEOUS, 1.0),
            FilteredSensorData(SensorType.SPEED_mps, 5.0, "5.0", "GPS", FilterType.INSTANTANEOUS, 1.0),
            FilteredSensorData(SensorType.HRV_DFA_A1, 0.72, "0.72", null, FilterType.INSTANTANEOUS, 1.0),
            FilteredSensorData(SensorType.HRV_ARTIFACT_RATE, 1.0, "1.0%", null, FilterType.INSTANTANEOUS, 1.0)
        )
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(145, viewModel.uiState.value.currentHr)
        assertEquals(5.0, viewModel.uiState.value.currentSpeedMps!!, 0.001)
        assertEquals(18.0, viewModel.uiState.value.currentSpeedKmh!!, 0.001)

        sensorDataFlow.value = emptyList()
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(null, viewModel.uiState.value.currentHr)
        assertEquals(null, viewModel.uiState.value.currentPower)
        assertEquals(null, viewModel.uiState.value.currentSpeedMps)
        assertEquals(null, viewModel.uiState.value.currentSpeedKmh)
        assertEquals(null, viewModel.uiState.value.currentDfaA1)
        assertEquals(null, viewModel.uiState.value.currentArtifactRate)
        assertEquals(SensorQualityTier.UNSUITABLE, viewModel.uiState.value.sensorQualityTier)
        assertFalse(viewModel.uiState.value.canStartTest)
    }
}
