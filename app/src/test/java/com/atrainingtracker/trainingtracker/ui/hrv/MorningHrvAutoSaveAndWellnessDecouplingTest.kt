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
import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.ProtocolType
import com.atrainingtracker.banalservice.devices.RrBeatEvent
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDatabaseManager
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDbHelper
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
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
import java.time.LocalDate
import java.util.UUID

private const val TEST_STABILIZATION_SEC = 1
private const val TEST_DURATION_SEC = 2
private const val CLEAN_BEAT_COUNT = 35
private const val DROPOUT_SINGLE_BEAT = 1
private const val DROPOUT_SHORT_BEAT_COUNT = 15
private const val BASE_RR_MS = 820.0
private const val RR_STEP_MS = 12.0
private const val RR_MODULO = 4
private const val CONSTANT_SYNTHETIC_RR_MS = 900.0
private const val HIGH_ARTIFACT_BEATS = 12
private const val SLEEP_DURATION_EDITED_MIN = 480
private const val SLEEP_QUALITY_FOUR = 4
private const val ENERGY_FIVE = 5
private const val ENERGY_THREE = 3
private const val SORENESS_TWO = 2
private const val ALCOHOL_TWO = 2
private const val PRIOR_HR_BPM = 51
private const val PRIOR_RMSSD_MS = 55.0
private const val PRIOR_LN_RMSSD = 4.01
private const val PRIOR_SCORE_100 = 80.2

/**
 * Unit tests verifying ATT-9833 clean morning HRV auto-save, poor-quality auto-save guard,
 * Discard DB deletion & primary recomputation, and decoupled in-place Morning Wellness merging
 * (`REQ-PER-032.5`, `REQ-HRV-041`, `REQ-TRK-068.3`, `TST-PER-040.5`, `TST-HRV-041`, `TST-TRK-068.3`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MorningHrvAutoSaveAndWellnessDecouplingTest {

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
        val prefs = application.getSharedPreferences("test_prefs_autosave", Context.MODE_PRIVATE)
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
            produceFile = { File(tempFolder.root, "autosave_tuning_${UUID.randomUUID()}.preferences_pb") }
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

    private fun createViewModel(): MorningHrvCheckViewModel = MorningHrvCheckViewModel(
        application = application,
        banalServiceRepository = banalRepository,
        hrvReadinessRepository = hrvRepository,
        dispatcher = testDispatcher,
        ioDispatcher = testDispatcher
    )

    private fun TestScope.runCleanMeasurementToCompletion(viewModel: MorningHrvCheckViewModel) {
        viewModel.handleRrBeat(RrBeatEvent(500L, BASE_RR_MS, 0, ProtocolType.BLE))
        viewModel.setStabilizationDurationSec(TEST_STABILIZATION_SEC)
        viewModel.setDurationSec(TEST_DURATION_SEC)
        viewModel.startMeasurement()
        advanceTimeBy(1_001L)
        var ts = 1_000L
        for (i in 0 until CLEAN_BEAT_COUNT) {
            val rr = BASE_RR_MS + (i % RR_MODULO) * RR_STEP_MS
            ts += rr.toLong()
            viewModel.handleRrBeat(RrBeatEvent(ts, rr, i, ProtocolType.BLE))
        }
        advanceTimeBy(2_500L)
        advanceUntilIdle()
    }

    private fun enableAllWellnessToggles(viewModel: MorningHrvCheckViewModel) {
        viewModel.setWellnessTogglesForTesting(
            enableMorningSleepAndWellness = true,
            enableSleepDurationAndQuality = true,
            enableMorningEnergy = true,
            enableMuscleSoreness = true,
            enableContextTags = true
        )
    }

    @Test
    fun testCleanCompletion_autoSavesWithNullWellness_emitsMutationAndAutoSavedEvent_TST_PER_040_5() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()
            enableAllWellnessToggles(viewModel)

            var mutationEvents = 0
            var autoSavedEvents = 0
            val mutationJob = launch(start = CoroutineStart.UNDISPATCHED) {
                hrvRepository.readinessMutationEvents.collect { mutationEvents++ }
            }
            val toastJob = launch(start = CoroutineStart.UNDISPATCHED) {
                viewModel.autoSavedEvents.collect { autoSavedEvents++ }
            }

            runCleanMeasurementToCompletion(viewModel)

            val state = viewModel.uiState.value
            assertEquals(MorningHrvPhase.COMPLETED, state.phase)
            assertFalse("Clean reading must not recommend discard", state.recommendDiscard)
            assertTrue("Clean reading must auto-save immediately", state.isSaved)
            assertTrue("Clean auto-saved reading must set isAutoSaved=true", state.isAutoSaved)
            assertFalse("Wellness must remain unsaved after clean HRV auto-save", state.isWellnessSaved)
            assertNotNull("Auto-saved row ID must be recorded", state.savedEntryId)
            assertEquals(1, autoSavedEvents)
            assertTrue("Auto-save must emit readinessMutationEvents", mutationEvents >= 1)

            val todayIso = LocalDate.now().toString()
            assertTrue(
                "Start screen check must see completed reading today",
                hrvRepository.hasCompletedMorningCheck(todayIso)
            )

            val saved = hrvRepository.getAllEntries().single()
            assertEquals(state.savedEntryId, saved.id)
            assertNotNull(saved.rmssdMs)
            assertNotNull(saved.restingHrBpm)
            assertNull(saved.sleepDurationMin)
            assertNull(saved.sleepQuality1To5)
            assertNull(saved.morningEnergy1To5)
            assertNull(saved.muscleSoreness1To5)
            assertNull(saved.contextTags)

            // Idempotent saveReading() returns existing ID without creating duplicate rows
            assertEquals(saved.id, viewModel.saveReading())
            advanceUntilIdle()
            assertEquals(1, hrvRepository.getAllEntries().size)

            mutationJob.cancel()
            toastJob.cancel()
        }

    @Test
    fun testHighArtifactCompletion_doesNotAutoSaveAndKeepsInMemoryPreview_TST_TRK_068_3() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.setWellnessTogglesForTesting(enableMorningSleepAndWellness = true)
            viewModel.handleRrBeat(RrBeatEvent(500L, BASE_RR_MS, 0, ProtocolType.BLE))
            viewModel.setStabilizationDurationSec(TEST_STABILIZATION_SEC)
            viewModel.setDurationSec(TEST_DURATION_SEC)
            viewModel.startMeasurement()
            advanceTimeBy(1_001L)

            var ts = 1_000L
            for (i in 0 until HIGH_ARTIFACT_BEATS) {
                ts += 1_000L
                val flag = if (i % 3 == 0) RrBeatEvent.ARTIFACT_GAP else RrBeatEvent.ARTIFACT_NORMAL
                viewModel.handleRrBeat(RrBeatEvent(ts, 1_000.0, i, ProtocolType.BLE, artifactFlag = flag))
            }
            advanceTimeBy(2_500L)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(MorningHrvPhase.COMPLETED, state.phase)
            assertTrue(state.highArtifactWarning)
            assertTrue(state.recommendDiscard)
            assertFalse("High-artifact reading must NOT auto-save", state.isSaved)
            assertNull(state.savedEntryId)
            assertNotNull("In-memory pre-save readiness preview must populate", state.readinessResult)
            assertTrue(hrvRepository.getAllEntries().isEmpty())
        }

    @Test
    fun testQuantizedSyntheticCompletion_doesNotAutoSave_andManualSaveKeepsWellnessNull_TST_TRK_068_3() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.setWellnessTogglesForTesting(enableMorningSleepAndWellness = true)
            viewModel.handleRrBeat(RrBeatEvent(500L, CONSTANT_SYNTHETIC_RR_MS, 0, ProtocolType.BLE))
            viewModel.setStabilizationDurationSec(TEST_STABILIZATION_SEC)
            viewModel.setDurationSec(TEST_DURATION_SEC)
            viewModel.startMeasurement()
            advanceTimeBy(1_001L)

            var ts = 1_000L
            for (i in 0 until CLEAN_BEAT_COUNT) {
                ts += CONSTANT_SYNTHETIC_RR_MS.toLong()
                viewModel.handleRrBeat(RrBeatEvent(ts, CONSTANT_SYNTHETIC_RR_MS, i, ProtocolType.BLE))
            }
            advanceTimeBy(2_500L)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(MorningHrvPhase.COMPLETED, state.phase)
            assertEquals(HrvSignalQualityStatus.QUANTIZED_SYNTHETIC, state.signalQualityStatus)
            assertTrue(state.recommendDiscard)
            assertFalse("Quantized synthetic reading must NOT auto-save", state.isSaved)
            assertNull(state.savedEntryId)
            assertTrue(hrvRepository.getAllEntries().isEmpty())

            val manualId = viewModel.saveReading()
            advanceUntilIdle()
            assertTrue(manualId > 0L)
            assertTrue(viewModel.uiState.value.isSaved)
            assertFalse("Manual save must keep isAutoSaved=false", viewModel.uiState.value.isAutoSaved)
            assertEquals(manualId, viewModel.uiState.value.savedEntryId)
            assertFalse(viewModel.uiState.value.isWellnessSaved)

            val savedManual = hrvRepository.getEntryById(manualId)!!
            assertNull(savedManual.sleepDurationMin)
            assertNull(savedManual.sleepQuality1To5)
            assertNull(savedManual.morningEnergy1To5)
            assertNull(savedManual.muscleSoreness1To5)
            assertNull(savedManual.contextTags)
        }

    @Test
    fun testDiscardAutoSavedReading_deletesRowRecomputesPrimaryEmitsMutationAndResetsToReady_TST_PER_040_5() =
        runTest(testDispatcher) {
            val todayIso = LocalDate.now().toString()
            val earlierId = hrvRepository.insertEntry(
                HrvReadinessEntry(
                    timestampMs = System.currentTimeMillis() - 60_000L,
                    dateIso = todayIso,
                    timezoneId = "UTC",
                    restingHrBpm = PRIOR_HR_BPM,
                    rmssdMs = PRIOR_RMSSD_MS,
                    lnRmssd = PRIOR_LN_RMSSD,
                    hrvScore100 = PRIOR_SCORE_100,
                    artifactRatePct = 1.0,
                    durationSec = 60,
                    posture = HrvPosture.SUPINE,
                    isPrimaryForDay = true
                )
            )

            val viewModel = createViewModel()
            advanceUntilIdle()
            runCleanMeasurementToCompletion(viewModel)

            val autoSavedId = viewModel.uiState.value.savedEntryId!!
            assertEquals(2, hrvRepository.getAllEntries().size)
            assertFalse(hrvRepository.getEntryById(earlierId)!!.isPrimaryForDay)

            var mutationEvents = 0
            val mutationJob = launch(start = CoroutineStart.UNDISPATCHED) {
                hrvRepository.readinessMutationEvents.collect { mutationEvents++ }
            }

            assertTrue(viewModel.discardReading())
            advanceUntilIdle()
            assertNull(hrvRepository.getEntryById(autoSavedId))
            assertTrue("Discard must emit readinessMutationEvents", mutationEvents >= 1)
            assertTrue(hrvRepository.getEntryById(earlierId)!!.isPrimaryForDay)

            val afterDiscard = viewModel.uiState.value
            assertEquals(MorningHrvPhase.READY, afterDiscard.phase)
            assertNull(afterDiscard.savedEntryId)
            assertFalse(afterDiscard.isSaved)
            assertFalse(afterDiscard.isAutoSaved)
            assertNull(afterDiscard.computedEntry)
            assertNull(afterDiscard.readinessResult)
            assertFalse(viewModel.discardReading())

            hrvRepository.deleteEntry(earlierId)
            assertFalse(hrvRepository.hasCompletedMorningCheck(todayIso))
            mutationJob.cancel()
        }

    @Test
    fun testInPlaceWellnessMergeAfterAutoSave_andEditResetsSavedState_noDuplicates_TST_HRV_041() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()
            enableAllWellnessToggles(viewModel)
            runCleanMeasurementToCompletion(viewModel)

            val autoSavedId = viewModel.uiState.value.savedEntryId!!
            val originalRmssd = hrvRepository.getEntryById(autoSavedId)!!.rmssdMs
            enableAllWellnessToggles(viewModel)

            viewModel.setSleepDurationMinutes(SLEEP_DURATION_EDITED_MIN)
            viewModel.setSleepQuality(SLEEP_QUALITY_FOUR)
            viewModel.setMorningEnergy(ENERGY_FIVE)
            viewModel.setMuscleSoreness(SORENESS_TWO)
            viewModel.toggleContextTag("Alcohol")
            viewModel.setAlcoholPortions(ALCOHOL_TWO)
            viewModel.toggleContextTag("Travel")

            assertEquals(autoSavedId, viewModel.saveStandaloneWellness())
            advanceUntilIdle()
            assertEquals(1, hrvRepository.getAllEntries().size)
            assertTrue(viewModel.uiState.value.isWellnessSaved)

            val merged = hrvRepository.getEntryById(autoSavedId)!!
            assertEquals(originalRmssd, merged.rmssdMs)
            assertEquals(SLEEP_DURATION_EDITED_MIN, merged.sleepDurationMin)
            assertEquals(SLEEP_QUALITY_FOUR, merged.sleepQuality1To5)
            assertEquals(ENERGY_FIVE, merged.morningEnergy1To5)
            assertEquals(SORENESS_TWO, merged.muscleSoreness1To5)
            assertEquals("Alcohol:2,Travel", merged.contextTags)

            // Editing any wellness input resets isWellnessSaved = false for in-place re-save
            viewModel.setMorningEnergy(ENERGY_THREE)
            assertFalse(viewModel.uiState.value.isWellnessSaved)
            assertEquals(autoSavedId, viewModel.saveStandaloneWellness())
            advanceUntilIdle()
            assertEquals(1, hrvRepository.getAllEntries().size)
            assertEquals(ENERGY_THREE, hrvRepository.getEntryById(autoSavedId)!!.morningEnergy1To5)

            // Discarding the combined row deletes it and resets saved flags
            assertTrue(viewModel.discardReading())
            advanceUntilIdle()
            assertTrue(hrvRepository.getAllEntries().isEmpty())
            assertFalse(viewModel.uiState.value.isSaved)
            assertFalse(viewModel.uiState.value.isWellnessSaved)
        }

    @Test
    fun testWellnessSavedInReady_thenCleanHrvCompletes_mergesIntoSameRowWithoutDuplicates_TST_HRV_041() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.setWellnessTogglesForTesting(
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true,
                enableMuscleSoreness = false,
                enableContextTags = false
            )

            viewModel.setSleepDurationMinutes(SLEEP_DURATION_EDITED_MIN)
            viewModel.setSleepQuality(SLEEP_QUALITY_FOUR)
            viewModel.setMorningEnergy(ENERGY_FIVE)

            val standaloneId = viewModel.saveStandaloneWellness()
            advanceUntilIdle()
            assertTrue(standaloneId > 0L)
            assertNull(hrvRepository.getEntryById(standaloneId)!!.rmssdMs)

            runCleanMeasurementToCompletion(viewModel)

            assertEquals(MorningHrvPhase.COMPLETED, viewModel.uiState.value.phase)
            assertTrue(viewModel.uiState.value.isSaved)
            assertEquals(standaloneId, viewModel.uiState.value.savedEntryId)
            assertEquals(1, hrvRepository.getAllEntries().size)

            val unified = hrvRepository.getEntryById(standaloneId)!!
            assertNotNull(unified.rmssdMs)
            assertNotNull(unified.restingHrBpm)
            assertEquals(SLEEP_DURATION_EDITED_MIN, unified.sleepDurationMin)
            assertEquals(SLEEP_QUALITY_FOUR, unified.sleepQuality1To5)
            assertEquals(ENERGY_FIVE, unified.morningEnergy1To5)
        }

    @Test
    fun testUntouchedWellnessDefaultsNeverPersistedSilentlyOnNavigateAway_TST_HRV_041() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()
            enableAllWellnessToggles(viewModel)
            runCleanMeasurementToCompletion(viewModel)

            val savedId = viewModel.uiState.value.savedEntryId!!
            viewModel.onCleared()

            val persisted = hrvRepository.getEntryById(savedId)
            assertNotNull("Auto-saved HRV reading must persist after navigating away", persisted)
            assertNotNull(persisted!!.rmssdMs)
            assertNull(persisted.sleepDurationMin)
            assertNull(persisted.sleepQuality1To5)
            assertNull(persisted.morningEnergy1To5)
            assertNull(persisted.muscleSoreness1To5)
            assertNull(persisted.contextTags)
        }

    private fun TestScope.runDropoutMeasurement(viewModel: MorningHrvCheckViewModel, beatCount: Int) {
        viewModel.handleRrBeat(RrBeatEvent(500L, BASE_RR_MS, 0, ProtocolType.BLE))
        viewModel.setStabilizationDurationSec(TEST_STABILIZATION_SEC)
        viewModel.setDurationSec(TEST_DURATION_SEC)
        viewModel.startMeasurement()
        advanceTimeBy(1_001L)
        var ts = 1_000L
        for (i in 0 until beatCount) {
            val rr = BASE_RR_MS + (i % RR_MODULO) * RR_STEP_MS
            ts += rr.toLong()
            viewModel.handleRrBeat(RrBeatEvent(ts, rr, i, ProtocolType.BLE))
        }
        advanceTimeBy(2_500L)
        advanceUntilIdle()
    }

    @Test
    fun testInsufficientDataDropouts_doNotAutoSave_andManualSaveMarksNonAutoSaved_TST_PER_040_5() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()

            // 1-beat dropout (rmssdMs == 0.0, INSUFFICIENT_DATA) must never auto-save
            runDropoutMeasurement(viewModel, DROPOUT_SINGLE_BEAT)
            val oneBeatState = viewModel.uiState.value
            assertEquals(MorningHrvPhase.COMPLETED, oneBeatState.phase)
            assertEquals(HrvSignalQualityStatus.INSUFFICIENT_DATA, oneBeatState.signalQualityStatus)
            assertEquals(0.0, oneBeatState.computedEntry?.rmssdMs ?: -1.0, 0.0001)
            assertTrue("1-beat dropout must recommend discard", oneBeatState.recommendDiscard)
            assertFalse("1-beat dropout must NOT auto-save", oneBeatState.isSaved)
            assertFalse("1-beat dropout must keep isAutoSaved=false", oneBeatState.isAutoSaved)
            assertNull(oneBeatState.savedEntryId)
            assertTrue(hrvRepository.getAllEntries().isEmpty())

            // 15-beat dropout (< 30 beats, INSUFFICIENT_DATA) must never auto-save
            viewModel.discardReading()
            runDropoutMeasurement(viewModel, DROPOUT_SHORT_BEAT_COUNT)
            val shortState = viewModel.uiState.value
            assertEquals(MorningHrvPhase.COMPLETED, shortState.phase)
            assertEquals(HrvSignalQualityStatus.INSUFFICIENT_DATA, shortState.signalQualityStatus)
            assertTrue("15-beat dropout must recommend discard", shortState.recommendDiscard)
            assertFalse("15-beat dropout must NOT auto-save", shortState.isSaved)
            assertFalse("15-beat dropout must keep isAutoSaved=false", shortState.isAutoSaved)
            assertNull(shortState.savedEntryId)
            assertTrue(hrvRepository.getAllEntries().isEmpty())

            // Explicit manual save marks isSaved=true while keeping isAutoSaved=false
            val manualId = viewModel.saveReading()
            advanceUntilIdle()
            assertTrue(manualId > 0L)
            assertTrue(viewModel.uiState.value.isSaved)
            assertFalse(viewModel.uiState.value.isAutoSaved)
        }

    @Test
    fun testDiscardAndWellnessSave_surviveCallerScopeCancellationViaNonCancellable_TST_PER_040_5() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()
            enableAllWellnessToggles(viewModel)

            val toasts = mutableListOf<Int>()
            val toastJob = launch(start = CoroutineStart.UNDISPATCHED) {
                viewModel.toastMessageResEvents.collect { toasts.add(it) }
            }

            runCleanMeasurementToCompletion(viewModel)
            val autoSavedId = viewModel.uiState.value.savedEntryId!!
            assertTrue(R.string.morning_hrv_auto_saved_toast in toasts)

            // Simulate caller scope cancelling immediately after starting wellness merge
            viewModel.setSleepDurationMinutes(SLEEP_DURATION_EDITED_MIN)
            val wellnessCallerJob = launch(start = CoroutineStart.UNDISPATCHED) {
                viewModel.saveStandaloneWellness()
            }
            wellnessCallerJob.cancel()
            advanceUntilIdle()
            assertEquals(SLEEP_DURATION_EDITED_MIN, hrvRepository.getEntryById(autoSavedId)?.sleepDurationMin)

            // Simulate caller scope cancelling immediately after starting discard delete
            val discardCallerJob = launch(start = CoroutineStart.UNDISPATCHED) {
                viewModel.discardReading()
            }
            discardCallerJob.cancel()
            advanceUntilIdle()
            assertNull("Discard delete must finish via NonCancellable", hrvRepository.getEntryById(autoSavedId))

            // Verify ViewModel-owned UI click triggers emit toasts cleanly
            runDropoutMeasurement(viewModel, DROPOUT_SHORT_BEAT_COUNT)
            viewModel.onSaveClicked()
            viewModel.onSaveStandaloneWellnessClicked()
            advanceUntilIdle()
            assertTrue(R.string.morning_hrv_saved_toast in toasts)
            assertTrue(R.string.morning_hrv_wellness_saved_toast in toasts)
            viewModel.onDiscardClicked()
            advanceUntilIdle()
            assertTrue(hrvRepository.getAllEntries().isEmpty())
            toastJob.cancel()
        }
}
