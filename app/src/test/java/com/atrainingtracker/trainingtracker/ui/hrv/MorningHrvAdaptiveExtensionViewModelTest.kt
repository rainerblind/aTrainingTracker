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
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.ProtocolType
import com.atrainingtracker.banalservice.devices.RrBeatEvent
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDatabaseManager
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDbHelper
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
private const val BASE_RR_MS = 960.0
private const val RR_STEP_MS = 14.0
private const val RR_MODULO = 4
private const val STABILIZATION_SEC = 1
private const val STANDARD_TARGET_SEC = 60
private const val EXTENDED_TARGET_SEC = 120
private const val SLEEP_QUALITY_EDITED = 4

/**
 * Unit tests verifying ATT-10004 adaptive Morning HRV auto-extension (`EXTENDING`) on high
 * bidirectional artifact rate (`> 5.0%` entry, `< 4.0%` early clean exit, `+60 s` hard cap,
 * `> 5 s` RR dropout abort with resilient wellness preservation, manual Finish now & Cancel,
 * and exact persisted `durationSec`) (`REQ-PER-032.1`, `REQ-PER-032.4`, `REQ-PER-032.5`,
 * `TST-PER-040.1`, `TST-PER-040.4`, `TST-PER-040.5`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MorningHrvAdaptiveExtensionViewModelTest {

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
        val prefs = application.getSharedPreferences("test_prefs_adaptive_ext", Context.MODE_PRIVATE)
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
            produceFile = { File(tempFolder.root, "ext_tuning_${UUID.randomUUID()}.preferences_pb") }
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
        banalRepo: BANALServiceRepository = banalRepository,
        hrvRepo: HrvReadinessRepository = hrvRepository
    ): MorningHrvCheckViewModel = MorningHrvCheckViewModel(
        application = application,
        banalServiceRepository = banalRepo,
        hrvReadinessRepository = hrvRepo,
        dispatcher = testDispatcher,
        ioDispatcher = testDispatcher
    )

    private fun cleanRrFor(index: Int): Double = BASE_RR_MS + (index % RR_MODULO) * RR_STEP_MS

    /**
     * Drives `STABILIZING` (`1 s`) and `MEASURING` (`targetSec`), emitting 1 RR beat per second
     * where indices in [gapIndices] carry [RrBeatEvent.ARTIFACT_GAP].
     */
    private fun TestScope.runMeasuringPhase(
        viewModel: MorningHrvCheckViewModel,
        targetSec: Int,
        gapIndices: Set<Int>
    ): Pair<Long, Int> {
        viewModel.setStabilizationDurationSec(STABILIZATION_SEC)
        viewModel.setDurationSec(targetSec)
        viewModel.handleRrBeat(RrBeatEvent(500L, BASE_RR_MS, 0, ProtocolType.BLE))
        viewModel.startMeasurement()
        advanceTimeBy(ONE_SEC_MS)
        runCurrent()
        assertEquals(MorningHrvPhase.MEASURING, viewModel.uiState.value.phase)

        var ts = 1_000L
        var beatIndex = 0
        for (sec in 0 until targetSec) {
            val rr = cleanRrFor(beatIndex)
            ts += rr.toLong()
            val flag = if (beatIndex in gapIndices) RrBeatEvent.ARTIFACT_GAP else RrBeatEvent.ARTIFACT_NORMAL
            viewModel.handleRrBeat(RrBeatEvent(ts, rr, beatIndex, ProtocolType.BLE, artifactFlag = flag))
            beatIndex++
            advanceTimeBy(ONE_SEC_MS)
            runCurrent()
        }
        return Pair(ts, beatIndex)
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testCleanMeasurementAtTargetSec_completesImmediatelyWithoutExtending_TST_PER_040_1() =
        runTest(testDispatcher) {
            for (targetSec in listOf(STANDARD_TARGET_SEC, EXTENDED_TARGET_SEC)) {
                val viewModel = createViewModel()
                advanceUntilIdle()
                // 2/60 = 3.33% <= 5.0% (or 2/120 = 1.67% <= 5.0%)
                runMeasuringPhase(viewModel, targetSec = targetSec, gapIndices = setOf(20, 40))
                advanceUntilIdle()

                val state = viewModel.uiState.value
                assertEquals(
                    "Clean measurement ($targetSec s) must complete immediately without EXTENDING",
                    MorningHrvPhase.COMPLETED,
                    state.phase
                )
                assertTrue("Clean measurement must auto-save", state.isSaved)
                assertTrue(state.isAutoSaved)
                assertEquals(targetSec, state.computedEntry?.durationSec)
                val savedId = requireNotNull(state.savedEntryId)
                val persisted = hrvRepository.getEntryById(savedId)
                assertEquals(targetSec, persisted?.durationSec)
                hrvRepository.deleteEntry(savedId)
            }
        }

    @Test
    @Tst("TST-UI-2826.1")
    fun testHighArtifactAtTargetSec_entersExtendingAndExitsEarlyBelowFourPercent_persistingActualDuration_TST_PER_040_4() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()

            // 3 gap beats out of 60 beats = 5.0% -> use 3 gap beats + 55 normal beats? Wait:
            // With 60 beats and 4 gap beats -> 4/60 = 6.67% > 5.0%. Wait: to hit < 4.0% at t = 78s:
            // If we have 3 gap beats in 58 beats (~5.17%) -> 3/76 = 3.95% < 4.0%!
            // Let's send 58 beats during 60 s (skipping 2 non-gap ticks, still within 5 s freshness)
            // with 3 ARTIFACT_GAP beats -> at t=60 s: 3/58 = 5.17% (> 5.0%) -> enters EXTENDING!
            // Then 1 clean beat per second during EXTENDING:
            // at extSec = 17 -> 75 beats -> 3/75 = 4.00% (still >= 4.0%, stays EXTENDING!)
            // at extSec = 18 (t = 78 s) -> 76 beats -> 3/76 = 3.947% (< 4.0%) -> completes immediately!
            viewModel.setStabilizationDurationSec(STABILIZATION_SEC)
            viewModel.setDurationSec(STANDARD_TARGET_SEC)
            viewModel.handleRrBeat(RrBeatEvent(500L, BASE_RR_MS, 0, ProtocolType.BLE))
            viewModel.startMeasurement()
            advanceTimeBy(ONE_SEC_MS)
            runCurrent()

            var ts = 1_000L
            var beatIndex = 0
            val gapTicks = setOf(15, 30, 45)
            val skippedTicks = setOf(5, 10)
            for (sec in 0 until STANDARD_TARGET_SEC) {
                if (sec !in skippedTicks) {
                    val rr = cleanRrFor(beatIndex)
                    ts += rr.toLong()
                    val flag = if (sec in gapTicks) RrBeatEvent.ARTIFACT_GAP else RrBeatEvent.ARTIFACT_NORMAL
                    viewModel.handleRrBeat(RrBeatEvent(ts, rr, beatIndex, ProtocolType.BLE, artifactFlag = flag))
                    beatIndex++
                }
                advanceTimeBy(ONE_SEC_MS)
                runCurrent()
            }

            // At t = 60 s: 3 / 58 = 5.17% > 5.0% -> must enter EXTENDING
            assertEquals(MorningHrvPhase.EXTENDING, viewModel.uiState.value.phase)
            assertEquals(0, viewModel.uiState.value.extensionElapsedSec)
            assertTrue((viewModel.uiState.value.artifactRatePct ?: 0.0) > 5.0)

            // Feed 17 clean seconds -> 3 / 75 = 4.0% (NOT strictly < 4.0%, so must remain EXTENDING!)
            for (extSec in 1..17) {
                val rr = cleanRrFor(beatIndex)
                ts += rr.toLong()
                viewModel.handleRrBeat(RrBeatEvent(ts, rr, beatIndex, ProtocolType.BLE))
                beatIndex++
                advanceTimeBy(ONE_SEC_MS)
                runCurrent()
                assertEquals(
                    "Must remain EXTENDING at +${extSec}s while artifact rate >= 4.0%",
                    MorningHrvPhase.EXTENDING,
                    viewModel.uiState.value.phase
                )
                assertEquals(extSec, viewModel.uiState.value.extensionElapsedSec)
            }

            // 18th clean second (t = 78 s) -> 3 / 76 = 3.947% < 4.0% -> immediate clean exit!
            val rr = cleanRrFor(beatIndex)
            ts += rr.toLong()
            viewModel.handleRrBeat(RrBeatEvent(ts, rr, beatIndex, ProtocolType.BLE))
            advanceTimeBy(ONE_SEC_MS)
            advanceUntilIdle()

            val completed = viewModel.uiState.value
            assertEquals(MorningHrvPhase.COMPLETED, completed.phase)
            assertTrue("Early clean exit (< 4.0%) must auto-save cleanly", completed.isSaved)
            assertTrue(completed.isAutoSaved)
            assertFalse(completed.highArtifactWarning)
            assertTrue((completed.artifactRatePct ?: 100.0) < MorningHrvCheckViewModel.EXTENSION_TARGET_ARTIFACT_PCT)
            assertEquals("Nominal selected duration must stay 60s", STANDARD_TARGET_SEC, completed.durationSec)
            assertEquals("Computed entry must store actual 78s duration", 78, completed.computedEntry?.durationSec)

            val persisted = hrvRepository.getEntryById(completed.savedEntryId!!)
            assertNotNull(persisted)
            assertEquals("Persisted HrvReadinessEntry must store durationSec = 78", 78, persisted?.durationSec)
        }

    @Test
    @Tst("TST-UI-2826.1")
    fun testHardCapAtPlus60s_finalizesAndAutoSavesIfAtOrBelow5Percent_TST_PER_040_5() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()

            // 5 gap beats out of 60 = 8.33% > 5.0% -> enters EXTENDING.
            // Over +60 s of clean beats -> 5 / 120 = 4.17% (stays >= 4.0% the entire time, so hits +60 s cap,
            // and finalizes with 4.17% <= 5.0% -> auto-saves cleanly with durationSec = 120!).
            var (ts, beatIndex) = runMeasuringPhase(
                viewModel = viewModel,
                targetSec = STANDARD_TARGET_SEC,
                gapIndices = setOf(10, 20, 30, 40, 50)
            )
            assertEquals(MorningHrvPhase.EXTENDING, viewModel.uiState.value.phase)

            for (extSec in 1..MorningHrvCheckViewModel.MAX_EXTENSION_SEC) {
                val rr = cleanRrFor(beatIndex)
                ts += rr.toLong()
                viewModel.handleRrBeat(RrBeatEvent(ts, rr, beatIndex, ProtocolType.BLE))
                beatIndex++
                advanceTimeBy(ONE_SEC_MS)
                runCurrent()
                if (extSec < MorningHrvCheckViewModel.MAX_EXTENSION_SEC) {
                    assertEquals(MorningHrvPhase.EXTENDING, viewModel.uiState.value.phase)
                }
            }
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(MorningHrvPhase.COMPLETED, state.phase)
            assertTrue("Rate <= 5.0% at +60s cap must auto-save", state.isSaved)
            assertTrue(state.isAutoSaved)
            assertFalse(state.highArtifactWarning)
            assertEquals(120, state.computedEntry?.durationSec)
            assertEquals(120, hrvRepository.getEntryById(state.savedEntryId!!)?.durationSec)
        }

    @Test
    @Tst("TST-UI-2826.1")
    fun testHardCapAtPlus60s_finalizesWithHighArtifactWarningIfStillAbove5Percent_TST_PER_040_5() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()

            // 10 gap beats in 120s nominal -> 10/120 = 8.33% > 5.0% -> enters EXTENDING.
            // Over +60s clean -> 10/180 = 5.56% > 5.0% -> hits +60s cap (180s total), does NOT auto-save,
            // presents highArtifactWarning + recommendDiscard, manual save persists durationSec = 180!
            var (ts, beatIndex) = runMeasuringPhase(
                viewModel = viewModel,
                targetSec = EXTENDED_TARGET_SEC,
                gapIndices = setOf(10, 20, 30, 40, 50, 60, 70, 80, 90, 100)
            )
            assertEquals(MorningHrvPhase.EXTENDING, viewModel.uiState.value.phase)

            for (extSec in 1..MorningHrvCheckViewModel.MAX_EXTENSION_SEC) {
                val rr = cleanRrFor(beatIndex)
                ts += rr.toLong()
                viewModel.handleRrBeat(RrBeatEvent(ts, rr, beatIndex, ProtocolType.BLE))
                beatIndex++
                advanceTimeBy(ONE_SEC_MS)
                runCurrent()
            }
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(MorningHrvPhase.COMPLETED, state.phase)
            assertFalse("Rate > 5.0% at +60s cap must NOT auto-save", state.isSaved)
            assertTrue(state.highArtifactWarning)
            assertTrue(state.recommendDiscard)
            assertEquals(180, state.computedEntry?.durationSec)

            val savedId = viewModel.saveReading()
            advanceUntilIdle()
            assertTrue(savedId > 0)
            assertEquals(180, hrvRepository.getEntryById(savedId)?.durationSec)
        }

    @Test
    @Tst("TST-UI-2826.1")
    fun testSensorDropoutDuringExtension_abortsAfter5sToReadyWithMessageAndPreservesWellness_TST_PER_040_4() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.setWellnessTogglesForTesting(
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true
            )

            runMeasuringPhase(
                viewModel = viewModel,
                targetSec = STANDARD_TARGET_SEC,
                gapIndices = setOf(10, 20, 30, 40, 50)
            )
            assertEquals(MorningHrvPhase.EXTENDING, viewModel.uiState.value.phase)

            // User edits Sleep Quality during measurement/extension
            viewModel.setSleepQuality(SLEEP_QUALITY_EDITED)

            // No more RR beats arrive -> after RR_STREAM_STALE_TIMEOUT_MS (5 s), must abort cleanly
            // without waiting for the +60 s cap!
            advanceTimeBy(MorningHrvCheckViewModel.RR_STREAM_STALE_TIMEOUT_MS + 100L)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(MorningHrvPhase.READY, state.phase)
            assertEquals(0, state.extensionElapsedSec)
            assertEquals(R.string.morning_hrv_extension_aborted_dropout, state.errorMessageResId)
            assertNull("Dropout abort must not populate hardcoded English errorMessage", state.errorMessage)
            assertFalse("No HRV row should be saved on dropout abort", state.isSaved)
            assertNull(state.savedEntryId)
            assertTrue("Edited wellness must be preserved as standalone entry", state.isWellnessSaved)
            assertNotNull(state.savedWellnessEntryId)
            val savedWellness = hrvRepository.getEntryById(state.savedWellnessEntryId!!)
            assertNull("Standalone wellness row must have null rMSSD", savedWellness?.rmssdMs)
            assertEquals(SLEEP_QUALITY_EDITED, savedWellness?.sleepQuality1To5)
        }

    @Test
    @Tst("TST-UI-2826.1")
    fun testCompleteHrSensorDisconnectDuringExtension_abortsCleanlyToReady_TST_PER_040_4() =
        runTest(testDispatcher) {
            val harness = createMockBanalSensorHarness(initialSensors = setOf(SensorType.HR, SensorType.RR_INTERVAL))
            val viewModel = createViewModel(banalRepo = harness.repository)
            advanceUntilIdle()

            runMeasuringPhase(
                viewModel = viewModel,
                targetSec = STANDARD_TARGET_SEC,
                gapIndices = setOf(10, 20, 30, 40, 50)
            )
            assertEquals(MorningHrvPhase.EXTENDING, viewModel.uiState.value.phase)

            // Simulate complete BLE/ANT+ HR sensor disconnect
            harness.activeSensors.value = emptySet()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(MorningHrvPhase.READY, state.phase)
            assertFalse(state.isHrSensorAvailable)
            assertFalse(state.isRrStreamAvailable)
            assertEquals(R.string.morning_hrv_extension_aborted_dropout, state.errorMessageResId)
            assertNull("Dropout abort must not populate hardcoded English errorMessage", state.errorMessage)
        }

    @Test
    @Tst("TST-UI-2826.1")
    fun testManualFinishExtensionNow_finalizesImmediatelyWithActualDuration_TST_PER_040_5() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()

            // 4 gap beats in 60s -> 6.67% > 5.0% -> enters EXTENDING.
            // Feed 12 clean seconds -> 4/72 = 5.56% (still > 5.0%, stays EXTENDING), then user taps Finish now!
            var (ts, beatIndex) = runMeasuringPhase(
                viewModel = viewModel,
                targetSec = STANDARD_TARGET_SEC,
                gapIndices = setOf(10, 20, 30, 40)
            )
            assertEquals(MorningHrvPhase.EXTENDING, viewModel.uiState.value.phase)

            for (extSec in 1..12) {
                val rr = cleanRrFor(beatIndex)
                ts += rr.toLong()
                viewModel.handleRrBeat(RrBeatEvent(ts, rr, beatIndex, ProtocolType.BLE))
                beatIndex++
                advanceTimeBy(ONE_SEC_MS)
                runCurrent()
            }
            assertEquals(MorningHrvPhase.EXTENDING, viewModel.uiState.value.phase)
            assertEquals(12, viewModel.uiState.value.extensionElapsedSec)

            // Rapid double-tap on Finish now must finalize cleanly once with durationSec = 72
            viewModel.finishExtensionNow()
            viewModel.finishExtensionNow()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(MorningHrvPhase.COMPLETED, state.phase)
            assertEquals(72, state.computedEntry?.durationSec)
            assertTrue(state.highArtifactWarning)
            assertFalse(state.isSaved)
        }

    @Test
    @Tst("TST-UI-2826.1")
    fun testCancelDuringExtension_abortsToReadyWithoutSavingHrvAndPreservesEditedWellness_TST_PER_040_1() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.setWellnessTogglesForTesting(
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true
            )

            runMeasuringPhase(
                viewModel = viewModel,
                targetSec = STANDARD_TARGET_SEC,
                gapIndices = setOf(10, 20, 30, 40, 50)
            )
            assertEquals(MorningHrvPhase.EXTENDING, viewModel.uiState.value.phase)
            viewModel.setSleepQuality(SLEEP_QUALITY_EDITED)

            viewModel.cancelMeasurement()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(MorningHrvPhase.READY, state.phase)
            assertEquals(0, state.extensionElapsedSec)
            assertNull(state.artifactRatePct)
            assertFalse(state.highArtifactWarning)
            assertNull(state.computedEntry)
            assertFalse(state.isSaved)
            assertNull(state.savedEntryId)
            assertTrue("Edited wellness must auto-save on cancel during EXTENDING", state.isWellnessSaved)
            val savedWellness = hrvRepository.getEntryById(state.savedWellnessEntryId!!)
            assertNull(savedWellness?.rmssdMs)
            assertEquals(SLEEP_QUALITY_EDITED, savedWellness?.sleepQuality1To5)
        }

    @Test
    @Tst("TST-UI-2826.1")
    fun testHighArtifactWithStaleRrAtTargetSec_doesNotEnterExtending_TST_PER_040_4() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()

            viewModel.setStabilizationDurationSec(STABILIZATION_SEC)
            viewModel.setDurationSec(10)
            viewModel.handleRrBeat(RrBeatEvent(500L, BASE_RR_MS, 0, ProtocolType.BLE))
            viewModel.startMeasurement()
            advanceTimeBy(ONE_SEC_MS)
            runCurrent()

            // Feed high-artifact beats only in first 2 seconds, then let RR stream go stale (> 5 s) before t = 10 s
            var ts = 1_000L
            for (i in 0 until 10) {
                ts += 900L
                val flag = if (i % 3 == 0) RrBeatEvent.ARTIFACT_GAP else RrBeatEvent.ARTIFACT_NORMAL
                viewModel.handleRrBeat(RrBeatEvent(ts, 900.0, i, ProtocolType.BLE, artifactFlag = flag))
            }
            advanceTimeBy(10_500L)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(
                "Stale RR stream at t=targetSec must finalize immediately without entering EXTENDING",
                MorningHrvPhase.COMPLETED,
                state.phase
            )
            assertEquals(10, state.computedEntry?.durationSec)
            assertTrue(state.highArtifactWarning)
        }

    @Test
    @Tst("TST-UI-2826.1")
    fun testFinishExtensionNowFollowedByCancelBeforeCoroutineRuns_doesNotEmitNoRrError_TST_PER_040_1() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()

            runMeasuringPhase(
                viewModel = viewModel,
                targetSec = STANDARD_TARGET_SEC,
                gapIndices = setOf(10, 20, 30, 40, 50)
            )
            assertEquals(MorningHrvPhase.EXTENDING, viewModel.uiState.value.phase)

            // Queue manual finish, then cancel BEFORE the queued coroutine runs
            viewModel.finishExtensionNow()
            viewModel.cancelMeasurement()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(MorningHrvPhase.READY, state.phase)
            assertNull("Queued finishExtensionNow must be cancelled without emitting no-RR error", state.errorMessageResId)
            assertNull(state.errorMessage)
            assertNull(state.computedEntry)
            assertFalse(state.isSaved)
        }

    @Test
    @Tst("TST-UI-2826.1")
    fun testCompleteMeasurementEntryPhaseGuard_ignoresStaleCallAfterDropoutAbort_TST_PER_040_4() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()

            runMeasuringPhase(
                viewModel = viewModel,
                targetSec = STANDARD_TARGET_SEC,
                gapIndices = setOf(10, 20, 30, 40, 50)
            )
            assertEquals(MorningHrvPhase.EXTENDING, viewModel.uiState.value.phase)

            // Trigger 5 s sensor-dropout abort -> phase returns to READY with dropout message and empty buffer
            advanceTimeBy(MorningHrvCheckViewModel.RR_STREAM_STALE_TIMEOUT_MS + 100L)
            advanceUntilIdle()
            assertEquals(MorningHrvPhase.READY, viewModel.uiState.value.phase)
            assertEquals(R.string.morning_hrv_extension_aborted_dropout, viewModel.uiState.value.errorMessageResId)

            // Invoking completeMeasurement() after phase already left MEASURING/EXTENDING must be a safe no-op
            viewModel.completeMeasurement(recordedDurationSec = STANDARD_TARGET_SEC)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(MorningHrvPhase.READY, state.phase)
            assertEquals(
                "Entry phase guard must preserve dropout error instead of overwriting with morning_hrv_error_no_rr",
                R.string.morning_hrv_extension_aborted_dropout,
                state.errorMessageResId
            )
        }

    @Test
    @Tst("TST-UI-2826.1")
    fun testFinishExtensionNowDuringInFlightCapFinalization_doesNotCancelOrFreezeExtending_TST_PER_040_5() =
        runTest(testDispatcher) {
            val repoGate = CompletableDeferred<List<HrvReadinessEntry>>()
            val gatedRepo = mockk<HrvReadinessRepository>(relaxed = true)
            coEvery { gatedRepo.getAllEntries(any(), any()) } coAnswers { repoGate.await() }

            val viewModel = createViewModel(hrvRepo = gatedRepo)
            advanceUntilIdle()

            // 8 gap beats in 60 s -> 8/120 = 6.67% > 5.0% even at +60 s cap -> enters publishUnsavedCompletedState()
            var (ts, beatIndex) = runMeasuringPhase(
                viewModel = viewModel,
                targetSec = STANDARD_TARGET_SEC,
                gapIndices = setOf(5, 12, 19, 26, 33, 40, 47, 54)
            )
            assertEquals(MorningHrvPhase.EXTENDING, viewModel.uiState.value.phase)

            for (extSec in 1..MorningHrvCheckViewModel.MAX_EXTENSION_SEC) {
                val rr = cleanRrFor(beatIndex)
                ts += rr.toLong()
                viewModel.handleRrBeat(RrBeatEvent(ts, rr, beatIndex, ProtocolType.BLE))
                beatIndex++
                advanceTimeBy(ONE_SEC_MS)
                runCurrent()
            }

            // Cap reached: completeMeasurement() is now in-flight and suspended at repoGate while phase == EXTENDING
            assertEquals(MorningHrvPhase.EXTENDING, viewModel.uiState.value.phase)

            // Tapping Finish now while finalization is already in-flight must NOT cancel timerJob or freeze UI
            viewModel.finishExtensionNow()
            runCurrent()

            repoGate.complete(emptyList())
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(
                "In-flight finalization must complete to COMPLETED rather than freezing in EXTENDING",
                MorningHrvPhase.COMPLETED,
                state.phase
            )
            assertTrue(state.highArtifactWarning)
            assertEquals(120, state.computedEntry?.durationSec)
        }

    @Test
    @Tst("TST-UI-2826.1", "TST-HRV-060.2")
    fun testPhaseGuardedBeatHandlers_doNotClobberReadyPhaseAfterCancel_TST_HRV_060_2() =
        runTest(testDispatcher) {
            val uiState = kotlinx.coroutines.flow.MutableStateFlow(MorningHrvUiState(phase = MorningHrvPhase.READY))
            val coordinator = MorningHrvExtensionCoordinator(
                uiState = uiState,
                artifactFilter = com.atrainingtracker.banalservice.devices.hrv.RrArtifactFilter(),
                hasActiveHrSensorInRepo = { true },
                onComplete = {},
                onAbortCleanup = {}
            )
            // Simulated BLE beat racing after phase transitioned back to READY must not clobber READY state
            coordinator.handleMeasuringRrBeat(
                event = RrBeatEvent(1_000L, 850.0, 0, ProtocolType.BLE),
                hr = 71,
                hasValidLiveBeat = true
            )
            coordinator.handleExtendingRrBeat(
                event = RrBeatEvent(1_850L, 850.0, 1, ProtocolType.BLE),
                hr = 71,
                hasValidLiveBeat = true
            )
            assertEquals(MorningHrvPhase.READY, uiState.value.phase)
            assertEquals(0, uiState.value.beatCount)
            assertNull(uiState.value.currentHeartRateBpm)
        }
}
