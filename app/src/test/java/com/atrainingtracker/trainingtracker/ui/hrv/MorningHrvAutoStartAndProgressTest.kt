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

import com.atrainingtracker.trainingtracker.testing.Tst

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.devices.ProtocolType
import com.atrainingtracker.banalservice.devices.RrBeatEvent
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.filters.FilteredSensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDatabaseManager
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDbHelper
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

private const val ONE_SEC_MS = 1_000L
private const val FLOAT_EPSILON = 1e-4f
private const val BASE_RR_MS = 960.0
private const val RR_STEP_MS = 14.0
private const val RR_MODULO = 4

/**
 * Unit tests verifying `ATT-10096` Morning HRV one-shot auto-start on `RR_READY`, Pure Wellness
 * guard (including `Rule 82` async DataStore hydration), editable Posture & Duration during
 * `STABILIZING`, unified continuous progress segment geometry, and live extension ETA (`~Xs`)
 * (`REQ-PER-032.1`, `REQ-PER-032.2`, `REQ-PER-032.4`, `REQ-HRV-052.1`, `REQ-HRV-052.2`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MorningHrvAutoStartAndProgressTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var application: Application
    private lateinit var hrvRepository: HrvReadinessRepository
    private lateinit var banalRepository: BANALServiceRepository
    private lateinit var dataStoreScope: CoroutineScope
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        application = ApplicationProvider.getApplicationContext()
        val prefs = application.getSharedPreferences("test_prefs_autostart", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        TrainingApplication.setSharedPreferencesForTesting(prefs)

        application.deleteDatabase(HrvReadinessDbHelper.DB_NAME)
        HrvReadinessDatabaseManager.resetForTesting(null)
        HrvReadinessRepository.resetForTesting(null)
        TuningPreferencesDataStore.setInstanceForTesting(null)

        val dbManager = HrvReadinessDatabaseManager.getInstance(application)
        hrvRepository = HrvReadinessRepository(dbManager, testDispatcher)
        HrvReadinessRepository.resetForTesting(hrvRepository)
        BANALServiceRepository.resetForTesting(null)
        banalRepository = BANALServiceRepository.getInstance(application)

        dataStoreScope = CoroutineScope(testDispatcher + SupervisorJob())
        val rawDataStore = PreferenceDataStoreFactory.create(
            scope = dataStoreScope,
            produceFile = { File(tempFolder.root, "autostart_tuning_${UUID.randomUUID()}.preferences_pb") }
        )
        TuningPreferencesDataStore.setInstanceForTesting(
            TuningPreferencesDataStore.createForTesting(
                context = application,
                testScope = dataStoreScope,
                dataStoreOverride = rawDataStore
            )
        )
    }

    @After
    fun tearDown() {
        BANALServiceRepository.resetForTesting(null)
        TuningPreferencesDataStore.setInstanceForTesting(null)
        dataStoreScope.cancel()
        Dispatchers.resetMain()
        application.deleteDatabase(HrvReadinessDbHelper.DB_NAME)
        HrvReadinessDatabaseManager.resetForTesting(null)
        HrvReadinessRepository.resetForTesting(null)
    }

    private fun createViewModel(
        banalRepo: BANALServiceRepository = banalRepository
    ): MorningHrvCheckViewModel = MorningHrvCheckViewModel(
        application = application,
        banalServiceRepository = banalRepo,
        hrvReadinessRepository = hrvRepository,
        dispatcher = testDispatcher,
        ioDispatcher = testDispatcher
    )

    @Test
    @Tst("TST-UI-2826.1")
    fun testAutoStart_onFirstValidRrBeatInFullHrvMode_transitionsDirectlyToStabilizing_TST_PER_040_1() =
        runTest(testDispatcher) {
            val harness = createMockBanalSensorHarness(
                initialSensors = setOf(SensorType.HR),
                initialData = listOf(
                    FilteredSensorData(SensorType.HR, 58, "58", null, FilterType.INSTANTANEOUS, 1.0)
                )
            )
            val vm = createViewModel(banalRepo = harness.repository)
            advanceUntilIdle()

            // HR connected without RR must stay READY
            assertEquals(MorningHrvSensorReadiness.HR_CONNECTED_NO_RR, vm.uiState.value.sensorReadiness)
            assertEquals(MorningHrvPhase.READY, vm.uiState.value.phase)

            // Gap or invalid RR beat must NOT auto-start
            vm.handleRrBeat(RrBeatEvent(1_000L, 950.0, 1, ProtocolType.BLE, artifactFlag = RrBeatEvent.ARTIFACT_GAP))
            vm.handleRrBeat(RrBeatEvent(1_500L, 0.0, 2, ProtocolType.BLE))
            assertEquals(MorningHrvPhase.READY, vm.uiState.value.phase)

            // First valid RR beat triggers one-shot auto-start straight into STABILIZING without manual Start tap
            vm.handleRrBeat(RrBeatEvent(2_000L, 960.0, 3, ProtocolType.BLE))
            assertEquals(MorningHrvPhase.STABILIZING, vm.uiState.value.phase)
            assertEquals(MorningHrvCheckViewModel.DEFAULT_STABILIZATION_SEC, vm.uiState.value.remainingSec)
            assertEquals(75, vm.uiState.value.unifiedRemainingSec)
            vm.cancelMeasurement()
        }

    @Test
    @Tst("TST-UI-2826.1")
    fun testAutoStart_firesOnlyOnce_afterCancelDiscardOrCompletionRequiresManualStart_TST_PER_040_1() =
        runTest(testDispatcher) {
            // 1. After Cancel, subsequent RR beats must NOT auto-start
            val vm1 = createViewModel()
            advanceUntilIdle()
            vm1.handleRrBeat(RrBeatEvent(1_000L, 950.0, 1, ProtocolType.BLE))
            assertEquals(MorningHrvPhase.STABILIZING, vm1.uiState.value.phase)

            vm1.cancelMeasurement()
            assertEquals(MorningHrvPhase.READY, vm1.uiState.value.phase)

            vm1.handleRrBeat(RrBeatEvent(2_000L, 960.0, 2, ProtocolType.BLE))
            vm1.handleRrBeat(RrBeatEvent(3_000L, 955.0, 3, ProtocolType.BLE))
            assertEquals("Post-cancel RR beats must not auto-start", MorningHrvPhase.READY, vm1.uiState.value.phase)

            vm1.startMeasurement()
            assertEquals("Manual start must still work after cancel", MorningHrvPhase.STABILIZING, vm1.uiState.value.phase)
            vm1.cancelMeasurement()

            // 2. After Completion & Discard, subsequent RR beats must NOT auto-start
            val vm2 = createViewModel()
            advanceUntilIdle()
            vm2.setStabilizationDurationSec(1)
            vm2.setDurationSec(2)
            vm2.handleRrBeat(RrBeatEvent(1_000L, 950.0, 1, ProtocolType.BLE))
            assertEquals(MorningHrvPhase.STABILIZING, vm2.uiState.value.phase)

            advanceTimeBy(ONE_SEC_MS)
            runCurrent()
            assertEquals(MorningHrvPhase.MEASURING, vm2.uiState.value.phase)

            var ts = 2_000L
            for (i in 0 until 35) {
                val rr = BASE_RR_MS + (i % RR_MODULO) * RR_STEP_MS
                ts += rr.toLong()
                vm2.handleRrBeat(RrBeatEvent(ts, rr, i, ProtocolType.BLE))
            }
            advanceTimeBy(2_500L)
            advanceUntilIdle()
            assertEquals(MorningHrvPhase.COMPLETED, vm2.uiState.value.phase)

            // Beats during COMPLETED must not auto-restart
            vm2.handleRrBeat(RrBeatEvent(ts + 1_000L, 960.0, 99, ProtocolType.BLE))
            assertEquals(MorningHrvPhase.COMPLETED, vm2.uiState.value.phase)

            // Discard returns to READY; arriving beats must NOT auto-start
            vm2.discardReading()
            advanceUntilIdle()
            assertEquals(MorningHrvPhase.READY, vm2.uiState.value.phase)
            vm2.handleRrBeat(RrBeatEvent(ts + 2_000L, 960.0, 100, ProtocolType.BLE))
            assertEquals("Post-discard RR beats must not auto-start", MorningHrvPhase.READY, vm2.uiState.value.phase)

            vm2.startMeasurement()
            assertEquals(MorningHrvPhase.STABILIZING, vm2.uiState.value.phase)
            vm2.cancelMeasurement()
        }

    @Test
    @Tst("TST-UI-2826.1")
    fun testPureWellnessMode_neverAutoStartsEvenWithDelayedDataStoreHydration_andForceFullHrvOverrides_TST_HRV_052() =
        runTest(testDispatcher) {
            val delayedConfigFlow = MutableSharedFlow<TuningConfig>(replay = 1)
            val mockStore = mockk<TuningPreferencesDataStore>(relaxed = true)
            every { mockStore.tuningConfigFlow } returns delayedConfigFlow
            TuningPreferencesDataStore.setInstanceForTesting(mockStore)

            val vm = createViewModel()
            runCurrent()

            // Beat arrives BEFORE DataStore config emits -> must wait (Rule 82: no synthetic-default auto-start!)
            vm.handleRrBeat(RrBeatEvent(1_000L, 960.0, 1, ProtocolType.BLE))
            assertEquals(
                "Must wait for DataStore hydration before auto-starting so Pure Wellness is never bypassed",
                MorningHrvPhase.READY,
                vm.uiState.value.phase
            )

            // DataStore emits Pure Wellness configuration -> must remain READY
            delayedConfigFlow.emit(
                TuningConfig(
                    enableMorningSleepAndWellness = true,
                    showMorningCheckOnStartScreen = false
                )
            )
            runCurrent()
            assertTrue(vm.uiState.value.isPureWellnessMode)
            assertEquals(MorningHrvPhase.READY, vm.uiState.value.phase)

            // Additional RR beats in Pure Wellness mode must NEVER auto-start
            vm.handleRrBeat(RrBeatEvent(2_000L, 955.0, 2, ProtocolType.BLE))
            vm.handleRrBeat(RrBeatEvent(3_000L, 965.0, 3, ProtocolType.BLE))
            assertEquals(MorningHrvPhase.READY, vm.uiState.value.phase)

            // Route-level forceFullHrv = true (Athlete Profile -> HRV tab) overrides Pure Wellness & auto-starts!
            vm.setForceFullHrv(true)
            assertEquals(MorningHrvPhase.STABILIZING, vm.uiState.value.phase)
            vm.cancelMeasurement()
        }

    @Test
    @Tst("TST-UI-2826.1")
    fun testDelayedFullHrvConfigHydration_autoStartsImmediatelyWhenRrAlreadyReady_TST_PER_040_1() =
        runTest(testDispatcher) {
            val delayedConfigFlow = MutableSharedFlow<TuningConfig>(replay = 1)
            val mockStore = mockk<TuningPreferencesDataStore>(relaxed = true)
            every { mockStore.tuningConfigFlow } returns delayedConfigFlow
            TuningPreferencesDataStore.setInstanceForTesting(mockStore)

            val vm = createViewModel()
            runCurrent()

            // RR beat arrives before DataStore emits
            vm.handleRrBeat(RrBeatEvent(1_000L, 960.0, 1, ProtocolType.BLE))
            assertEquals(MorningHrvPhase.READY, vm.uiState.value.phase)

            // Full HRV config hydrates -> immediately auto-starts into STABILIZING
            delayedConfigFlow.emit(
                TuningConfig(
                    enableMorningSleepAndWellness = true,
                    showMorningCheckOnStartScreen = true
                )
            )
            runCurrent()
            assertEquals(MorningHrvPhase.STABILIZING, vm.uiState.value.phase)
            vm.cancelMeasurement()
        }

    @Test
    @Tst("TST-UI-2826.1")
    fun testEditablePostureAndDurationDuringStabilizing_updatesCountdownAndRatioWithoutReset_andLocksInMeasuring_TST_PER_040_1() =
        runTest(testDispatcher) {
            val vm = createViewModel()
            advanceUntilIdle()

            // Auto-starts with default SUPINE, 15s stabilization, 60s duration -> unified 75s
            vm.handleRrBeat(RrBeatEvent(1_000L, 960.0, 1, ProtocolType.BLE))
            assertEquals(MorningHrvPhase.STABILIZING, vm.uiState.value.phase)
            assertEquals(75, vm.uiState.value.unifiedRemainingSec)

            // Advance 5 seconds into stabilization -> remainingSec = 10, unified = 70s
            advanceTimeBy(5 * ONE_SEC_MS)
            runCurrent()
            assertEquals(MorningHrvPhase.STABILIZING, vm.uiState.value.phase)
            assertEquals(10, vm.uiState.value.remainingSec)
            assertEquals(70, vm.uiState.value.unifiedRemainingSec)

            val beforeSwitchSegments = computeUnifiedProgressSegments(vm.uiState.value)
            assertEquals(15f / 75f, beforeSwitchSegments.stabilizationCapacityFraction, FLOAT_EPSILON)
            assertEquals(5f / 75f, beforeSwitchSegments.stabilizationFilledFraction, FLOAT_EPSILON)

            // Change posture & duration during STABILIZING
            vm.setPosture(HrvPosture.SEATED)
            vm.setDurationSec(MorningHrvCheckViewModel.DURATION_EXTENDED_SEC)

            val afterSwitch = vm.uiState.value
            assertEquals(HrvPosture.SEATED, afterSwitch.posture)
            assertEquals("SEATED", TrainingApplication.getLastHrvPosture())
            assertEquals(120, afterSwitch.durationSec)
            assertEquals("Changing duration must NOT reset stabilization", 10, afterSwitch.remainingSec)
            assertEquals("Unified countdown must immediately reflect 10 + 120 = 130s", 130, afterSwitch.unifiedRemainingSec)

            val afterSwitchSegments = computeUnifiedProgressSegments(afterSwitch)
            assertEquals(15f / 135f, afterSwitchSegments.stabilizationCapacityFraction, FLOAT_EPSILON)
            assertEquals(120f / 135f, afterSwitchSegments.measurementCapacityFraction, FLOAT_EPSILON)
            assertEquals(5f / 135f, afterSwitchSegments.stabilizationFilledFraction, FLOAT_EPSILON)

            // Finish remaining 10s of stabilization -> seamlessly enters MEASURING at 120s
            advanceTimeBy(10 * ONE_SEC_MS)
            runCurrent()
            assertEquals(MorningHrvPhase.MEASURING, vm.uiState.value.phase)
            assertEquals(120, vm.uiState.value.remainingSec)
            assertEquals(120, vm.uiState.value.unifiedRemainingSec)

            // Once MEASURING begins, posture & duration lock
            vm.setPosture(HrvPosture.STANDING)
            vm.setDurationSec(MorningHrvCheckViewModel.DURATION_STANDARD_SEC)
            assertEquals(HrvPosture.SEATED, vm.uiState.value.posture)
            assertEquals(120, vm.uiState.value.durationSec)
            vm.cancelMeasurement()
        }

    @Test
    @Tst("TST-UI-2826.1")
    fun testComputeUnifiedProgressSegments_continuousAcrossStabilizingMeasuringExtending_TST_PER_040_1() {
        // End of STABILIZING (remainingSec = 1) -> 14/75 filled
        val stabEnd = computeUnifiedProgressSegments(
            MorningHrvUiState(
                phase = MorningHrvPhase.STABILIZING,
                stabilizationDurationSec = 15,
                durationSec = 60,
                remainingSec = 1
            )
        )
        assertEquals(14f / 75f, stabEnd.stabilizationFilledFraction, FLOAT_EPSILON)
        assertEquals(0f, stabEnd.measurementFilledFraction, FLOAT_EPSILON)
        assertEquals(14f / 75f, stabEnd.totalFilledFraction, FLOAT_EPSILON)

        // Start of MEASURING (remainingSec = 60) -> 15/75 filled (zero reset!)
        val measStart = computeUnifiedProgressSegments(
            MorningHrvUiState(
                phase = MorningHrvPhase.MEASURING,
                stabilizationDurationSec = 15,
                durationSec = 60,
                remainingSec = 60
            )
        )
        assertEquals(15f / 75f, measStart.stabilizationFilledFraction, FLOAT_EPSILON)
        assertEquals(0f, measStart.measurementFilledFraction, FLOAT_EPSILON)
        assertEquals(15f / 75f, measStart.totalFilledFraction, FLOAT_EPSILON)
        assertTrue(measStart.totalFilledFraction > stabEnd.totalFilledFraction)

        // Mid MEASURING (remainingSec = 30) -> 15/75 stab + 30/75 meas = 45/75 = 0.60
        val measMid = computeUnifiedProgressSegments(
            MorningHrvUiState(
                phase = MorningHrvPhase.MEASURING,
                stabilizationDurationSec = 15,
                durationSec = 60,
                remainingSec = 30
            )
        )
        assertEquals(15f / 75f, measMid.stabilizationFilledFraction, FLOAT_EPSILON)
        assertEquals(30f / 75f, measMid.measurementFilledFraction, FLOAT_EPSILON)
        assertEquals(45f / 75f, measMid.totalFilledFraction, FLOAT_EPSILON)

        // EXTENDING (extElapsed = 10, estRemaining = 18 -> extPlanned = 28, totalSpan = 103)
        val extending = computeUnifiedProgressSegments(
            MorningHrvUiState(
                phase = MorningHrvPhase.EXTENDING,
                stabilizationDurationSec = 15,
                durationSec = 60,
                extensionElapsedSec = 10,
                estimatedExtensionRemainingSec = 18,
                maxExtensionSec = 60
            )
        )
        assertEquals(15f / 103f, extending.stabilizationFilledFraction, FLOAT_EPSILON)
        assertEquals(60f / 103f, extending.measurementFilledFraction, FLOAT_EPSILON)
        assertEquals(10f / 103f, extending.extensionFilledFraction, FLOAT_EPSILON)
        assertEquals(28f / 103f, extending.extensionCapacityFraction, FLOAT_EPSILON)
        assertEquals(85f / 103f, extending.totalFilledFraction, FLOAT_EPSILON)

        // EXTENDING capped at maxExtensionSec (extElapsed = 20, estRemaining = 40 -> extPlanned = 60, totalSpan = 135)
        val cappedExtending = computeUnifiedProgressSegments(
            MorningHrvUiState(
                phase = MorningHrvPhase.EXTENDING,
                stabilizationDurationSec = 15,
                durationSec = 60,
                extensionElapsedSec = 20,
                estimatedExtensionRemainingSec = 40,
                maxExtensionSec = 60
            )
        )
        assertEquals(60f / 135f, cappedExtending.extensionCapacityFraction, FLOAT_EPSILON)
        assertEquals(20f / 135f, cappedExtending.extensionFilledFraction, FLOAT_EPSILON)
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testComputeEstimatedExtensionRemainingSec_exactFormulaFallbackAndCap_TST_PER_040_4() {
        // A = 3, N = 58 -> N_target = 76, delta = 18; HR = 60 bpm (1.0 bps) -> 18s
        assertEquals(
            18,
            computeEstimatedExtensionRemainingSec(
                beatCount = 58,
                artifactCount = 3,
                currentHeartRateBpm = 60,
                elapsedMeasuringSec = 60,
                extensionElapsedSec = 0,
                maxExtensionSec = 60
            )
        )

        // Slower HR = 48 bpm (0.8 bps) -> ceil(18 / 0.8) = ceil(22.5) = 23s
        assertEquals(
            23,
            computeEstimatedExtensionRemainingSec(
                beatCount = 58,
                artifactCount = 3,
                currentHeartRateBpm = 48,
                elapsedMeasuringSec = 60,
                extensionElapsedSec = 0,
                maxExtensionSec = 60
            )
        )

        // Null HR fallback -> bps = N / elapsedMeasuringSec = 58 / 60 -> ceil(18 / 0.9667) = 19s
        assertEquals(
            19,
            computeEstimatedExtensionRemainingSec(
                beatCount = 58,
                artifactCount = 3,
                currentHeartRateBpm = null,
                elapsedMeasuringSec = 60,
                extensionElapsedSec = 0,
                maxExtensionSec = 60
            )
        )

        // Capped at maxExtensionSec - extensionElapsedSec: A = 5, N = 60 -> delta = 66, cap = 60
        assertEquals(
            60,
            computeEstimatedExtensionRemainingSec(
                beatCount = 60,
                artifactCount = 5,
                currentHeartRateBpm = 60,
                elapsedMeasuringSec = 60,
                extensionElapsedSec = 0,
                maxExtensionSec = 60
            )
        )
        // After 20s elapsed, remaining cap = 40s (delta = 46 > 40)
        assertEquals(
            40,
            computeEstimatedExtensionRemainingSec(
                beatCount = 80,
                artifactCount = 5,
                currentHeartRateBpm = 60,
                elapsedMeasuringSec = 80,
                extensionElapsedSec = 20,
                maxExtensionSec = 60
            )
        )

        // Already reached N_target -> 0s
        assertEquals(
            0,
            computeEstimatedExtensionRemainingSec(
                beatCount = 76,
                artifactCount = 3,
                currentHeartRateBpm = 60,
                elapsedMeasuringSec = 78,
                extensionElapsedSec = 18,
                maxExtensionSec = 60
            )
        )
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testExtendingLiveEta_updatesAt1HzAndClearsOnCompletion_TST_PER_040_4() =
        runTest(testDispatcher) {
            val vm = createViewModel()
            advanceUntilIdle()
            vm.setStabilizationDurationSec(1)
            vm.setDurationSec(MorningHrvCheckViewModel.DURATION_STANDARD_SEC)
            vm.handleRrBeat(RrBeatEvent(500L, BASE_RR_MS, 0, ProtocolType.BLE))
            advanceTimeBy(ONE_SEC_MS)
            runCurrent()
            assertEquals(MorningHrvPhase.MEASURING, vm.uiState.value.phase)

            // 58 beats with 3 gap beats -> 3/58 = 5.17% > 5.0% -> enters EXTENDING with N_target = 76, delta = 18
            var ts = 1_000L
            var beatIndex = 0
            val gapTicks = setOf(15, 30, 45)
            val skippedTicks = setOf(5, 10)
            for (sec in 0 until MorningHrvCheckViewModel.DURATION_STANDARD_SEC) {
                if (sec !in skippedTicks) {
                    val rr = BASE_RR_MS + (beatIndex % RR_MODULO) * RR_STEP_MS
                    ts += rr.toLong()
                    val flag = if (sec in gapTicks) RrBeatEvent.ARTIFACT_GAP else RrBeatEvent.ARTIFACT_NORMAL
                    vm.handleRrBeat(RrBeatEvent(ts, rr, beatIndex, ProtocolType.BLE, artifactFlag = flag))
                    beatIndex++
                }
                advanceTimeBy(ONE_SEC_MS)
                runCurrent()
            }

            assertEquals(MorningHrvPhase.EXTENDING, vm.uiState.value.phase)
            val initialEta = vm.uiState.value.estimatedExtensionRemainingSec
            assertNotNull("Initial extension ETA must be computed on entry", initialEta)
            assertTrue("Initial ETA ($initialEta) must be in 15..20s for 18 remaining beats at ~61 bpm", initialEta!! in 15..20)

            // Feed 10 clean beats at 1 Hz -> ETA must decrease smoothly
            for (extSec in 1..10) {
                val rr = BASE_RR_MS + (beatIndex % RR_MODULO) * RR_STEP_MS
                ts += rr.toLong()
                vm.handleRrBeat(RrBeatEvent(ts, rr, beatIndex, ProtocolType.BLE))
                beatIndex++
                advanceTimeBy(ONE_SEC_MS)
                runCurrent()
            }
            val midEta = vm.uiState.value.estimatedExtensionRemainingSec
            assertNotNull(midEta)
            assertTrue("Mid-extension ETA ($midEta) must be strictly lower than initial ETA ($initialEta)", midEta!! < initialEta)

            // Feed remaining clean beats until < 4.0% early exit
            for (extSec in 11..18) {
                val rr = BASE_RR_MS + (beatIndex % RR_MODULO) * RR_STEP_MS
                ts += rr.toLong()
                vm.handleRrBeat(RrBeatEvent(ts, rr, beatIndex, ProtocolType.BLE))
                beatIndex++
                advanceTimeBy(ONE_SEC_MS)
                runCurrent()
            }
            advanceUntilIdle()

            assertEquals(MorningHrvPhase.COMPLETED, vm.uiState.value.phase)
            assertNull("Extension ETA must clear upon completion", vm.uiState.value.estimatedExtensionRemainingSec)
        }
}
