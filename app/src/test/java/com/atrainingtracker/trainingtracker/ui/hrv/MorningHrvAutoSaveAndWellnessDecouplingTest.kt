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
import com.atrainingtracker.trainingtracker.database.hrv.StructuredHrvTagDetails
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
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
private const val MUSCLE_FEEL_FOUR = 4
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
    private val fixedTestDate: LocalDate = LocalDate.of(2026, 6, 15)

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
        ioDispatcher = testDispatcher,
        localDateProvider = { fixedTestDate }
    )

    private fun TestScope.runCleanMeasurementToCompletion(viewModel: MorningHrvCheckViewModel) {
        viewModel.setStabilizationDurationSec(TEST_STABILIZATION_SEC)
        viewModel.setDurationSec(TEST_DURATION_SEC)
        viewModel.handleRrBeat(RrBeatEvent(500L, BASE_RR_MS, 0, ProtocolType.BLE))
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

            val todayIso = fixedTestDate.toString()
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
            viewModel.setStabilizationDurationSec(TEST_STABILIZATION_SEC)
            viewModel.setDurationSec(TEST_DURATION_SEC)
            viewModel.handleRrBeat(RrBeatEvent(500L, BASE_RR_MS, 0, ProtocolType.BLE))
            viewModel.startMeasurement()
            advanceTimeBy(1_001L)

            var ts = 1_000L
            for (i in 0 until HIGH_ARTIFACT_BEATS) {
                ts += 1_000L
                val flag = if (i % 3 == 0) RrBeatEvent.ARTIFACT_GAP else RrBeatEvent.ARTIFACT_NORMAL
                viewModel.handleRrBeat(RrBeatEvent(ts, 1_000.0, i, ProtocolType.BLE, artifactFlag = flag))
            }
            advanceTimeBy(2_500L)
            runCurrent()
            // ATT-10004: High artifact rate with live RR enters EXTENDING; finalize manually to verify unsaved COMPLETED preview
            assertEquals(MorningHrvPhase.EXTENDING, viewModel.uiState.value.phase)
            viewModel.finishExtensionNow()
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
            viewModel.setStabilizationDurationSec(TEST_STABILIZATION_SEC)
            viewModel.setDurationSec(TEST_DURATION_SEC)
            viewModel.handleRrBeat(RrBeatEvent(500L, CONSTANT_SYNTHETIC_RR_MS, 0, ProtocolType.BLE))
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
            val todayIso = fixedTestDate.toString()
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
            viewModel.setMuscleFeel(MUSCLE_FEEL_FOUR)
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

            // Discarding the combined HRV row deletes the HRV reading while preserving edited
            // wellness as a standalone entry (ATT-10003 Criterion 6 / REQ-HRV-040)
            assertTrue(viewModel.discardReading())
            advanceUntilIdle()
            assertFalse(viewModel.uiState.value.isSaved)
            assertTrue(viewModel.uiState.value.isWellnessSaved)
            assertEquals(R.string.morning_hrv_wellness_auto_saved_banner, viewModel.uiState.value.wellnessAutoSavedNoticeResId)
            val preserved = hrvRepository.getAllEntries().single()
            assertNull("Discarded HRV metrics must be removed", preserved.rmssdMs)
            assertEquals(SLEEP_DURATION_EDITED_MIN, preserved.sleepDurationMin)
            assertEquals(ENERGY_THREE, preserved.morningEnergy1To5)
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
        viewModel.setStabilizationDurationSec(TEST_STABILIZATION_SEC)
        viewModel.setDurationSec(TEST_DURATION_SEC)
        viewModel.handleRrBeat(RrBeatEvent(500L, BASE_RR_MS, 0, ProtocolType.BLE))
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

            // Simulate caller scope cancelling immediately after starting discard delete:
            // HRV row is deleted via NonCancellable and edited wellness is preserved standalone
            val discardCallerJob = launch(start = CoroutineStart.UNDISPATCHED) {
                viewModel.discardReading()
            }
            discardCallerJob.cancel()
            advanceUntilIdle()
            assertNull("Discard delete must remove HRV row via NonCancellable", hrvRepository.getEntryById(autoSavedId))
            val preservedStandalone = hrvRepository.getAllEntries().single()
            assertNull(preservedStandalone.rmssdMs)
            assertEquals(SLEEP_DURATION_EDITED_MIN, preservedStandalone.sleepDurationMin)

            // Verify ViewModel-owned UI click triggers emit toasts cleanly on a fresh unedited session
            hrvRepository.deleteEntry(preservedStandalone.id)
            val freshViewModel = createViewModel()
            advanceUntilIdle()
            enableAllWellnessToggles(freshViewModel)
            val freshToasts = mutableListOf<Int>()
            val freshToastJob = launch(start = CoroutineStart.UNDISPATCHED) {
                freshViewModel.toastMessageResEvents.collect { freshToasts.add(it) }
            }
            runDropoutMeasurement(freshViewModel, DROPOUT_SHORT_BEAT_COUNT)
            freshViewModel.onSaveClicked()
            freshViewModel.onSaveStandaloneWellnessClicked()
            advanceUntilIdle()
            assertTrue(R.string.morning_hrv_saved_toast in freshToasts)
            assertTrue(R.string.morning_hrv_wellness_saved_toast in freshToasts)
            freshViewModel.onDiscardClicked()
            advanceUntilIdle()
            assertTrue(hrvRepository.getAllEntries().isEmpty())
            freshToastJob.cancel()
            toastJob.cancel()
        }

    @Test
    fun testCleanCompletionWithEditedWellnessDuringCountdown_autoMergesIntoSingleRow_TST_HRV_041() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()
            enableAllWellnessToggles(viewModel)

            val toasts = mutableListOf<Int>()
            val toastJob = launch(start = CoroutineStart.UNDISPATCHED) {
                viewModel.toastMessageResEvents.collect { toasts.add(it) }
            }

            viewModel.setStabilizationDurationSec(TEST_STABILIZATION_SEC)
            viewModel.setDurationSec(TEST_DURATION_SEC)
            viewModel.handleRrBeat(RrBeatEvent(500L, BASE_RR_MS, 0, ProtocolType.BLE))
            viewModel.startMeasurement()
            advanceTimeBy(1_001L)

            // Edit Sleep & Wellness during MEASURING without tapping manual Save Wellness
            viewModel.setSleepBedtimeMinutes(23 * 60 + 15)
            viewModel.setSleepWakeMinutes(6 * 60 + 45)
            viewModel.setSleepQuality(SLEEP_QUALITY_FOUR)
            viewModel.setMorningEnergy(ENERGY_FIVE)
            viewModel.setMuscleFeel(MUSCLE_FEEL_FOUR)
            viewModel.toggleContextTag("Alcohol")
            viewModel.setAlcoholPortions(ALCOHOL_TWO)
            assertTrue(viewModel.uiState.value.hasUserEditedWellness)

            var ts = 1_000L
            for (i in 0 until CLEAN_BEAT_COUNT) {
                val rr = BASE_RR_MS + (i % RR_MODULO) * RR_STEP_MS
                ts += rr.toLong()
                viewModel.handleRrBeat(RrBeatEvent(ts, rr, i, ProtocolType.BLE))
            }
            advanceTimeBy(2_500L)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(MorningHrvPhase.COMPLETED, state.phase)
            assertTrue(state.isSaved)
            assertTrue(state.isAutoSaved)
            assertTrue("Edited wellness must auto-save with clean HRV", state.isWellnessSaved)
            assertNotNull(state.savedEntryId)
            assertEquals(state.savedEntryId, state.savedWellnessEntryId)
            assertTrue(R.string.morning_hrv_and_wellness_auto_saved_toast in toasts)

            val singleRow = hrvRepository.getAllEntries().single()
            assertNotNull(singleRow.rmssdMs)
            assertEquals(450, singleRow.sleepDurationMin)
            assertEquals(23 * 60 + 15, singleRow.sleepBedtimeMin)
            assertEquals(6 * 60 + 45, singleRow.sleepWakeMin)
            assertEquals(SLEEP_QUALITY_FOUR, singleRow.sleepQuality1To5)
            assertEquals(ENERGY_FIVE, singleRow.morningEnergy1To5)
            assertEquals(SORENESS_TWO, singleRow.muscleSoreness1To5)
            assertEquals("Alcohol:2", singleRow.contextTags)
            toastJob.cancel()
        }

    @Test
    fun testCancelMeasurement_autoSavesEditedWellnessOnlyWhenEdited_andMergesLaterHrv_TST_HRV_040() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()
            enableAllWellnessToggles(viewModel)

            val toasts = mutableListOf<Int>()
            val toastJob = launch(start = CoroutineStart.UNDISPATCHED) {
                viewModel.toastMessageResEvents.collect { toasts.add(it) }
            }

            // 1. Cancel without editing wellness -> 0 rows persisted
            viewModel.setStabilizationDurationSec(TEST_STABILIZATION_SEC)
            viewModel.setDurationSec(TEST_DURATION_SEC)
            viewModel.handleRrBeat(RrBeatEvent(500L, BASE_RR_MS, 0, ProtocolType.BLE))
            viewModel.startMeasurement()
            advanceTimeBy(500L)
            viewModel.cancelMeasurement()
            advanceUntilIdle()
            assertTrue("Untouched defaults must not be saved on cancel", hrvRepository.getAllEntries().isEmpty())
            assertFalse(viewModel.uiState.value.isWellnessSaved)
            assertNull(viewModel.uiState.value.wellnessAutoSavedNoticeResId)

            // 2. Edit wellness during STABILIZING and cancel -> standalone wellness auto-saved
            viewModel.startMeasurement()
            advanceTimeBy(500L)
            viewModel.setSleepQuality(SLEEP_QUALITY_FOUR)
            viewModel.setMorningEnergy(ENERGY_FIVE)
            viewModel.cancelMeasurement()
            advanceUntilIdle()

            val afterCancel = viewModel.uiState.value
            assertEquals(MorningHrvPhase.READY, afterCancel.phase)
            assertTrue(afterCancel.isWellnessSaved)
            assertNotNull(afterCancel.savedWellnessEntryId)
            assertEquals(R.string.morning_hrv_wellness_auto_saved_banner, afterCancel.wellnessAutoSavedNoticeResId)
            assertTrue(R.string.morning_hrv_wellness_saved_toast in toasts)
            val standalone = hrvRepository.getAllEntries().single()
            assertNull(standalone.rmssdMs)
            assertEquals(SLEEP_QUALITY_FOUR, standalone.sleepQuality1To5)
            assertEquals(ENERGY_FIVE, standalone.morningEnergy1To5)

            // 3. Subsequent clean HRV merges into that same row with zero duplicates
            runCleanMeasurementToCompletion(viewModel)
            val merged = hrvRepository.getAllEntries().single()
            assertEquals(standalone.id, merged.id)
            assertNotNull(merged.rmssdMs)
            assertEquals(SLEEP_QUALITY_FOUR, merged.sleepQuality1To5)
            assertEquals(ENERGY_FIVE, merged.morningEnergy1To5)
            toastJob.cancel()
        }

    @Test
    fun testZeroRrFailureAndHighArtifactAndSmoothed_autoSaveEditedWellnessStandalone_TST_HRV_040() =
        runTest(testDispatcher) {
            // Case 1: Zero-RR abort on completeMeasurement()
            val zeroRrVm = createViewModel()
            advanceUntilIdle()
            enableAllWellnessToggles(zeroRrVm)
            zeroRrVm.setStabilizationDurationSec(TEST_STABILIZATION_SEC)
            zeroRrVm.setDurationSec(TEST_DURATION_SEC)
            zeroRrVm.handleRrBeat(RrBeatEvent(500L, BASE_RR_MS, 0, ProtocolType.BLE))
            zeroRrVm.startMeasurement()
            advanceTimeBy(1_001L)
            zeroRrVm.setMorningEnergy(ENERGY_FIVE)
            advanceTimeBy(2_500L)
            advanceUntilIdle()

            assertEquals(R.string.morning_hrv_error_no_rr, zeroRrVm.uiState.value.errorMessageResId)
            assertTrue(zeroRrVm.uiState.value.isWellnessSaved)
            assertEquals(
                R.string.morning_hrv_wellness_auto_saved_banner,
                zeroRrVm.uiState.value.wellnessAutoSavedNoticeResId
            )
            val zeroRrSaved = hrvRepository.getAllEntries().single()
            assertNull(zeroRrSaved.rmssdMs)
            assertEquals(ENERGY_FIVE, zeroRrSaved.morningEnergy1To5)

            // Case 2: High-artifact manual-save path -> HRV unsaved, wellness auto-saved standalone,
            // and manual Save merges HRV into that same row without duplicates
            hrvRepository.deleteEntry(zeroRrSaved.id)
            val artifactVm = createViewModel()
            advanceUntilIdle()
            enableAllWellnessToggles(artifactVm)
            artifactVm.setStabilizationDurationSec(TEST_STABILIZATION_SEC)
            artifactVm.setDurationSec(TEST_DURATION_SEC)
            artifactVm.handleRrBeat(RrBeatEvent(500L, BASE_RR_MS, 0, ProtocolType.BLE))
            artifactVm.startMeasurement()
            advanceTimeBy(1_001L)
            artifactVm.setSleepQuality(SLEEP_QUALITY_FOUR)
            var ts = 1_000L
            for (i in 0 until HIGH_ARTIFACT_BEATS) {
                ts += 1_000L
                val flag = if (i % 3 == 0) RrBeatEvent.ARTIFACT_GAP else RrBeatEvent.ARTIFACT_NORMAL
                artifactVm.handleRrBeat(RrBeatEvent(ts, 1_000.0, i, ProtocolType.BLE, artifactFlag = flag))
            }
            advanceTimeBy(2_500L)
            runCurrent()
            // ATT-10004: High artifact rate with live RR enters EXTENDING; finalize manually to verify resilient wellness auto-save
            assertEquals(MorningHrvPhase.EXTENDING, artifactVm.uiState.value.phase)
            artifactVm.finishExtensionNow()
            advanceUntilIdle()

            assertTrue(artifactVm.uiState.value.highArtifactWarning)
            assertFalse("High-artifact HRV must NOT auto-save", artifactVm.uiState.value.isSaved)
            assertTrue("Edited wellness MUST auto-save standalone", artifactVm.uiState.value.isWellnessSaved)
            val standaloneId = artifactVm.uiState.value.savedWellnessEntryId!!
            assertNull(hrvRepository.getEntryById(standaloneId)!!.rmssdMs)

            val manualId = artifactVm.saveReading()
            advanceUntilIdle()
            assertEquals("Manual HRV save must merge into standalone wellness row", standaloneId, manualId)
            assertEquals(1, hrvRepository.getAllEntries().size)
            assertNotNull(hrvRepository.getEntryById(standaloneId)!!.rmssdMs)
            assertEquals(SLEEP_QUALITY_FOUR, hrvRepository.getEntryById(standaloneId)!!.sleepQuality1To5)

            // Case 3: Smoothed/quantized synthetic path -> HRV unsaved, wellness auto-saved standalone,
            // and discarding HRV preserves standalone wellness
            hrvRepository.deleteEntry(standaloneId)
            val smoothedVm = createViewModel()
            advanceUntilIdle()
            enableAllWellnessToggles(smoothedVm)
            smoothedVm.setStabilizationDurationSec(TEST_STABILIZATION_SEC)
            smoothedVm.setDurationSec(TEST_DURATION_SEC)
            smoothedVm.handleRrBeat(RrBeatEvent(500L, CONSTANT_SYNTHETIC_RR_MS, 0, ProtocolType.BLE))
            smoothedVm.startMeasurement()
            advanceTimeBy(1_001L)
            smoothedVm.toggleContextTag("Rest")
            var tsSmooth = 1_000L
            for (i in 0 until CLEAN_BEAT_COUNT) {
                tsSmooth += CONSTANT_SYNTHETIC_RR_MS.toLong()
                smoothedVm.handleRrBeat(RrBeatEvent(tsSmooth, CONSTANT_SYNTHETIC_RR_MS, i, ProtocolType.BLE))
            }
            advanceTimeBy(2_500L)
            advanceUntilIdle()

            assertEquals(HrvSignalQualityStatus.QUANTIZED_SYNTHETIC, smoothedVm.uiState.value.signalQualityStatus)
            assertFalse(smoothedVm.uiState.value.isSaved)
            assertTrue(smoothedVm.uiState.value.isWellnessSaved)
            assertFalse(smoothedVm.discardReading())
            advanceUntilIdle()
            val afterDiscard = hrvRepository.getAllEntries().single()
            assertNull(afterDiscard.rmssdMs)
            assertEquals("Rest", afterDiscard.contextTags)
        }

    @Test
    fun testDiscardSavedHrvWithEarlierPrimaryHrvAndEditedWellness_preservesEarlierPrimaryAndWellness_TST_HRV_040() =
        runTest(testDispatcher) {
            val todayIso = fixedTestDate.toString()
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
            enableAllWellnessToggles(viewModel)
            viewModel.setSleepQuality(SLEEP_QUALITY_FOUR)
            runCleanMeasurementToCompletion(viewModel)

            val newHrvId = viewModel.uiState.value.savedEntryId!!
            assertTrue(viewModel.discardReading())
            advanceUntilIdle()

            assertNull(hrvRepository.getEntryById(newHrvId))
            assertTrue(
                "Earlier primary HRV row must remain primary after standalone wellness preservation",
                hrvRepository.getEntryById(earlierId)!!.isPrimaryForDay
            )
            val standalone = hrvRepository.getAllEntries().single { it.id != earlierId }
            assertNull(standalone.rmssdMs)
            assertEquals(SLEEP_QUALITY_FOUR, standalone.sleepQuality1To5)
            assertTrue(viewModel.uiState.value.isWellnessSaved)
        }

    @Test
    fun testDismissProtocolHint_persistsAcrossViewModelInstances_TST_PER_040_1() =
        runTest(testDispatcher) {
            val vm1 = createViewModel()
            advanceUntilIdle()
            assertFalse(vm1.uiState.value.protocolHintDismissed)

            vm1.dismissProtocolHint()
            assertTrue(vm1.uiState.value.protocolHintDismissed)

            val vm2 = createViewModel()
            advanceUntilIdle()
            assertTrue(vm2.uiState.value.protocolHintDismissed)
        }

    @Test
    fun testOnDoneClicked_withUnsavedPostCompletionWellnessEdits_persistsInPlaceBeforeFinishingAndGuardsDoubleTap_TST_PER_040_5() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()
            enableAllWellnessToggles(viewModel)

            val toasts = mutableListOf<Int>()
            val toastJob = launch(start = CoroutineStart.UNDISPATCHED) {
                viewModel.toastMessageResEvents.collect { toasts.add(it) }
            }

            // 1. Clean measurement completes and auto-saves HRV with null wellness
            runCleanMeasurementToCompletion(viewModel)
            val autoSavedId = viewModel.uiState.value.savedEntryId!!
            assertTrue(viewModel.uiState.value.isSaved)
            assertTrue(viewModel.uiState.value.isAutoSaved)
            assertFalse(viewModel.uiState.value.isWellnessSaved)

            // 2. Athlete stays scrolled down in COMPLETED and edits Sleep, Wellness, Tags & Sick note
            viewModel.setSleepDurationMinutes(SLEEP_DURATION_EDITED_MIN)
            viewModel.setSleepQuality(SLEEP_QUALITY_FOUR)
            viewModel.setMorningEnergy(ENERGY_FIVE)
            viewModel.setMuscleFeel(MUSCLE_FEEL_FOUR)
            viewModel.toggleContextTag("Sick")
            viewModel.updateStructuredTagDetails("Sick", StructuredHrvTagDetails(note = "Scratchy throat"))
            assertTrue(viewModel.uiState.value.hasUserEditedWellness)
            assertFalse(viewModel.uiState.value.isWellnessSaved)

            // 3. Rapid double-tap on Done: must persist in-place BEFORE invoking onFinished strictly once
            var finishedCalls = 0
            var dbPersistedWhenFinished = false
            val onFinished = {
                finishedCalls++
                val persisted = HrvReadinessDatabaseManager.getInstance(application).getEntryById(autoSavedId)
                dbPersistedWhenFinished = persisted?.sleepDurationMin == SLEEP_DURATION_EDITED_MIN &&
                    persisted.sickTagDetails?.note == "Scratchy throat" &&
                    viewModel.uiState.value.isWellnessSaved
            }
            viewModel.onDoneClicked(onFinished)
            viewModel.onDoneClicked(onFinished)
            assertEquals("onFinished must wait for SQLite persistence before popping screen", 0, finishedCalls)

            advanceUntilIdle()

            assertEquals("Double-tap guard must invoke onFinished strictly once", 1, finishedCalls)
            assertTrue("SQLite row must be updated before onFinished runs", dbPersistedWhenFinished)
            assertTrue(viewModel.uiState.value.isWellnessSaved)
            assertEquals(autoSavedId, viewModel.uiState.value.savedWellnessEntryId)
            assertTrue(R.string.morning_hrv_wellness_saved_toast in toasts)

            val mergedRow = hrvRepository.getAllEntries().single()
            assertEquals(autoSavedId, mergedRow.id)
            assertNotNull(mergedRow.rmssdMs)
            assertEquals(SLEEP_DURATION_EDITED_MIN, mergedRow.sleepDurationMin)
            assertEquals(SLEEP_QUALITY_FOUR, mergedRow.sleepQuality1To5)
            assertEquals(ENERGY_FIVE, mergedRow.morningEnergy1To5)
            assertEquals(MUSCLE_FEEL_FOUR, mergedRow.muscleFeel1To5)
            assertEquals(listOf("Sick"), mergedRow.parsedContextTags.map { it.key })
            assertEquals("Scratchy throat", mergedRow.sickTagDetails?.note)

            toastJob.cancel()
        }

    @Test
    fun testOnDoneClicked_withoutUnsavedWellnessEdits_invokesOnFinishedImmediatelyWithoutExtraWrite_TST_PER_040_5() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()
            enableAllWellnessToggles(viewModel)

            val toasts = mutableListOf<Int>()
            val toastJob = launch(start = CoroutineStart.UNDISPATCHED) {
                viewModel.toastMessageResEvents.collect { toasts.add(it) }
            }

            // Branch A: clean completion with zero wellness edits
            runCleanMeasurementToCompletion(viewModel)
            val autoSavedId = viewModel.uiState.value.savedEntryId!!
            toasts.clear()

            var immediateCalls = 0
            viewModel.onDoneClicked { immediateCalls++ }
            assertEquals("No unsaved wellness edits -> onFinished runs immediately", 1, immediateCalls)
            advanceUntilIdle()
            assertFalse(R.string.morning_hrv_wellness_saved_toast in toasts)
            val untouchedRow = hrvRepository.getAllEntries().single()
            assertEquals(autoSavedId, untouchedRow.id)
            assertNull("No synthetic wellness defaults should be written on Done", untouchedRow.sleepDurationMin)

            // Branch B: wellness was edited and already saved -> Done still returns immediately
            viewModel.setSleepQuality(SLEEP_QUALITY_FOUR)
            viewModel.saveStandaloneWellness()
            advanceUntilIdle()
            toasts.clear()

            var alreadySavedCalls = 0
            viewModel.onDoneClicked { alreadySavedCalls++ }
            assertEquals("Already-saved wellness -> onFinished runs immediately", 1, alreadySavedCalls)
            advanceUntilIdle()
            assertFalse(R.string.morning_hrv_wellness_saved_toast in toasts)
            assertEquals(1, hrvRepository.getAllEntries().size)

            toastJob.cancel()
        }

    @Test
    @Tst("TST-HRV-059.2")
    fun testOnDoneClicked_crossCtaConcurrentTrigger_flushesWellnessOnceAndNavigatesOnce_TST_HRV_059_2() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()
            enableAllWellnessToggles(viewModel)

            runCleanMeasurementToCompletion(viewModel)
            val autoSavedId = viewModel.uiState.value.savedEntryId!!

            // Simulate post-completion wellness edits before tapping bottom wellness Done + pinned/result Done rapidly
            viewModel.setSleepQuality(SLEEP_QUALITY_FOUR)
            viewModel.setMorningEnergy(ENERGY_FIVE)
            assertTrue(viewModel.uiState.value.hasUserEditedWellness)
            assertFalse(viewModel.uiState.value.isWellnessSaved)

            var resultDoneFinished = 0
            var wellnessDoneFinished = 0
            viewModel.onDoneClicked { wellnessDoneFinished++ }
            viewModel.onDoneClicked { resultDoneFinished++ }
            assertEquals("Navigation must wait for wellness persistence flush", 0, wellnessDoneFinished + resultDoneFinished)

            advanceUntilIdle()

            assertEquals("First prominent Done trigger must complete navigation once", 1, wellnessDoneFinished)
            assertEquals("Second concurrent Done trigger must be ignored while flushing", 0, resultDoneFinished)
            assertTrue(viewModel.uiState.value.isWellnessSaved)
            val merged = hrvRepository.getEntryById(autoSavedId)
            assertNotNull(merged)
            assertEquals(SLEEP_QUALITY_FOUR, merged!!.sleepQuality1To5)
            assertEquals(ENERGY_FIVE, merged.morningEnergy1To5)
        }

    @Test
    @Tst("TST-HRV-041")
    fun testReenterAfterStandaloneWellness_modifyResaveHrvMergeAndDiscard_preventsDuplicatesAndConflicts_TST_HRV_041() =
        runTest(testDispatcher) {
            // 1. User enters wellness while waiting for HR/PPI, saves standalone, and leaves screen
            val vm1 = createViewModel()
            advanceUntilIdle()
            enableAllWellnessToggles(vm1)
            vm1.setSleepDurationMinutes(SLEEP_DURATION_EDITED_MIN)
            vm1.setSleepQuality(SLEEP_QUALITY_FOUR)
            vm1.setMorningEnergy(ENERGY_THREE)
            vm1.setMuscleFeel(MUSCLE_FEEL_FOUR)
            vm1.toggleContextTag("Travel")

            val standaloneId = vm1.saveStandaloneWellness()
            advanceUntilIdle()
            assertTrue(standaloneId > 0L)
            assertEquals(1, hrvRepository.getAllEntries().size)
            vm1.onCleared()

            // 2. Re-enter on same day -> hydrates all fields, binds standalone row, keeps hasUserEditedWellness=false
            val vm2 = createViewModel()
            advanceUntilIdle()
            enableAllWellnessToggles(vm2)
            assertEquals(SLEEP_DURATION_EDITED_MIN, vm2.uiState.value.sleepDurationMinutes)
            assertEquals(SLEEP_QUALITY_FOUR, vm2.uiState.value.sleepQuality1To5)
            assertEquals(ENERGY_THREE, vm2.uiState.value.morningEnergy1To5)
            assertEquals(MUSCLE_FEEL_FOUR, vm2.uiState.value.muscleFeel1To5)
            assertEquals(setOf("Travel"), vm2.uiState.value.selectedContextTags)
            assertFalse(vm2.uiState.value.hasUserEditedWellness)
            assertTrue(vm2.uiState.value.isWellnessSaved)
            assertEquals(standaloneId, vm2.uiState.value.savedWellnessEntryId)

            // 3. Modify morningEnergy and re-save standalone -> updates exact row in-place with zero duplicates
            vm2.setMorningEnergy(ENERGY_FIVE)
            assertTrue(vm2.uiState.value.hasUserEditedWellness)
            assertFalse(vm2.uiState.value.isWellnessSaved)
            assertEquals(standaloneId, vm2.saveStandaloneWellness())
            advanceUntilIdle()
            assertEquals(1, hrvRepository.getAllEntries().size)
            assertEquals(ENERGY_FIVE, hrvRepository.getEntryById(standaloneId)!!.morningEnergy1To5)
            vm2.onCleared()

            // 4. Re-enter again, modify sleepQuality without tapping Save, then complete clean HRV -> merges into same row
            val vm3 = createViewModel()
            advanceUntilIdle()
            enableAllWellnessToggles(vm3)
            vm3.setSleepQuality(ENERGY_FIVE)
            runCleanMeasurementToCompletion(vm3)

            assertEquals(MorningHrvPhase.COMPLETED, vm3.uiState.value.phase)
            assertEquals(standaloneId, vm3.uiState.value.savedEntryId)
            assertEquals(standaloneId, vm3.uiState.value.savedWellnessEntryId)
            assertTrue(vm3.uiState.value.isWellnessSaved)
            val merged = hrvRepository.getAllEntries().single()
            assertEquals(standaloneId, merged.id)
            assertNotNull(merged.rmssdMs)
            assertEquals(SLEEP_DURATION_EDITED_MIN, merged.sleepDurationMin)
            assertEquals(ENERGY_FIVE, merged.sleepQuality1To5)
            assertEquals(ENERGY_FIVE, merged.morningEnergy1To5)
            assertEquals(MUSCLE_FEEL_FOUR, merged.muscleFeel1To5)
            assertEquals("Travel", merged.contextTags)
            vm3.onCleared()

            // 5. Hydrate a fresh standalone row without editing -> complete HRV (merges) -> discard HRV preserves wellness
            hrvRepository.deleteEntry(standaloneId)
            val freshStandaloneId = hrvRepository.insertEntry(
                HrvReadinessEntry(
                    timestampMs = System.currentTimeMillis(),
                    dateIso = fixedTestDate.toString(),
                    timezoneId = "UTC",
                    posture = HrvPosture.SUPINE,
                    isPrimaryForDay = true,
                    sleepDurationMin = SLEEP_DURATION_EDITED_MIN,
                    sleepQuality1To5 = SLEEP_QUALITY_FOUR,
                    morningEnergy1To5 = ENERGY_FIVE
                )
            )
            val vm4 = createViewModel()
            advanceUntilIdle()
            enableAllWellnessToggles(vm4)
            assertEquals(freshStandaloneId, vm4.uiState.value.savedWellnessEntryId)
            assertFalse(vm4.uiState.value.hasUserEditedWellness)
            assertTrue(vm4.uiState.value.isWellnessSaved)

            runCleanMeasurementToCompletion(vm4)
            assertEquals(freshStandaloneId, vm4.uiState.value.savedEntryId)
            assertTrue(vm4.uiState.value.isWellnessSaved)
            assertEquals(1, hrvRepository.getAllEntries().size)

            assertTrue(vm4.discardReading())
            advanceUntilIdle()
            val preservedAfterDiscard = hrvRepository.getAllEntries().single()
            assertNull("Discarded HRV metrics must be cleared", preservedAfterDiscard.rmssdMs)
            assertEquals(SLEEP_QUALITY_FOUR, preservedAfterDiscard.sleepQuality1To5)
            assertEquals(ENERGY_FIVE, preservedAfterDiscard.morningEnergy1To5)
            assertTrue(vm4.uiState.value.isWellnessSaved)
        }

    @Test
    @Tst("TST-HRV-060.2")
    fun testInPlaceMerge_preservesDisabledWellnessColumnsWithoutWiping_TST_HRV_060_2() =
        runTest(testDispatcher) {
            val existingId = hrvRepository.insertEntry(
                HrvReadinessEntry(
                    timestampMs = System.currentTimeMillis(),
                    dateIso = fixedTestDate.toString(),
                    timezoneId = "UTC",
                    posture = HrvPosture.SUPINE,
                    isPrimaryForDay = true,
                    sleepDurationMin = SLEEP_DURATION_EDITED_MIN,
                    sleepBedtimeMin = 23 * 60,
                    sleepWakeMin = 7 * 60,
                    sleepQuality1To5 = SLEEP_QUALITY_FOUR,
                    morningEnergy1To5 = ENERGY_FIVE,
                    muscleSoreness1To5 = SORENESS_TWO,
                    contextTags = "Alcohol:2,Travel"
                )
            )

            val vm = createViewModel()
            advanceUntilIdle()
            // Disable sleep, muscle soreness, and context tags — keep only morning energy enabled
            vm.setWellnessTogglesForTesting(
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = false,
                enableMorningEnergy = true,
                enableMuscleSoreness = false,
                enableContextTags = false
            )
            assertEquals(existingId, vm.uiState.value.savedWellnessEntryId)

            vm.setMorningEnergy(ENERGY_THREE)
            assertEquals(existingId, vm.saveStandaloneWellness())
            advanceUntilIdle()

            val afterStandalone = hrvRepository.getEntryById(existingId)!!
            assertEquals(ENERGY_THREE, afterStandalone.morningEnergy1To5)
            assertEquals("Disabled sleepDurationMin must not be wiped", SLEEP_DURATION_EDITED_MIN, afterStandalone.sleepDurationMin)
            assertEquals("Disabled sleepBedtimeMin must not be wiped", 23 * 60, afterStandalone.sleepBedtimeMin)
            assertEquals("Disabled sleepWakeMin must not be wiped", 7 * 60, afterStandalone.sleepWakeMin)
            assertEquals("Disabled sleepQuality1To5 must not be wiped", SLEEP_QUALITY_FOUR, afterStandalone.sleepQuality1To5)
            assertEquals("Disabled muscleSoreness1To5 must not be wiped", SORENESS_TWO, afterStandalone.muscleSoreness1To5)
            assertEquals("Disabled contextTags must not be wiped", "Alcohol:2,Travel", afterStandalone.contextTags)

            // Also verify in-place HRV completion merge with edited energy preserves disabled columns
            vm.setMorningEnergy(ENERGY_FIVE)
            runCleanMeasurementToCompletion(vm)
            val afterHrvMerge = hrvRepository.getEntryById(existingId)!!
            assertNotNull(afterHrvMerge.rmssdMs)
            assertEquals(ENERGY_FIVE, afterHrvMerge.morningEnergy1To5)
            assertEquals(SLEEP_DURATION_EDITED_MIN, afterHrvMerge.sleepDurationMin)
            assertEquals(23 * 60, afterHrvMerge.sleepBedtimeMin)
            assertEquals(7 * 60, afterHrvMerge.sleepWakeMin)
            assertEquals(SLEEP_QUALITY_FOUR, afterHrvMerge.sleepQuality1To5)
            assertEquals(SORENESS_TWO, afterHrvMerge.muscleSoreness1To5)
            assertEquals("Alcohol:2,Travel", afterHrvMerge.contextTags)
            vm.onCleared()
        }
}
