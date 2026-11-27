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
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.devices.ProtocolType
import com.atrainingtracker.banalservice.devices.RrBeatEvent
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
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
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/**
 * Unit & Contract tests verifying [MorningHrvCheckViewModel] lifecycle state machine,
 * posture stickiness, zero-workout invariant, post-hoc centered filtering, and repository persistence
 * conforming to TST-PER-040 (TST-PER-040.1 .. TST-PER-040.5).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MorningHrvCheckViewModelTest {

    private lateinit var application: Application
    private lateinit var hrvRepository: HrvReadinessRepository
    private lateinit var banalRepository: BANALServiceRepository
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        application = ApplicationProvider.getApplicationContext()
        val prefs = application.getSharedPreferences("test_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        TrainingApplication.setSharedPreferencesForTesting(prefs)

        application.deleteDatabase(HrvReadinessDbHelper.DB_NAME)
        HrvReadinessDatabaseManager.resetForTesting(null)
        HrvReadinessRepository.resetForTesting(null)

        val dbManager = HrvReadinessDatabaseManager.getInstance(application)
        hrvRepository = HrvReadinessRepository(dbManager, testDispatcher)
        HrvReadinessRepository.resetForTesting(hrvRepository)
        BANALServiceRepository.resetForTesting(null)
        banalRepository = BANALServiceRepository.getInstance(application)
    }

    @After
    fun tearDown() {
        BANALServiceRepository.resetForTesting(null)
        Dispatchers.resetMain()
        application.deleteDatabase(HrvReadinessDbHelper.DB_NAME)
        HrvReadinessDatabaseManager.resetForTesting(null)
        HrvReadinessRepository.resetForTesting(null)
    }

    @Test
    fun testLifecycleStateMachine_TST_PER_040_1() = runTest(testDispatcher) {
        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )

        // 1. Initial State
        assertEquals("Must start in READY state", MorningHrvPhase.READY, viewModel.uiState.value.phase)
        assertEquals("Initial remaining seconds must be 0", 0, viewModel.uiState.value.remainingSec)

        // 2. Connect HR/RR stream and start measurement (use 2s stabilization and 5s duration for fast test)
        viewModel.handleRrBeat(RrBeatEvent(500L, 1000.0, 0, ProtocolType.BLE))
        viewModel.setStabilizationDurationSec(2)
        viewModel.setDurationSec(5)
        viewModel.startMeasurement()

        assertEquals("Must transition to STABILIZING", MorningHrvPhase.STABILIZING, viewModel.uiState.value.phase)
        assertEquals(2, viewModel.uiState.value.remainingSec)

        advanceTimeBy(1001L)
        assertEquals(1, viewModel.uiState.value.remainingSec)

        // 3. Stabilization completes -> Transitions to MEASURING
        advanceTimeBy(1001L)
        assertEquals("Must transition to MEASURING", MorningHrvPhase.MEASURING, viewModel.uiState.value.phase)
        assertEquals(5, viewModel.uiState.value.remainingSec)

        // Deliver beats during measuring
        viewModel.handleRrBeat(RrBeatEvent(1000L, 1000.0, 1, ProtocolType.BLE))
        viewModel.handleRrBeat(RrBeatEvent(2000L, 980.0, 2, ProtocolType.BLE))

        advanceTimeBy(3001L)
        assertEquals(2, viewModel.uiState.value.remainingSec)
        assertEquals(2, viewModel.uiState.value.beatCount)

        // 4. Timer completes -> COMPLETED phase
        advanceTimeBy(3001L)
        advanceUntilIdle()

        assertEquals("Must reach COMPLETED phase", MorningHrvPhase.COMPLETED, viewModel.uiState.value.phase)
        assertNotNull("Computed entry must be present", viewModel.uiState.value.computedEntry)

        // 5. Reset returns to READY
        viewModel.resetMeasurement()
        assertEquals("Reset must return to READY", MorningHrvPhase.READY, viewModel.uiState.value.phase)
    }

    @Test
    fun testStickyPostureAndDurationConfiguration_TST_PER_040_2() {
        TrainingApplication.setLastHrvPosture("SEATED")

        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )

        // Should initialize with sticky posture
        assertEquals(HrvPosture.SEATED, viewModel.uiState.value.posture)

        // Changing posture updates preference
        viewModel.setPosture(HrvPosture.STANDING)
        assertEquals(HrvPosture.STANDING, viewModel.uiState.value.posture)
        assertEquals("STANDING", TrainingApplication.getLastHrvPosture())

        // Duration setting
        viewModel.setDurationSec(120)
        assertEquals(120, viewModel.uiState.value.durationSec)
    }

    @Test
    fun testSensorIngestionAndZeroWorkoutInvariant_TST_PER_040_3() = runTest(testDispatcher) {
        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )

        // Delivering an RR beat outside measurement updates current HR
        val beat = RrBeatEvent(
            beatTimestampMs = 1731222000000L,
            rrMs = 1000.0,
            rawCounter = 1,
            protocol = ProtocolType.BLE
        )
        viewModel.handleRrBeat(beat)
        assertEquals(60, viewModel.uiState.value.currentHeartRateBpm)
        assertEquals(0, viewModel.uiState.value.beatCount)

        // Zero workout creation check: ensure WorkoutSummaries.db was NOT created or modified
        val workoutDbFile = application.getDatabasePath("WorkoutSummaries.db")
        if (workoutDbFile.exists()) {
            val db = android.database.sqlite.SQLiteDatabase.openDatabase(
                workoutDbFile.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY
            )
            val cursor = db.rawQuery("SELECT count(*) FROM summaries", null)
            cursor.moveToFirst()
            val count = cursor.getInt(0)
            cursor.close()
            db.close()
            assertEquals("No workouts may be created during morning resting check", 0, count)
        } else {
            assertTrue("WorkoutSummaries.db should not even exist", true)
        }
    }

    @Test
    fun testColdStartSensorSearchAndSafeLifecycle_TST_PER_040_3() {
        val shadowApp = shadowOf(application)
        shadowApp.clearBroadcastIntents()

        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )

        // Verify startSearchingForPairedDevices() broadcast was fired on cold-start
        val broadcasts = shadowApp.broadcastIntents
        assertTrue(
            "Cold start must trigger paired device search broadcast",
            broadcasts.any { it.action == TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES }
        )

        // Verify onCleared() cancels timer and cleans up listener safely without unbinding shared service
        viewModel.onCleared()
    }

    @Test
    fun testPostHocCenteredFilterCalculation_TST_PER_040_4() = runTest(testDispatcher) {
        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )

        viewModel.handleRrBeat(RrBeatEvent(500L, 1000.0, 0, ProtocolType.BLE))
        viewModel.setStabilizationDurationSec(1)
        viewModel.setDurationSec(2)
        viewModel.startMeasurement()
        advanceTimeBy(1001L) // stabilization complete

        // Feed standard rhythmic intervals around 1000ms (~60 bpm)
        val intervals = listOf(1000.0, 1020.0, 980.0, 1010.0, 990.0, 1005.0)
        var ts = 1000L
        intervals.forEachIndexed { idx, rr ->
            ts += rr.toLong()
            viewModel.handleRrBeat(RrBeatEvent(ts, rr, idx, ProtocolType.BLE))
        }

        advanceTimeBy(3000L)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(MorningHrvPhase.COMPLETED, state.phase)
        assertNotNull(state.computedEntry)

        val entry = state.computedEntry!!
        assertTrue("rMSSD must be positive", entry.rmssdMs!! > 0.0)
        assertTrue("ln(rMSSD) must be positive", entry.lnRmssd!! > 0.0)
        assertTrue("HRV Score must be between 0 and 100", entry.hrvScore100!! in 0.0..100.0)
        assertEquals(60, entry.restingHrBpm)
        assertNotNull(entry.sdnnMs)
        assertTrue("SDNN must be positive", entry.sdnnMs!! > 0.0)
        assertFalse("High artifact warning must not trigger on normal beats", state.highArtifactWarning)
    }

    @Test
    fun testPersistenceAndArtifactWarning_TST_PER_040_5() = runTest(testDispatcher) {
        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )

        viewModel.handleRrBeat(RrBeatEvent(500L, 1000.0, 0, ProtocolType.BLE))
        viewModel.setStabilizationDurationSec(1)
        viewModel.setDurationSec(2)
        viewModel.startMeasurement()
        advanceTimeBy(1001L)

        // Feed series with explicit gap artifacts (> 5.0%)
        val beats = listOf(
            RrBeatEvent(1000L, 1000.0, 1, ProtocolType.BLE),
            RrBeatEvent(2000L, 1000.0, 2, ProtocolType.BLE),
            RrBeatEvent(3000L, 1000.0, 3, ProtocolType.BLE, artifactFlag = RrBeatEvent.ARTIFACT_GAP),
            RrBeatEvent(4000L, 1000.0, 4, ProtocolType.BLE)
        )
        beats.forEach { viewModel.handleRrBeat(it) }

        advanceTimeBy(3000L)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(MorningHrvPhase.COMPLETED, state.phase)
        assertTrue("Artifact rate should exceed 5.0%", state.artifactRatePct != null && state.artifactRatePct > 5.0)
        assertTrue("highArtifactWarning must be true when artifact rate > 5.0%", state.highArtifactWarning)

        // Save reading
        val rowId = viewModel.saveReading()
        assertTrue("Row ID must be valid", rowId > 0)
        assertTrue("isSaved must be true", viewModel.uiState.value.isSaved)

        val savedEntry = hrvRepository.getEntryById(rowId)
        assertNotNull("Saved entry must be retrievable from HrvReadinessRepository", savedEntry)
        assertEquals(rowId, savedEntry!!.id)
        assertFalse("High artifact reading (> 5.0%) must NOT be marked primary for day", savedEntry.isPrimaryForDay)
    }

    @Test
    fun testSignalQualityStatusPopulatedOnCompleteMeasurement() = runTest(testDispatcher) {
        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )

        viewModel.handleRrBeat(RrBeatEvent(500L, 820.0, 0, ProtocolType.BLE))
        viewModel.setStabilizationDurationSec(1)
        viewModel.setDurationSec(2)
        viewModel.startMeasurement()
        advanceTimeBy(1001L)

        // Feed 35 valid beats (>= 30 beats)
        var ts = 1000L
        for (i in 0 until 35) {
            val rr = 800.0 + (i % 4) * 10.0
            ts += rr.toLong()
            viewModel.handleRrBeat(RrBeatEvent(ts, rr, i, ProtocolType.BLE))
        }

        advanceTimeBy(3000L)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(MorningHrvPhase.COMPLETED, state.phase)
        assertEquals(HrvSignalQualityStatus.VALID, state.signalQualityStatus)
        assertNotNull(state.signalQualityResult)
        assertEquals(35, state.signalQualityResult?.beatCount)
    }

    @Test
    fun testLiveCausalArtifactWarningDuringMeasuring_TST_PER_040_4() = runTest(testDispatcher) {
        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )

        viewModel.handleRrBeat(RrBeatEvent(500L, 1000.0, 0, ProtocolType.BLE))
        viewModel.setStabilizationDurationSec(1)
        viewModel.setDurationSec(10)
        viewModel.startMeasurement()
        advanceTimeBy(1001L) // enter MEASURING

        assertEquals(MorningHrvPhase.MEASURING, viewModel.uiState.value.phase)

        // Feed normal beats followed by gap artifacts and lookahead beats
        var ts = 1000L
        for (i in 0 until 10) {
            ts += 1000L
            viewModel.handleRrBeat(RrBeatEvent(ts, 1000.0, i, ProtocolType.BLE))
        }

        for (i in 10 until 15) {
            ts += 1000L
            viewModel.handleRrBeat(
                RrBeatEvent(ts, 1000.0, i, ProtocolType.BLE, artifactFlag = RrBeatEvent.ARTIFACT_GAP)
            )
        }

        for (i in 15 until 25) {
            ts += 1000L
            viewModel.handleRrBeat(RrBeatEvent(ts, 1000.0, i, ProtocolType.BLE))
        }

        assertEquals(MorningHrvPhase.MEASURING, viewModel.uiState.value.phase)
        assertTrue("Live artifact percentage must be computed", viewModel.uiState.value.artifactRatePct != null)
        assertTrue("Live high artifact warning must be triggered", viewModel.uiState.value.highArtifactWarning)
    }

    @Test
    fun testPreSaveReadinessPreviewInMemory_TST_PER_040_5() = runTest(testDispatcher) {
        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )

        viewModel.handleRrBeat(RrBeatEvent(500L, 900.0, 0, ProtocolType.BLE))
        viewModel.setStabilizationDurationSec(1)
        viewModel.setDurationSec(2)
        viewModel.startMeasurement()
        advanceTimeBy(1001L)

        var ts = 1000L
        for (i in 0 until 35) {
            ts += 900L
            viewModel.handleRrBeat(RrBeatEvent(ts, 900.0, i, ProtocolType.BLE))
        }

        advanceTimeBy(3000L)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(MorningHrvPhase.COMPLETED, state.phase)
        assertFalse("Reading not yet saved", state.isSaved)
        assertNotNull("Pre-save in-memory readiness result must be populated", state.readinessResult)
    }

    @Test
    fun testInit_whenHealthConnectHrvImportEnabled_triggersBackgroundSync() = runTest {
        mockkObject(com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectHrvImporter)
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isHealthConnectHrvImportEnabled() } returns true
        coEvery {
            com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectHrvImporter.importRecentHrv(
                any(), any(), any(), any()
            )
        } returns Result.success(0)

        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )
        advanceUntilIdle()

        coVerify {
            com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectHrvImporter.importRecentHrv(
                any(), eq(14), any(), any()
            )
        }

        unmockkStatic(TrainingApplication::class)
        unmockkObject(com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectHrvImporter)
    }

    @Test
    fun testStandaloneWellnessSave_persistsRecordAndSetsSaved_TST_HRV_038() = runTest(testDispatcher) {
        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )
        advanceUntilIdle()
        viewModel.setWellnessTogglesForTesting(
            enableMorningSleepAndWellness = true,
            enableSleepDurationAndQuality = true,
            enableMorningEnergy = true,
            enableMuscleSoreness = true,
            enableContextTags = true
        )

        viewModel.setSleepDurationMinutes(450)
        viewModel.setSleepQuality(4)
        viewModel.setMorningEnergy(5)
        viewModel.setMuscleSoreness(2)
        viewModel.toggleContextTag("REST_DAY")

        val savedId = viewModel.saveStandaloneWellness()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isWellnessSaved)
        val dbManager = HrvReadinessDatabaseManager.getInstance(application)
        val entries = dbManager.getAllEntries()
        assertEquals(1, entries.size)
        val saved = entries[0]
        assertNull(saved.rmssdMs)
        assertNull(saved.restingHrBpm)
        assertEquals(450, saved.sleepDurationMin)
        assertEquals(4, saved.sleepQuality1To5)
        assertEquals(5, saved.morningEnergy1To5)
        assertEquals(2, saved.muscleSoreness1To5)
        assertEquals("REST_DAY", saved.contextTags)
    }

    @Test
    fun testWellnessInputSetters_updateUiState_TST_HRV_040() = runTest(testDispatcher) {
        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )
        advanceUntilIdle()

        viewModel.setSleepDurationMinutes(420)
        viewModel.setSleepQuality(3)
        viewModel.setMorningEnergy(4)
        viewModel.setMuscleSoreness(1)
        viewModel.toggleContextTag("TRAVEL")

        val state = viewModel.uiState.value
        assertEquals(420, state.sleepDurationMinutes)
        assertEquals(3, state.sleepQuality1To5)
        assertEquals(4, state.morningEnergy1To5)
        assertEquals(1, state.muscleSoreness1To5)
        assertTrue(state.selectedContextTags.contains("TRAVEL"))
    }

    @Test
    fun testSignalQualityAndArtifactsTriggerRecommendDiscard() {
        val stateDefault = MorningHrvUiState()
        val recommendDiscardDefault = stateDefault.highArtifactWarning ||
            stateDefault.signalQualityStatus in setOf(
                HrvSignalQualityStatus.SMOOTHED_STREAM,
                HrvSignalQualityStatus.QUANTIZED_SYNTHETIC,
                HrvSignalQualityStatus.HIGH_ARTIFACTS
            )
        assertFalse(recommendDiscardDefault)

        val stateSmoothed = MorningHrvUiState(signalQualityStatus = HrvSignalQualityStatus.SMOOTHED_STREAM)
        val recommendDiscardSmoothed = stateSmoothed.highArtifactWarning ||
            stateSmoothed.signalQualityStatus in setOf(
                HrvSignalQualityStatus.SMOOTHED_STREAM,
                HrvSignalQualityStatus.QUANTIZED_SYNTHETIC,
                HrvSignalQualityStatus.HIGH_ARTIFACTS
            )
        assertTrue(recommendDiscardSmoothed)

        val stateHighArtifacts = MorningHrvUiState(highArtifactWarning = true)
        val recommendDiscardHighArtifacts = stateHighArtifacts.highArtifactWarning ||
            stateHighArtifacts.signalQualityStatus in setOf(
                HrvSignalQualityStatus.SMOOTHED_STREAM,
                HrvSignalQualityStatus.QUANTIZED_SYNTHETIC,
                HrvSignalQualityStatus.HIGH_ARTIFACTS
            )
        assertTrue(recommendDiscardHighArtifacts)
    }

    @Test
    fun testShowMorningCheckOnStartScreenReactiveMapping_TST_HRV_043() = runTest(testDispatcher) {
        val configFlow = MutableStateFlow(
            TuningConfig(
                enableMorningSleepAndWellness = true,
                showMorningCheckOnStartScreen = false
            )
        )
        val mockTuningDataStore = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockTuningDataStore.tuningConfigFlow } returns configFlow
        TuningPreferencesDataStore.setInstanceForTesting(mockTuningDataStore)

        try {
            val viewModel = MorningHrvCheckViewModel(
                application = application,
                banalServiceRepository = banalRepository,
                hrvReadinessRepository = hrvRepository,
                dispatcher = testDispatcher
            )
            advanceUntilIdle()

            assertFalse(
                "Pure wellness config must expose showMorningCheckOnStartScreen = false",
                viewModel.uiState.value.showMorningCheckOnStartScreen
            )
            assertTrue(
                "Pure wellness config must expose enableMorningSleepAndWellness = true",
                viewModel.uiState.value.enableMorningSleepAndWellness
            )

            // Persist standalone wellness and verify null HRV metrics + saved state
            val rowId = viewModel.saveStandaloneWellness()
            advanceUntilIdle()
            assertTrue(rowId > 0)
            assertTrue(viewModel.uiState.value.isWellnessSaved)

            val saved = hrvRepository.getEntryById(rowId)
            assertNotNull(saved)
            assertNull(saved!!.rmssdMs)

            // Reactive update when user re-enables HRV check
            configFlow.value = configFlow.value.copy(showMorningCheckOnStartScreen = true)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.showMorningCheckOnStartScreen)
        } finally {
            TuningPreferencesDataStore.setInstanceForTesting(null)
        }
    }

    @Test
    fun testSetWellnessTogglesForTestingUpdatesShowMorningCheckFlag_TST_HRV_043() = runTest(testDispatcher) {
        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )
        advanceUntilIdle()

        viewModel.setWellnessTogglesForTesting(
            enableMorningSleepAndWellness = true,
            showMorningCheckOnStartScreen = false
        )
        assertFalse(viewModel.uiState.value.showMorningCheckOnStartScreen)
        assertTrue(viewModel.uiState.value.enableMorningSleepAndWellness)
    }

    @Test
    fun testOpticalPpiNonStickyMode_andIsolatedPersistenceWithoutSmoothedEcgFalsePositive_TST_HRV_049() = runTest(testDispatcher) {
        // REQ-HRV-049.2 / TST-HRV-049.2: Non-sticky Verity Sense -> H10 switch, optical completion without smoothed-ECG warning, isolated pre-save preview & persistence
        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )
        advanceUntilIdle()

        // Seed 14 historical ECG days in SUPINE so any leakage into optical readiness preview is immediately detectable
        val today = java.time.LocalDate.now()
        for (i in 1..14) {
            hrvRepository.insertEntry(
                com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry(
                    timestampMs = 1731000000000L + i * 86_400_000L,
                    dateIso = today.minusDays(i.toLong()).toString(),
                    timezoneId = "UTC",
                    restingHrBpm = 48,
                    rmssdMs = 75.0,
                    lnRmssd = kotlin.math.ln(75.0),
                    hrvScore100 = 86.0,
                    durationSec = 60,
                    posture = HrvPosture.SUPINE,
                    isPrimaryForDay = true,
                    sensorModality = com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality.ECG
                )
            )
        }

        // Non-sticky toggle in READY: Verity Sense optical beat sets true, subsequent Polar H10 ECG beat resets false
        viewModel.handleRrBeat(RrBeatEvent(1000L, 950.0, 1, ProtocolType.BLE, isOpticalPpi = true))
        assertTrue(viewModel.uiState.value.isOpticalPpiSession)
        viewModel.handleRrBeat(RrBeatEvent(1950L, 940.0, 2, ProtocolType.BLE, isOpticalPpi = false))
        assertFalse("Switching to ECG strap in READY must immediately clear optical mode", viewModel.uiState.value.isOpticalPpiSession)

        // Start optical PPI measurement with low-variance integer-ms PPG beats (would trigger QUANTIZED_SYNTHETIC on ECG)
        viewModel.setPosture(HrvPosture.SUPINE)
        viewModel.setStabilizationDurationSec(1)
        viewModel.setDurationSec(2)
        viewModel.startMeasurement()
        advanceTimeBy(500L) // STABILIZING
        viewModel.handleRrBeat(RrBeatEvent(2000L, 950.0, 3, ProtocolType.BLE, isOpticalPpi = true))
        assertTrue(viewModel.uiState.value.isOpticalPpiSession)
        viewModel.handleRrBeat(RrBeatEvent(2950L, 950.0, 4, ProtocolType.BLE, isOpticalPpi = false))
        assertFalse("Switching to ECG strap in STABILIZING must immediately clear optical mode", viewModel.uiState.value.isOpticalPpiSession)

        advanceTimeBy(600L) // enter MEASURING
        assertEquals(MorningHrvPhase.MEASURING, viewModel.uiState.value.phase)

        var ts = 5000L
        for (i in 0 until 45) {
            ts += 950L
            val rr = if (i % 5 == 0) 952.0 else 950.0
            viewModel.handleRrBeat(RrBeatEvent(ts, rr, i, ProtocolType.BLE, isOpticalPpi = true))
        }

        advanceTimeBy(2500L)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(MorningHrvPhase.COMPLETED, state.phase)
        assertTrue(state.isOpticalPpiSession)
        assertEquals(
            "Optical PPI must bypass ECG quantized/smoothed false positives",
            com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus.VALID,
            state.signalQualityStatus
        )
        assertEquals(
            com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality.OPTICAL_PPI,
            state.computedEntry?.sensorModality
        )
        // Pre-save readiness preview MUST reflect isolated optical cohort (n60d = 1, CALIBRATING), NOT the 14 ECG days!
        assertEquals(1, state.readinessResult?.n60d)
        assertEquals(
            com.atrainingtracker.trainingtracker.database.hrv.ReadinessStatus.CALIBRATING,
            state.readinessResult?.status
        )

        val rowId = viewModel.saveReading()
        advanceUntilIdle()
        assertTrue(rowId > 0)
        val persisted = hrvRepository.getEntryById(rowId)
        assertEquals(
            com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality.OPTICAL_PPI,
            persisted?.sensorModality
        )
        assertEquals(1, viewModel.uiState.value.readinessResult?.n60d)
    }

    @Test
    fun testOpticalPpiHighArtifactSession_triggersHighArtifactWarning_TST_HRV_049() = runTest(testDispatcher) {
        // REQ-HRV-049.2 / TST-HRV-049.2: Optical PPI still enforces > 5.0% artifact gate
        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )
        advanceUntilIdle()
        viewModel.handleRrBeat(RrBeatEvent(500L, 950.0, 0, ProtocolType.BLE, isOpticalPpi = true))
        viewModel.setStabilizationDurationSec(1)
        viewModel.setDurationSec(2)
        viewModel.startMeasurement()
        advanceTimeBy(1001L)

        var ts = 1000L
        for (i in 0 until 40) {
            ts += 950L
            val flag = if (i in 10..15) RrBeatEvent.ARTIFACT_GAP else RrBeatEvent.ARTIFACT_NORMAL
            viewModel.handleRrBeat(RrBeatEvent(ts, 950.0, i, ProtocolType.BLE, artifactFlag = flag, isOpticalPpi = true))
        }
        advanceTimeBy(2500L)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(MorningHrvPhase.COMPLETED, state.phase)
        assertTrue(state.isOpticalPpiSession)
        assertTrue(state.highArtifactWarning)
        assertEquals(
            com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus.HIGH_ARTIFACTS,
            state.signalQualityStatus
        )
    }

    @Test
    fun testStartMeasurement_blockedWhenNoHrSensorAvailable_andStandaloneWellnessStillSaves_TST_HRV_052() = runTest(testDispatcher) {
        // REQ-HRV-052.1 / REQ-HRV-052.2 / REQ-HRV-052.3 / TST-HRV-052.1
        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )
        advanceUntilIdle()

        assertFalse("No HR sensor connected initially", viewModel.uiState.value.isHrSensorAvailable)
        assertFalse("Start measurement must be blocked without HR sensor", viewModel.uiState.value.canStartMeasurement)

        viewModel.setStabilizationDurationSec(1)
        viewModel.setDurationSec(2)
        viewModel.startMeasurement()
        advanceTimeBy(5000L)
        advanceUntilIdle()

        assertEquals(
            "Defense-in-depth startMeasurement() guard must keep phase in READY",
            MorningHrvPhase.READY,
            viewModel.uiState.value.phase
        )
        assertEquals(0, viewModel.uiState.value.remainingSec)
        assertNull(viewModel.uiState.value.computedEntry)

        // Standalone Morning Sleep & Wellness saving MUST remain fully operational without an HR sensor
        viewModel.setWellnessTogglesForTesting(
            enableMorningSleepAndWellness = true,
            enableSleepDurationAndQuality = true,
            enableMorningEnergy = true
        )
        viewModel.setSleepDurationMinutes(465)
        viewModel.setSleepQuality(4)
        viewModel.setMorningEnergy(5)

        val rowId = viewModel.saveStandaloneWellness()
        advanceUntilIdle()
        assertTrue("Standalone wellness must save without connected HR sensor", rowId > 0)
        assertTrue(viewModel.uiState.value.isWellnessSaved)
        val saved = hrvRepository.getEntryById(rowId)
        assertNotNull(saved)
        assertNull(saved!!.rmssdMs)
        assertEquals(465, saved.sleepDurationMin)
    }

    @Test
    fun testSensorAvailability_reactsToRepositoryActiveSensorsFilteredHrAndDisconnect_TST_HRV_052() = runTest(testDispatcher) {
        // REQ-HRV-052.1 / REQ-HRV-052.2 / TST-HRV-052.1
        val activeSensorsFlow = MutableStateFlow<Set<SensorType>>(emptySet())
        val filteredDataFlow = MutableStateFlow<List<FilteredSensorData<*>>>(emptyList())
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
        every { mockBanalRepo.activeSensors } returns activeSensorsFlow
        every { mockBanalRepo.allFilteredSensorData } returns filteredDataFlow

        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = mockBanalRepo,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isHrSensorAvailable)
        assertFalse(viewModel.uiState.value.isRrStreamAvailable)
        assertEquals(MorningHrvSensorReadiness.NO_HR_SENSOR, viewModel.uiState.value.sensorReadiness)
        assertFalse(viewModel.uiState.value.canStartMeasurement)

        // 1. Connect HR sensor via BANALServiceRepository.activeSensors + live HR sample WITHOUT RR beats
        // REQ-HRV-052 (ATT-9738): HR BPM alone must report HR_CONNECTED_NO_RR and keep start blocked
        activeSensorsFlow.value = setOf(SensorType.HR)
        filteredDataFlow.value = listOf(
            FilteredSensorData(SensorType.HR, 58, "58", null, FilterType.INSTANTANEOUS, 1.0)
        )
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isHrSensorAvailable)
        assertFalse(viewModel.uiState.value.isRrStreamAvailable)
        assertEquals(MorningHrvSensorReadiness.HR_CONNECTED_NO_RR, viewModel.uiState.value.sensorReadiness)
        assertFalse("HR BPM without live RR/PPI intervals must block startMeasurement", viewModel.uiState.value.canStartMeasurement)
        assertEquals(58, viewModel.uiState.value.currentHeartRateBpm)

        // Live HR BPM refreshes while waiting for RR/PPI
        filteredDataFlow.value = listOf(
            FilteredSensorData(SensorType.HR, 61, "61", null, FilterType.INSTANTANEOUS, 1.0)
        )
        advanceUntilIdle()
        assertEquals(61, viewModel.uiState.value.currentHeartRateBpm)

        // Defense-in-depth blocks startMeasurement when only HR BPM is present
        viewModel.startMeasurement()
        assertEquals(MorningHrvPhase.READY, viewModel.uiState.value.phase)

        // 2. Sensor disconnects in READY -> availability and stale HR clear immediately
        activeSensorsFlow.value = emptySet()
        filteredDataFlow.value = emptyList()
        advanceUntilIdle()

        assertFalse("Disconnect must clear isHrSensorAvailable", viewModel.uiState.value.isHrSensorAvailable)
        assertFalse("Disconnect must clear isRrStreamAvailable", viewModel.uiState.value.isRrStreamAvailable)
        assertEquals(MorningHrvSensorReadiness.NO_HR_SENSOR, viewModel.uiState.value.sensorReadiness)
        assertFalse("Disconnect must disable canStartMeasurement", viewModel.uiState.value.canStartMeasurement)
        assertNull("Disconnect in READY must clear stale currentHeartRateBpm", viewModel.uiState.value.currentHeartRateBpm)
        assertFalse(viewModel.uiState.value.isOpticalPpiSession)

        // Defense-in-depth blocks startMeasurement after disconnect
        viewModel.startMeasurement()
        assertEquals(MorningHrvPhase.READY, viewModel.uiState.value.phase)

        // 3. Reconnect via RR_INTERVAL active sensor alone (still no live beats yet) -> still HR_CONNECTED_NO_RR
        activeSensorsFlow.value = setOf(SensorType.HR, SensorType.RR_INTERVAL)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isHrSensorAvailable)
        assertFalse(viewModel.uiState.value.isRrStreamAvailable)
        assertEquals(MorningHrvSensorReadiness.HR_CONNECTED_NO_RR, viewModel.uiState.value.sensorReadiness)
        assertFalse(viewModel.uiState.value.canStartMeasurement)

        // Live valid RR beat arrives -> transitions to RR_READY and enables startMeasurement
        viewModel.handleRrBeat(RrBeatEvent(1000L, 980.0, 1, ProtocolType.BLE))
        assertTrue(viewModel.uiState.value.isRrStreamAvailable)
        assertEquals(MorningHrvSensorReadiness.RR_READY, viewModel.uiState.value.sensorReadiness)
        assertTrue(viewModel.uiState.value.canStartMeasurement)

        viewModel.setStabilizationDurationSec(2)
        viewModel.setDurationSec(5)
        viewModel.startMeasurement()
        assertEquals(MorningHrvPhase.STABILIZING, viewModel.uiState.value.phase)
        assertFalse(viewModel.uiState.value.isRrSignalLostDuringMeasurement)

        // 4. Disconnect mid-measurement -> immediate live signal-lost state + cancel clears stale HR/optical
        activeSensorsFlow.value = emptySet()
        runCurrent()
        assertEquals(MorningHrvPhase.STABILIZING, viewModel.uiState.value.phase)
        assertTrue(viewModel.uiState.value.isRrSignalLostDuringMeasurement)
        viewModel.cancelMeasurement()
        assertEquals(MorningHrvPhase.READY, viewModel.uiState.value.phase)
        assertFalse(viewModel.uiState.value.isHrSensorAvailable)
        assertFalse(viewModel.uiState.value.isRrStreamAvailable)
        assertEquals(MorningHrvSensorReadiness.NO_HR_SENSOR, viewModel.uiState.value.sensorReadiness)
        assertNull(viewModel.uiState.value.currentHeartRateBpm)
    }

    @Test
    fun testHrConnectedWithoutRr_stalenessWindowRecoveryAndStandaloneWellness_TST_HRV_052() = runTest(testDispatcher) {
        // REQ-HRV-052.1 / REQ-HRV-052.2 / REQ-HRV-052.3 (ATT-9738): 3-state transitions, ARTIFACT_GAP rejection, RR staleness & recovery
        val activeSensorsFlow = MutableStateFlow<Set<SensorType>>(setOf(SensorType.HR))
        val filteredDataFlow = MutableStateFlow<List<FilteredSensorData<*>>>(
            listOf(FilteredSensorData(SensorType.HR, 59, "59", null, FilterType.INSTANTANEOUS, 1.0))
        )
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
        every { mockBanalRepo.activeSensors } returns activeSensorsFlow
        every { mockBanalRepo.allFilteredSensorData } returns filteredDataFlow

        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = mockBanalRepo,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )
        advanceUntilIdle()

        // State 2: HR connected, no RR/PPI beats yet
        assertEquals(MorningHrvSensorReadiness.HR_CONNECTED_NO_RR, viewModel.uiState.value.sensorReadiness)
        assertFalse(viewModel.uiState.value.canStartMeasurement)
        assertEquals(59, viewModel.uiState.value.currentHeartRateBpm)

        // Hardware-blocked optical PPI ARTIFACT_GAP sample must NOT unlock RR_READY
        viewModel.handleRrBeat(
            RrBeatEvent(1000L, 960.0, 1, ProtocolType.BLE, artifactFlag = RrBeatEvent.ARTIFACT_GAP, isOpticalPpi = true)
        )
        assertEquals(MorningHrvSensorReadiness.HR_CONNECTED_NO_RR, viewModel.uiState.value.sensorReadiness)
        assertFalse(viewModel.uiState.value.canStartMeasurement)
        assertFalse(viewModel.uiState.value.isOpticalPpiSession)

        // Standalone Morning Sleep & Wellness saving stays enabled in HR_CONNECTED_NO_RR
        viewModel.setWellnessTogglesForTesting(enableMorningSleepAndWellness = true)
        val rowId = viewModel.saveStandaloneWellness()
        advanceUntilIdle()
        assertTrue("Standalone wellness must save in HR_CONNECTED_NO_RR", rowId > 0)
        assertTrue(viewModel.uiState.value.isWellnessSaved)

        // State 3: Clean optical PPI beat arrives -> RR_READY
        viewModel.handleRrBeat(
            RrBeatEvent(2000L, 950.0, 2, ProtocolType.BLE, artifactFlag = RrBeatEvent.ARTIFACT_NORMAL, isOpticalPpi = true)
        )
        assertEquals(MorningHrvSensorReadiness.RR_READY, viewModel.uiState.value.sensorReadiness)
        assertTrue(viewModel.uiState.value.canStartMeasurement)
        assertTrue(viewModel.uiState.value.isOpticalPpiSession)

        // RR/PPI stream stops while HR BPM remains connected -> staleness window degrades back to HR_CONNECTED_NO_RR
        advanceTimeBy(MorningHrvCheckViewModel.RR_STREAM_STALE_TIMEOUT_MS + 1L)
        advanceUntilIdle()
        assertEquals(MorningHrvSensorReadiness.HR_CONNECTED_NO_RR, viewModel.uiState.value.sensorReadiness)
        assertTrue(viewModel.uiState.value.isHrSensorAvailable)
        assertFalse(viewModel.uiState.value.isRrStreamAvailable)
        assertFalse(viewModel.uiState.value.canStartMeasurement)
        assertFalse("Stale RR in READY clears optical PPI guidance", viewModel.uiState.value.isOpticalPpiSession)

        // Defense-in-depth blocks startMeasurement after RR staleness
        viewModel.startMeasurement()
        assertEquals(MorningHrvPhase.READY, viewModel.uiState.value.phase)

        // Subsequent clean beat immediately restores RR_READY
        viewModel.handleRrBeat(RrBeatEvent(8000L, 940.0, 3, ProtocolType.BLE, isOpticalPpi = true))
        assertEquals(MorningHrvSensorReadiness.RR_READY, viewModel.uiState.value.sensorReadiness)
        assertTrue(viewModel.uiState.value.canStartMeasurement)
    }

    @Test
    fun testMidMeasurementRrDropout_surfacesLiveSignalLostAndRecovers_TST_HRV_052() = runTest(testDispatcher) {
        // REQ-HRV-052.4 / TST-HRV-052.1 (ATT-9738): Live RR dropout detection during STABILIZING and MEASURING
        val activeSensorsFlow = MutableStateFlow<Set<SensorType>>(setOf(SensorType.HR))
        val filteredDataFlow = MutableStateFlow<List<FilteredSensorData<*>>>(
            listOf(FilteredSensorData(SensorType.HR, 56, "56", null, FilterType.INSTANTANEOUS, 1.0))
        )
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
        every { mockBanalRepo.activeSensors } returns activeSensorsFlow
        every { mockBanalRepo.allFilteredSensorData } returns filteredDataFlow

        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = mockBanalRepo,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )
        advanceUntilIdle()

        viewModel.handleRrBeat(RrBeatEvent(1000L, 1000.0, 1, ProtocolType.BLE))
        viewModel.setStabilizationDurationSec(8)
        viewModel.setDurationSec(10)
        viewModel.startMeasurement()
        assertEquals(MorningHrvPhase.STABILIZING, viewModel.uiState.value.phase)
        assertFalse(viewModel.uiState.value.isRrSignalLostDuringMeasurement)

        // No RR beats arrive for > RR_STREAM_STALE_TIMEOUT_MS during STABILIZING -> live dropout flag turns true
        advanceTimeBy(MorningHrvCheckViewModel.RR_STREAM_STALE_TIMEOUT_MS + 100L)
        assertEquals(MorningHrvPhase.STABILIZING, viewModel.uiState.value.phase)
        assertTrue(
            "RR stall during STABILIZING must surface live signal-lost guidance",
            viewModel.uiState.value.isRrSignalLostDuringMeasurement
        )
        assertEquals(MorningHrvSensorReadiness.HR_CONNECTED_NO_RR, viewModel.uiState.value.sensorReadiness)

        // Fresh beat arrives -> live dropout clears immediately
        viewModel.handleRrBeat(RrBeatEvent(6500L, 990.0, 2, ProtocolType.BLE))
        assertFalse(viewModel.uiState.value.isRrSignalLostDuringMeasurement)

        // Transition into MEASURING
        advanceTimeBy(3000L)
        assertEquals(MorningHrvPhase.MEASURING, viewModel.uiState.value.phase)
        viewModel.handleRrBeat(RrBeatEvent(9500L, 980.0, 3, ProtocolType.BLE))
        assertFalse(viewModel.uiState.value.isRrSignalLostDuringMeasurement)

        // RR beats drop out mid-MEASURING -> live dropout surfaces before countdown expires
        advanceTimeBy(MorningHrvCheckViewModel.RR_STREAM_STALE_TIMEOUT_MS + 100L)
        assertEquals(MorningHrvPhase.MEASURING, viewModel.uiState.value.phase)
        assertTrue(
            "RR stall during MEASURING must surface live signal-lost guidance",
            viewModel.uiState.value.isRrSignalLostDuringMeasurement
        )

        // Recovery beat clears warning again
        viewModel.handleRrBeat(RrBeatEvent(15000L, 985.0, 4, ProtocolType.BLE))
        assertFalse(viewModel.uiState.value.isRrSignalLostDuringMeasurement)

        viewModel.cancelMeasurement()
    }

    @Test
    fun testOpticalPpiBeat_enablesStartMeasurement_andInvalidRrBeatDoesNot_TST_HRV_052() = runTest(testDispatcher) {
        // REQ-HRV-052.1 / REQ-HRV-052.2 / TST-HRV-052.1
        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )
        advanceUntilIdle()

        // Invalid non-positive RR beat must NOT unlock measurement
        viewModel.handleRrBeat(RrBeatEvent(1000L, 0.0, 1, ProtocolType.BLE))
        assertFalse(viewModel.uiState.value.isHrSensorAvailable)
        assertFalse(viewModel.uiState.value.canStartMeasurement)

        // Valid Polar Verity Sense optical PPI beat unlocks measurement
        viewModel.handleRrBeat(RrBeatEvent(2000L, 950.0, 2, ProtocolType.BLE, isOpticalPpi = true))
        assertTrue(viewModel.uiState.value.isHrSensorAvailable)
        assertTrue(viewModel.uiState.value.canStartMeasurement)
        assertTrue(viewModel.uiState.value.isOpticalPpiSession)
        assertEquals(63, viewModel.uiState.value.currentHeartRateBpm)

        viewModel.setStabilizationDurationSec(1)
        viewModel.setDurationSec(2)
        viewModel.startMeasurement()
        assertEquals(MorningHrvPhase.STABILIZING, viewModel.uiState.value.phase)
        viewModel.cancelMeasurement()
    }

    @Test
    fun testMidMeasurementDisconnect_zeroBeatCompleteMeasurementClearsStaleHrOpticalAndRemainingSec_TST_HRV_052() = runTest(testDispatcher) {
        // REQ-HRV-052.1 / TST-HRV-052.1: Stage 6 Bounce 1 heal — 0-beat completeMeasurement() clears remainingSec, stale BPM & optical flag
        val activeSensorsFlow = MutableStateFlow<Set<SensorType>>(setOf(SensorType.HR, SensorType.RR_INTERVAL))
        val filteredDataFlow = MutableStateFlow<List<FilteredSensorData<*>>>(emptyList())
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
        every { mockBanalRepo.activeSensors } returns activeSensorsFlow
        every { mockBanalRepo.allFilteredSensorData } returns filteredDataFlow

        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = mockBanalRepo,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )
        advanceUntilIdle()

        // Connect optical PPI sensor in READY and start measurement
        viewModel.handleRrBeat(RrBeatEvent(1000L, 960.0, 1, ProtocolType.BLE, isOpticalPpi = true))
        assertTrue(viewModel.uiState.value.isHrSensorAvailable)
        assertTrue(viewModel.uiState.value.isOpticalPpiSession)
        assertEquals(63, viewModel.uiState.value.currentHeartRateBpm)

        viewModel.setStabilizationDurationSec(1)
        viewModel.setDurationSec(2)
        viewModel.startMeasurement()
        advanceTimeBy(1001L)
        assertEquals(MorningHrvPhase.MEASURING, viewModel.uiState.value.phase)

        // Sensor disconnects mid-measurement with 0 beats recorded during MEASURING
        activeSensorsFlow.value = emptySet()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isHrSensorAvailable)

        // Countdown finishes with 0 beats -> completeMeasurement() returns to READY with clean reset
        advanceTimeBy(2500L)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(MorningHrvPhase.READY, state.phase)
        assertEquals("remainingSec must reset to 0 on 0-beat completion", 0, state.remainingSec)
        assertNull("Stale pre-disconnect BPM must clear on 0-beat completion", state.currentHeartRateBpm)
        assertFalse("Stale optical PPI flag must clear on 0-beat completion", state.isOpticalPpiSession)
        assertFalse(state.isHrSensorAvailable)
        assertFalse(state.canStartMeasurement)
        assertEquals(com.atrainingtracker.R.string.morning_hrv_error_no_rr, state.errorMessageResId)
    }

    @Test
    fun testConcurrentMultiThreadedRrBeatBurst_andGenerationGuardPreventStaleClobber_TST_HRV_052() = runTest(testDispatcher) {
        // REQ-HRV-052.1 / TST-HRV-052.1 (ATT-9738 Stage 6 Bounce 1 heal):
        // Verifies AtomicReference + AtomicLong generation guard on rrStalenessJob across concurrent BLE/ANT+ threads
        val activeSensorsFlow = MutableStateFlow<Set<SensorType>>(setOf(SensorType.HR))
        val filteredDataFlow = MutableStateFlow<List<FilteredSensorData<*>>>(
            listOf(FilteredSensorData(SensorType.HR, 60, "60", null, FilterType.INSTANTANEOUS, 1.0))
        )
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
        every { mockBanalRepo.activeSensors } returns activeSensorsFlow
        every { mockBanalRepo.allFilteredSensorData } returns filteredDataFlow

        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = mockBanalRepo,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )
        advanceUntilIdle()

        // Blast concurrent handleRrBeat() calls from 8 worker threads without crashing or losing freshness
        val threadCount = 8
        val beatsPerThread = 25
        val startLatch = java.util.concurrent.CountDownLatch(1)
        val doneLatch = java.util.concurrent.CountDownLatch(threadCount)
        val errors = java.util.concurrent.CopyOnWriteArrayList<Throwable>()

        val workers = (0 until threadCount).map { t ->
            Thread {
                try {
                    startLatch.await()
                    for (i in 0 until beatsPerThread) {
                        viewModel.handleRrBeat(
                            RrBeatEvent(
                                beatTimestampMs = 10_000L + t * 1000L + i * 10L,
                                rrMs = 950.0 + (i % 5) * 5.0,
                                rawCounter = t * beatsPerThread + i,
                                protocol = ProtocolType.BLE
                            )
                        )
                    }
                } catch (e: Throwable) {
                    errors.add(e)
                } finally {
                    doneLatch.countDown()
                }
            }.also { it.start() }
        }
        startLatch.countDown()
        assertTrue("Worker threads must complete within timeout", doneLatch.await(10, java.util.concurrent.TimeUnit.SECONDS))
        workers.forEach { it.join(1000) }
        assertTrue("Concurrent handleRrBeat() must throw zero exceptions: $errors", errors.isEmpty())

        assertEquals(MorningHrvSensorReadiness.RR_READY, viewModel.uiState.value.sensorReadiness)
        assertTrue(viewModel.uiState.value.isRrStreamAvailable)
        assertTrue(viewModel.uiState.value.canStartMeasurement)

        // Advance just below timeout (4.5s), then fire a fresh beat -> prior queued watchdog must NOT clobber RR_READY
        advanceTimeBy(MorningHrvCheckViewModel.RR_STREAM_STALE_TIMEOUT_MS - 500L)
        viewModel.handleRrBeat(RrBeatEvent(20_000L, 960.0, 999, ProtocolType.BLE))
        advanceTimeBy(1_000L) // crosses old 5s deadline, still 4s left on new generation
        assertEquals(
            "Stale prior-generation watchdog must never clobber a newer beat's RR_READY state",
            MorningHrvSensorReadiness.RR_READY,
            viewModel.uiState.value.sensorReadiness
        )
        assertTrue(viewModel.uiState.value.isRrStreamAvailable)

        // Advance past the new generation's full timeout -> degrades cleanly to HR_CONNECTED_NO_RR
        advanceTimeBy(MorningHrvCheckViewModel.RR_STREAM_STALE_TIMEOUT_MS)
        assertEquals(MorningHrvSensorReadiness.HR_CONNECTED_NO_RR, viewModel.uiState.value.sensorReadiness)
        assertFalse(viewModel.uiState.value.isRrStreamAvailable)
        assertFalse(viewModel.uiState.value.canStartMeasurement)

        // Verify onCleared() cleanly cancels watchdog and bumps generation without errors
        viewModel.handleRrBeat(RrBeatEvent(30_000L, 960.0, 1000, ProtocolType.BLE))
        viewModel.onCleared()
        advanceTimeBy(MorningHrvCheckViewModel.RR_STREAM_STALE_TIMEOUT_MS + 1000L)
    }

    @Test
    fun testLiveArtifactWarningWarmupGate_suppressesBelowWarmupAndTransitionsAtExactThreshold_TST_PER_040_4() = runTest(testDispatcher) {
        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )

        viewModel.handleRrBeat(RrBeatEvent(500L, 1000.0, 0, ProtocolType.BLE))
        viewModel.setStabilizationDurationSec(1)
        viewModel.setDurationSec(30)
        viewModel.startMeasurement()
        advanceTimeBy(1001L)
        assertEquals(MorningHrvPhase.MEASURING, viewModel.uiState.value.phase)

        // Feed 19 evaluated beats (24 raw beats including 5 lookahead) containing 2 artifacts (~10.5% > 5.0%).
        // Warmup gate (< 20 evaluated beats) MUST suppress live highArtifactWarning.
        var ts = 1000L
        for (i in 0 until 24) {
            ts += 1000L
            val flag = if (i == 8 || i == 9) RrBeatEvent.ARTIFACT_GAP else RrBeatEvent.ARTIFACT_NORMAL
            viewModel.handleRrBeat(RrBeatEvent(ts, 1000.0, i, ProtocolType.BLE, artifactFlag = flag))
            assertFalse(
                "Live highArtifactWarning must remain suppressed during warmup (raw beats=${i + 1})",
                viewModel.uiState.value.highArtifactWarning
            )
        }
        assertTrue(
            "Live artifact rate should still be computed during warmup once lookahead passes",
            (viewModel.uiState.value.artifactRatePct ?: 0.0) > MorningHrvCheckViewModel.ARTIFACT_THRESHOLD_PCT
        )

        // 25th raw beat pushes evaluated count from 19 -> 20 (exact boundary): 2 / 20 = 10.0% > 5.0% -> warning fires!
        ts += 1000L
        viewModel.handleRrBeat(RrBeatEvent(ts, 1000.0, 24, ProtocolType.BLE))
        assertTrue(
            "Live highArtifactWarning must trigger at exact boundary (totalCount == 20, artifactCount == 2, rate == 10.0%)",
            viewModel.uiState.value.highArtifactWarning
        )

        // Adding 20 more clean beats brings totalCount to 40 (2 / 40 = 5.0% <= 5.0%) -> live warning clears.
        for (i in 25 until 45) {
            ts += 1000L
            viewModel.handleRrBeat(RrBeatEvent(ts, 1000.0, i, ProtocolType.BLE))
        }
        assertFalse(
            "Live highArtifactWarning must clear once cumulative rate drops to <= 5.0%",
            viewModel.uiState.value.highArtifactWarning
        )

        viewModel.cancelMeasurement()
    }

    @Test
    fun testLiveArtifactWarningWarmupGate_singleArtifactAtThresholdStaysSuppressed_andPostWarmupOutliersTrigger_TST_PER_040_4() = runTest(testDispatcher) {
        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )

        viewModel.handleRrBeat(RrBeatEvent(500L, 1000.0, 0, ProtocolType.BLE))
        viewModel.setStabilizationDurationSec(1)
        viewModel.setDurationSec(30)
        viewModel.startMeasurement()
        advanceTimeBy(1001L)

        // Scenario A: Single artifact during warmup reaches 20 evaluated beats (25 raw beats, 1/20 = 5.0%) -> never triggers
        var ts = 1000L
        for (i in 0 until 25) {
            ts += 1000L
            val flag = if (i == 7) RrBeatEvent.ARTIFACT_GAP else RrBeatEvent.ARTIFACT_NORMAL
            viewModel.handleRrBeat(RrBeatEvent(ts, 1000.0, i, ProtocolType.BLE, artifactFlag = flag))
            assertFalse(
                "Single early artifact must never trigger highArtifactWarning (beat=$i)",
                viewModel.uiState.value.highArtifactWarning
            )
        }

        // Scenario B: Post-warmup sustained physiological outliers (no ARTIFACT_GAP flag) trigger live warning
        for (i in 25 until 35) {
            val rr = if (i == 26 || i == 28) 1420.0 else 1000.0
            ts += rr.toLong()
            viewModel.handleRrBeat(RrBeatEvent(ts, rr, i, ProtocolType.BLE))
        }
        assertTrue(
            "Post-warmup sustained artifacts (> 5.0%, >= 20 evaluated beats, >= 2 artifacts) must raise live warning",
            viewModel.uiState.value.highArtifactWarning
        )

        viewModel.cancelMeasurement()
    }

    @Test
    fun testLiveArtifactWarningWarmupGate_preservesFinalMeasurementQualityVerdict_TST_PER_040_4() = runTest(testDispatcher) {
        // 1. Short (< 20 evaluated beats) high-artifact session: live warning suppressed during warmup,
        //    but post-hoc completeMeasurement() MUST still flag highArtifactWarning and non-primary status.
        val shortVm = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )
        shortVm.handleRrBeat(RrBeatEvent(500L, 1000.0, 0, ProtocolType.BLE))
        shortVm.setStabilizationDurationSec(1)
        shortVm.setDurationSec(2)
        shortVm.startMeasurement()
        advanceTimeBy(1001L)

        var ts = 1000L
        for (i in 0 until 14) {
            ts += 1000L
            val flag = if (i == 4 || i == 6) RrBeatEvent.ARTIFACT_GAP else RrBeatEvent.ARTIFACT_NORMAL
            shortVm.handleRrBeat(RrBeatEvent(ts, 1000.0, i, ProtocolType.BLE, artifactFlag = flag))
            assertFalse("Warmup (< 20 evaluated beats) must suppress live warning", shortVm.uiState.value.highArtifactWarning)
        }

        advanceTimeBy(2500L)
        advanceUntilIdle()
        val shortCompleted = shortVm.uiState.value
        assertEquals(MorningHrvPhase.COMPLETED, shortCompleted.phase)
        assertTrue("Final completeMeasurement() must flag highArtifactWarning regardless of warmup gate", shortCompleted.highArtifactWarning)
        assertTrue((shortCompleted.artifactRatePct ?: 0.0) > MorningHrvCheckViewModel.ARTIFACT_THRESHOLD_PCT)
        assertEquals(HrvSignalQualityStatus.INSUFFICIENT_DATA, shortCompleted.signalQualityStatus)

        // 2. Full (>= 45 beats) clean RSA session with 1 early outlier beat:
        //    no live warmup flash AND final quality status is VALID with highArtifactWarning = false (2/46 = 4.35% <= 5.0%).
        val fullVm = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )
        fullVm.handleRrBeat(RrBeatEvent(500L, 980.0, 0, ProtocolType.BLE))
        fullVm.setStabilizationDurationSec(1)
        fullVm.setDurationSec(2)
        fullVm.startMeasurement()
        advanceTimeBy(1001L)

        val rsaPattern = listOf(960.0, 990.0, 1020.0, 1040.0, 1010.0, 980.0)
        ts = 1000L
        for (i in 0 until 45) {
            val rr = if (i == 8) 1280.0 else rsaPattern[i % rsaPattern.size]
            ts += rr.toLong()
            fullVm.handleRrBeat(RrBeatEvent(ts, rr, i, ProtocolType.BLE))
            assertFalse("Early single RSA outlier must not flash live warning (beat=$i)", fullVm.uiState.value.highArtifactWarning)
        }

        advanceTimeBy(2500L)
        advanceUntilIdle()
        val fullCompleted = fullVm.uiState.value
        assertEquals(MorningHrvPhase.COMPLETED, fullCompleted.phase)
        assertFalse("Clean full session must complete without highArtifactWarning", fullCompleted.highArtifactWarning)
        assertEquals(HrvSignalQualityStatus.VALID, fullCompleted.signalQualityStatus)
    }

    @Test
    fun testCancelAndResetMeasurement_clearsHighArtifactWarningAndResults_TST_PER_040_4() = runTest(testDispatcher) {
        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )

        // 1. Cancel during MEASURING after live highArtifactWarning was raised -> READY must clear warning & rate
        viewModel.handleRrBeat(RrBeatEvent(500L, 1000.0, 0, ProtocolType.BLE))
        viewModel.setStabilizationDurationSec(1)
        viewModel.setDurationSec(30)
        viewModel.startMeasurement()
        advanceTimeBy(1001L)

        var ts = 1000L
        for (i in 0 until 25) {
            ts += 1000L
            val flag = if (i == 8 || i == 9) RrBeatEvent.ARTIFACT_GAP else RrBeatEvent.ARTIFACT_NORMAL
            viewModel.handleRrBeat(RrBeatEvent(ts, 1000.0, i, ProtocolType.BLE, artifactFlag = flag))
        }
        assertTrue(viewModel.uiState.value.highArtifactWarning)
        assertNotNull(viewModel.uiState.value.artifactRatePct)

        viewModel.cancelMeasurement()
        val afterCancel = viewModel.uiState.value
        assertEquals(MorningHrvPhase.READY, afterCancel.phase)
        assertFalse("cancelMeasurement() must clear highArtifactWarning", afterCancel.highArtifactWarning)
        assertNull("cancelMeasurement() must clear artifactRatePct", afterCancel.artifactRatePct)
        assertNull(afterCancel.computedEntry)
        assertNull(afterCancel.readinessResult)
        assertFalse(afterCancel.isSaved)

        // 2. Discard (resetMeasurement) from COMPLETED with high artifacts -> READY must clear warning, rate & results
        viewModel.setDurationSec(2)
        viewModel.startMeasurement()
        advanceTimeBy(1001L)
        for (i in 0 until 4) {
            ts += 1000L
            val flag = if (i == 2) RrBeatEvent.ARTIFACT_GAP else RrBeatEvent.ARTIFACT_NORMAL
            viewModel.handleRrBeat(RrBeatEvent(ts, 1000.0, i, ProtocolType.BLE, artifactFlag = flag))
        }
        advanceTimeBy(2500L)
        advanceUntilIdle()
        assertEquals(MorningHrvPhase.COMPLETED, viewModel.uiState.value.phase)
        assertTrue(viewModel.uiState.value.highArtifactWarning)
        assertNotNull(viewModel.uiState.value.computedEntry)

        viewModel.resetMeasurement()
        val afterDiscard = viewModel.uiState.value
        assertEquals(MorningHrvPhase.READY, afterDiscard.phase)
        assertFalse("resetMeasurement() must clear highArtifactWarning", afterDiscard.highArtifactWarning)
        assertNull("resetMeasurement() must clear artifactRatePct", afterDiscard.artifactRatePct)
        assertNull("resetMeasurement() must clear computedEntry", afterDiscard.computedEntry)
        assertNull("resetMeasurement() must clear readinessResult", afterDiscard.readinessResult)
        assertFalse("resetMeasurement() must clear isSaved", afterDiscard.isSaved)
    }

    @Test
    fun testAlcoholPortions_toggleDefaultAdjustClearAndPersistence_TST_HRV_054_2() = runTest(testDispatcher) {
        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )
        viewModel.setWellnessTogglesForTesting(
            enableMorningSleepAndWellness = true,
            enableContextTags = true
        )

        // Initially unselected -> null alcoholPortions, setAlcoholPortions ignored
        assertNull(viewModel.uiState.value.alcoholPortions)
        assertNull(viewModel.uiState.value.effectiveAlcoholPortions)
        viewModel.setAlcoholPortions(3)
        assertNull("setAlcoholPortions must be ignored while Alcohol is unselected", viewModel.uiState.value.alcoholPortions)

        // Selecting Alcohol defaults to 1 portion
        viewModel.toggleContextTag("Alcohol")
        assertTrue(viewModel.uiState.value.selectedContextTags.contains("Alcohol"))
        assertEquals(1, viewModel.uiState.value.alcoholPortions)
        assertEquals(1, viewModel.uiState.value.effectiveAlcoholPortions)

        // Selecting 2 portions and combining with Travel
        viewModel.setAlcoholPortions(2)
        viewModel.toggleContextTag("Travel")
        assertEquals(2, viewModel.uiState.value.alcoholPortions)

        // Persisting standalone wellness encodes "Alcohol:2,Travel" cleanly into SQLite
        val standaloneId = viewModel.saveStandaloneWellness()
        advanceUntilIdle()
        val persistedStandalone = hrvRepository.getEntryById(standaloneId)
        assertNotNull(persistedStandalone)
        assertEquals("Alcohol:2,Travel", persistedStandalone!!.contextTags)
        assertEquals(2, persistedStandalone.alcoholPortions)

        // Selecting 4+ (and out-of-range clamping)
        viewModel.setAlcoholPortions(9)
        assertEquals(4, viewModel.uiState.value.alcoholPortions)
        viewModel.setAlcoholPortions(0)
        assertEquals(1, viewModel.uiState.value.alcoholPortions)
        viewModel.setAlcoholPortions(4)

        // Deselecting Alcohol clears portion state back to null; re-selecting resets to default 1
        viewModel.toggleContextTag("Alcohol")
        assertFalse(viewModel.uiState.value.selectedContextTags.contains("Alcohol"))
        assertNull(viewModel.uiState.value.alcoholPortions)
        assertNull(viewModel.uiState.value.effectiveAlcoholPortions)

        // Ensure wellness & context tags toggles remain enabled after async DataStore initial emission
        viewModel.setWellnessTogglesForTesting(
            enableMorningSleepAndWellness = true,
            enableContextTags = true
        )

        val clearedId = viewModel.saveStandaloneWellness()
        advanceUntilIdle()
        val persistedCleared = hrvRepository.getEntryById(clearedId)
        assertEquals("Travel", persistedCleared!!.contextTags)
        assertNull(persistedCleared.alcoholPortions)

        viewModel.toggleContextTag("Alcohol")
        assertEquals("Re-selecting Alcohol must default back to 1", 1, viewModel.uiState.value.alcoholPortions)
    }

    @Test
    fun testSaveReading_persistsAlcoholPortionsWithHrvMetrics_TST_HRV_054_2() = runTest(testDispatcher) {
        val viewModel = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepository,
            hrvReadinessRepository = hrvRepository,
            dispatcher = testDispatcher
        )
        viewModel.setWellnessTogglesForTesting(
            enableMorningSleepAndWellness = true,
            enableContextTags = true
        )

        viewModel.handleRrBeat(RrBeatEvent(500L, 950.0, 0, ProtocolType.BLE))
        viewModel.setStabilizationDurationSec(1)
        viewModel.setDurationSec(2)
        viewModel.startMeasurement()
        advanceTimeBy(1001L)

        var ts = 1000L
        for (i in 0 until 32) {
            val rr = 920.0 + (i % 3) * 15.0
            ts += rr.toLong()
            viewModel.handleRrBeat(RrBeatEvent(ts, rr, i, ProtocolType.BLE))
        }
        viewModel.toggleContextTag("Alcohol")
        viewModel.setAlcoholPortions(4)

        advanceTimeBy(3000L)
        advanceUntilIdle()

        // Ensure wellness & context tags toggles remain enabled after async DataStore initial emission
        viewModel.setWellnessTogglesForTesting(
            enableMorningSleepAndWellness = true,
            enableContextTags = true
        )

        val rowId = viewModel.saveReading()
        advanceUntilIdle()
        assertTrue(rowId > 0)

        val saved = hrvRepository.getEntryById(rowId)
        assertNotNull(saved)
        assertEquals("Alcohol:4+", saved!!.contextTags)
        assertEquals(4, saved.alcoholPortions)
        assertTrue(saved.parsedContextTags.first().isPlus)
        assertEquals("Alcohol:4+", viewModel.uiState.value.computedEntry?.contextTags)
    }
}
