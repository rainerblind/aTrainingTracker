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
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.devices.ProtocolType
import com.atrainingtracker.banalservice.devices.RrBeatEvent
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.filters.FilteredSensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectHrvImporter
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDatabaseManager
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDbHelper
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Unit & Contract tests verifying [MorningHrvCheckViewModel] lifecycle state machine,
 * posture stickiness, zero-workout invariant, post-hoc centered filtering, and repository
 * persistence conforming to TST-PER-040 (TST-PER-040.1 .. TST-PER-040.5).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MorningHrvCheckViewModelTest {

    private lateinit var application: Application
    private lateinit var hrvRepository: HrvReadinessRepository
    private lateinit var banalRepository: BANALServiceRepository
    private val testDispatcher = StandardTestDispatcher()

    private fun newViewModel(
        banalRepo: BANALServiceRepository = banalRepository
    ): MorningHrvCheckViewModel = createMorningHrvViewModel(
        application = application,
        banalRepository = banalRepo,
        hrvRepository = hrvRepository,
        dispatcher = testDispatcher
    )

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
        val viewModel = newViewModel()

        assertEquals("Must start in READY state", MorningHrvPhase.READY, viewModel.uiState.value.phase)
        assertEquals("Initial remaining seconds must be 0", 0, viewModel.uiState.value.remainingSec)

        viewModel.handleRrBeat(RrBeatEvent(500L, 1000.0, 0, ProtocolType.BLE))
        viewModel.setStabilizationDurationSec(2)
        viewModel.setDurationSec(5)
        viewModel.startMeasurement()

        assertEquals("Must transition to STABILIZING", MorningHrvPhase.STABILIZING, viewModel.uiState.value.phase)
        assertEquals(2, viewModel.uiState.value.remainingSec)

        advanceTimeBy(1001L)
        assertEquals(1, viewModel.uiState.value.remainingSec)

        advanceTimeBy(1001L)
        assertEquals("Must transition to MEASURING", MorningHrvPhase.MEASURING, viewModel.uiState.value.phase)
        assertEquals(5, viewModel.uiState.value.remainingSec)

        viewModel.handleRrBeat(RrBeatEvent(1000L, 1000.0, 1, ProtocolType.BLE))
        viewModel.handleRrBeat(RrBeatEvent(2000L, 980.0, 2, ProtocolType.BLE))

        advanceTimeBy(3001L)
        assertEquals(2, viewModel.uiState.value.remainingSec)
        assertEquals(2, viewModel.uiState.value.beatCount)

        advanceTimeBy(3001L)
        advanceUntilIdle()

        assertEquals("Must reach COMPLETED phase", MorningHrvPhase.COMPLETED, viewModel.uiState.value.phase)
        assertNotNull("Computed entry must be present", viewModel.uiState.value.computedEntry)

        viewModel.resetMeasurement()
        assertEquals("Reset must return to READY", MorningHrvPhase.READY, viewModel.uiState.value.phase)
    }

    @Test
    fun testStickyPostureAndDurationConfiguration_TST_PER_040_2() {
        TrainingApplication.setLastHrvPosture("SEATED")
        val viewModel = newViewModel()

        assertEquals(HrvPosture.SEATED, viewModel.uiState.value.posture)

        viewModel.setPosture(HrvPosture.STANDING)
        assertEquals(HrvPosture.STANDING, viewModel.uiState.value.posture)
        assertEquals("STANDING", TrainingApplication.getLastHrvPosture())

        viewModel.setDurationSec(120)
        assertEquals(120, viewModel.uiState.value.durationSec)
    }

    @Test
    fun testSensorIngestionAndZeroWorkoutInvariant_TST_PER_040_3() = runTest(testDispatcher) {
        val viewModel = newViewModel()

        val beat = RrBeatEvent(
            beatTimestampMs = 1731222000000L,
            rrMs = 1000.0,
            rawCounter = 1,
            protocol = ProtocolType.BLE
        )
        viewModel.handleRrBeat(beat)
        assertEquals(60, viewModel.uiState.value.currentHeartRateBpm)
        assertEquals(0, viewModel.uiState.value.beatCount)

        val workoutDbFile = application.getDatabasePath("WorkoutSummaries.db")
        if (workoutDbFile.exists()) {
            val db = SQLiteDatabase.openDatabase(
                workoutDbFile.path,
                null,
                SQLiteDatabase.OPEN_READONLY
            )
            val cursor = db.rawQuery("SELECT count(*) FROM summaries", null)
            cursor.moveToFirst()
            val count = cursor.getInt(0)
            cursor.close()
            db.close()
            assertEquals("No workouts may be created during morning resting check", 0, count)
        } else {
            assertFalse("WorkoutSummaries.db must not exist when no workout was created", workoutDbFile.exists())
        }
    }

    @Test
    fun testColdStartSensorSearchAndSafeLifecycle_TST_PER_040_3() {
        val shadowApp = shadowOf(application)
        shadowApp.clearBroadcastIntents()
        val viewModel = newViewModel()

        val broadcasts = shadowApp.broadcastIntents
        assertTrue(
            "Cold start must trigger paired device search broadcast",
            broadcasts.any { it.action == TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES }
        )

        viewModel.onCleared()
    }

    @Test
    fun testPostHocCenteredFilterCalculation_TST_PER_040_4() = runTest(testDispatcher) {
        val viewModel = newViewModel()

        viewModel.handleRrBeat(RrBeatEvent(500L, 1000.0, 0, ProtocolType.BLE))
        viewModel.setStabilizationDurationSec(1)
        viewModel.setDurationSec(2)
        viewModel.startMeasurement()
        advanceTimeBy(1001L)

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
        val viewModel = newViewModel()

        viewModel.handleRrBeat(RrBeatEvent(500L, 1000.0, 0, ProtocolType.BLE))
        viewModel.setStabilizationDurationSec(1)
        viewModel.setDurationSec(2)
        viewModel.startMeasurement()
        advanceTimeBy(1001L)

        val beats = listOf(
            RrBeatEvent(1000L, 1000.0, 1, ProtocolType.BLE),
            RrBeatEvent(2000L, 1000.0, 2, ProtocolType.BLE),
            RrBeatEvent(3000L, 1000.0, 3, ProtocolType.BLE, artifactFlag = RrBeatEvent.ARTIFACT_GAP),
            RrBeatEvent(4000L, 1000.0, 4, ProtocolType.BLE)
        )
        beats.forEach { viewModel.handleRrBeat(it) }

        advanceTimeBy(2500L)
        runCurrent()
        // ATT-10004: High artifact rate with live RR enters EXTENDING; finalize manually to inspect post-hoc COMPLETED verdict
        assertEquals(MorningHrvPhase.EXTENDING, viewModel.uiState.value.phase)
        viewModel.finishExtensionNow()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(MorningHrvPhase.COMPLETED, state.phase)
        assertTrue("Artifact rate should exceed 5.0%", state.artifactRatePct != null && state.artifactRatePct > 5.0)
        assertTrue("highArtifactWarning must be true when artifact rate > 5.0%", state.highArtifactWarning)

        val rowId = viewModel.saveReading()
        assertTrue("Row ID must be valid", rowId > 0)
        assertTrue("isSaved must be true", viewModel.uiState.value.isSaved)

        val savedEntry = hrvRepository.getEntryById(rowId)
        assertNotNull("Saved entry must be retrievable from HrvReadinessRepository", savedEntry)
        assertEquals(rowId, savedEntry!!.id)
        assertFalse("High artifact reading (> 5.0%) must NOT be primary for day", savedEntry.isPrimaryForDay)
    }

    @Test
    fun testSignalQualityStatusPopulatedOnCompleteMeasurement() = runTest(testDispatcher) {
        val viewModel = newViewModel()

        viewModel.handleRrBeat(RrBeatEvent(500L, 820.0, 0, ProtocolType.BLE))
        viewModel.setStabilizationDurationSec(1)
        viewModel.setDurationSec(2)
        viewModel.startMeasurement()
        advanceTimeBy(1001L)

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
        val viewModel = newViewModel()

        viewModel.handleRrBeat(RrBeatEvent(500L, 1000.0, 0, ProtocolType.BLE))
        viewModel.setStabilizationDurationSec(1)
        viewModel.setDurationSec(10)
        viewModel.startMeasurement()
        advanceTimeBy(1001L)

        assertEquals(MorningHrvPhase.MEASURING, viewModel.uiState.value.phase)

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
        val viewModel = newViewModel()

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
        mockkObject(HealthConnectHrvImporter)
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isHealthConnectHrvImportEnabled() } returns true
        coEvery {
            HealthConnectHrvImporter.importRecentHrv(any(), any(), any(), any())
        } returns Result.success(0)

        newViewModel()
        advanceUntilIdle()

        coVerify {
            HealthConnectHrvImporter.importRecentHrv(any(), eq(14), any(), any())
        }

        unmockkStatic(TrainingApplication::class)
        unmockkObject(HealthConnectHrvImporter)
    }

    @Test
    fun testStandaloneWellnessSave_persistsRecordAndSetsSaved_TST_HRV_038() = runTest(testDispatcher) {
        val viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.setWellnessTogglesForTesting(
            enableMorningSleepAndWellness = true,
            enableSleepDurationAndQuality = true,
            enableMorningEnergy = true,
            enableMuscleSoreness = true,
            enableContextTags = true
        )

        assertEquals(5, viewModel.uiState.value.muscleFeel1To5)

        viewModel.setSleepDurationMinutes(450)
        viewModel.setSleepQuality(4)
        viewModel.setMorningEnergy(5)
        viewModel.setMuscleFeel(4) // Muscle Feel 4/5 -> DB muscle_soreness_1_5 = 2
        viewModel.toggleContextTag("REST_DAY")

        val savedId = viewModel.saveStandaloneWellness()
        advanceUntilIdle()

        assertTrue(savedId > 0L)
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
        assertEquals(4, saved.muscleFeel1To5)
        assertEquals("REST_DAY", saved.contextTags)
    }

    @Test
    fun testWellnessInputSetters_updateUiState_TST_HRV_040() = runTest(testDispatcher) {
        val viewModel = newViewModel()
        advanceUntilIdle()

        assertEquals(5, viewModel.uiState.value.muscleFeel1To5)
        viewModel.setSleepDurationMinutes(420)
        viewModel.setSleepQuality(3)
        viewModel.setMorningEnergy(4)
        viewModel.setMuscleFeel(1)
        viewModel.toggleContextTag("TRAVEL")

        val state = viewModel.uiState.value
        assertEquals(420, state.sleepDurationMinutes)
        assertEquals(3, state.sleepQuality1To5)
        assertEquals(4, state.morningEnergy1To5)
        assertEquals(1, state.muscleFeel1To5)
        assertTrue(state.selectedContextTags.contains("TRAVEL"))
    }

    @Test
    fun testSignalQualityAndArtifactsTriggerRecommendDiscard() {
        assertFalse(MorningHrvUiState().recommendDiscard)
        assertTrue(MorningHrvUiState(signalQualityStatus = HrvSignalQualityStatus.SMOOTHED_STREAM).recommendDiscard)
        assertTrue(MorningHrvUiState(highArtifactWarning = true).recommendDiscard)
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
            val viewModel = newViewModel()
            advanceUntilIdle()

            assertFalse(
                "Pure wellness config must expose showMorningCheckOnStartScreen = false",
                viewModel.uiState.value.showMorningCheckOnStartScreen
            )
            assertTrue(
                "Pure wellness config must expose enableMorningSleepAndWellness = true",
                viewModel.uiState.value.enableMorningSleepAndWellness
            )

            val rowId = viewModel.saveStandaloneWellness()
            advanceUntilIdle()
            assertTrue(rowId > 0)
            assertTrue(viewModel.uiState.value.isWellnessSaved)

            val saved = hrvRepository.getEntryById(rowId)
            assertNotNull(saved)
            assertNull(saved!!.rmssdMs)

            configFlow.value = configFlow.value.copy(showMorningCheckOnStartScreen = true)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.showMorningCheckOnStartScreen)
        } finally {
            TuningPreferencesDataStore.setInstanceForTesting(null)
        }
    }

    @Test
    fun testSetWellnessTogglesForTestingUpdatesShowMorningCheckFlag_TST_HRV_043() = runTest(testDispatcher) {
        val viewModel = newViewModel()
        advanceUntilIdle()

        viewModel.setWellnessTogglesForTesting(
            enableMorningSleepAndWellness = true,
            showMorningCheckOnStartScreen = false
        )
        assertFalse(viewModel.uiState.value.showMorningCheckOnStartScreen)
        assertTrue(viewModel.uiState.value.enableMorningSleepAndWellness)
    }

    @Test
    fun testOpticalPpiNonStickyMode_andIsolatedPersistenceWithoutSmoothedEcgFalsePositive_TST_HRV_049() =
        runTest(testDispatcher) {
            verifyOpticalPpiNonStickyAndIsolatedPersistence(newViewModel(), hrvRepository)
        }

    @Test
    fun testOpticalPpiHighArtifactSession_triggersHighArtifactWarning_TST_HRV_049() = runTest(testDispatcher) {
        val viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.setStabilizationDurationSec(1)
        viewModel.setDurationSec(2)
        viewModel.handleRrBeat(RrBeatEvent(500L, 950.0, 0, ProtocolType.BLE, isOpticalPpi = true))
        viewModel.startMeasurement()
        advanceTimeBy(1001L)

        var ts = 1000L
        for (i in 0 until 40) {
            ts += 950L
            val flag = if (i in 10..15) RrBeatEvent.ARTIFACT_GAP else RrBeatEvent.ARTIFACT_NORMAL
            viewModel.handleRrBeat(
                RrBeatEvent(ts, 950.0, i, ProtocolType.BLE, artifactFlag = flag, isOpticalPpi = true)
            )
        }
        advanceTimeBy(2500L)
        runCurrent()
        // ATT-10004: High artifact rate with live RR enters EXTENDING; finalize manually to verify post-hoc optical verdict
        assertEquals(MorningHrvPhase.EXTENDING, viewModel.uiState.value.phase)
        viewModel.finishExtensionNow()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(MorningHrvPhase.COMPLETED, state.phase)
        assertTrue(state.isOpticalPpiSession)
        assertTrue(state.highArtifactWarning)
        assertEquals(HrvSignalQualityStatus.HIGH_ARTIFACTS, state.signalQualityStatus)
    }

    @Test
    fun testStartMeasurement_blockedWhenNoHrSensorAvailable_andStandaloneWellnessStillSaves_TST_HRV_052() =
        runTest(testDispatcher) {
            val viewModel = newViewModel()
            advanceUntilIdle()

            assertFalse("No HR sensor connected initially", viewModel.uiState.value.isHrSensorAvailable)
            assertFalse("Start must be blocked without HR sensor", viewModel.uiState.value.canStartMeasurement)

            viewModel.setStabilizationDurationSec(1)
            viewModel.setDurationSec(2)
            viewModel.startMeasurement()
            advanceTimeBy(5000L)
            advanceUntilIdle()

            assertEquals("Defense-in-depth must keep READY", MorningHrvPhase.READY, viewModel.uiState.value.phase)
            assertEquals(0, viewModel.uiState.value.remainingSec)
            assertNull(viewModel.uiState.value.computedEntry)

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
    fun testSensorAvailability_reactsToRepositoryActiveSensorsFilteredHrAndDisconnect_TST_HRV_052() =
        runTest(testDispatcher) {
            val harness = createMockBanalSensorHarness()
            verifySensorAvailabilityTransitions(newViewModel(harness.repository), harness)
        }

    @Test
    fun testHrConnectedWithoutRr_stalenessWindowRecoveryAndStandaloneWellness_TST_HRV_052() =
        runTest(testDispatcher) {
            val harness = createMockBanalSensorHarness(
                initialSensors = setOf(SensorType.HR),
                initialData = listOf(
                    FilteredSensorData(SensorType.HR, 59, "59", null, FilterType.INSTANTANEOUS, 1.0)
                )
            )
            verifyHrConnectedWithoutRrStalenessAndRecovery(newViewModel(harness.repository))
        }

    @Test
    fun testMidMeasurementRrDropout_surfacesLiveSignalLostAndRecovers_TST_HRV_052() = runTest(testDispatcher) {
        val harness = createMockBanalSensorHarness(
            initialSensors = setOf(SensorType.HR),
            initialData = listOf(
                FilteredSensorData(SensorType.HR, 56, "56", null, FilterType.INSTANTANEOUS, 1.0)
            )
        )
        verifyMidMeasurementRrDropoutAndRecovery(newViewModel(harness.repository))
    }

    @Test
    fun testOpticalPpiBeat_enablesStartMeasurement_andInvalidRrBeatDoesNot_TST_HRV_052() = runTest(testDispatcher) {
        val viewModel = newViewModel()
        advanceUntilIdle()

        viewModel.handleRrBeat(RrBeatEvent(1000L, 0.0, 1, ProtocolType.BLE))
        assertFalse(viewModel.uiState.value.isHrSensorAvailable)
        assertFalse(viewModel.uiState.value.canStartMeasurement)

        viewModel.setStabilizationDurationSec(1)
        viewModel.setDurationSec(2)
        viewModel.handleRrBeat(RrBeatEvent(2000L, 950.0, 2, ProtocolType.BLE, isOpticalPpi = true))
        assertTrue(viewModel.uiState.value.isHrSensorAvailable)
        assertTrue(viewModel.uiState.value.isRrStreamAvailable)
        assertTrue(viewModel.uiState.value.isOpticalPpiSession)
        assertEquals(63, viewModel.uiState.value.currentHeartRateBpm)
        assertEquals(
            "ATT-10096: First valid optical PPI beat in full HRV mode auto-starts STABILIZING",
            MorningHrvPhase.STABILIZING,
            viewModel.uiState.value.phase
        )

        viewModel.cancelMeasurement()
        assertEquals(MorningHrvPhase.READY, viewModel.uiState.value.phase)
        assertTrue(viewModel.uiState.value.canStartMeasurement)
        viewModel.startMeasurement()
        assertEquals(MorningHrvPhase.STABILIZING, viewModel.uiState.value.phase)
        viewModel.cancelMeasurement()
    }

    @Test
    fun testMidMeasurementDisconnect_zeroBeatCompleteMeasurementClearsStaleHrOpticalAndRemainingSec_TST_HRV_052() =
        runTest(testDispatcher) {
            val harness = createMockBanalSensorHarness(
                initialSensors = setOf(SensorType.HR, SensorType.RR_INTERVAL)
            )
            verifyMidMeasurementDisconnectZeroBeatReset(newViewModel(harness.repository), harness)
        }

    @Test
    fun testConcurrentMultiThreadedRrBeatBurst_andGenerationGuardPreventStaleClobber_TST_HRV_052() =
        runTest(testDispatcher) {
            val harness = createMockBanalSensorHarness(
                initialSensors = setOf(SensorType.HR),
                initialData = listOf(
                    FilteredSensorData(SensorType.HR, 60, "60", null, FilterType.INSTANTANEOUS, 1.0)
                )
            )
            verifyConcurrentRrBeatBurstAndGenerationGuard(newViewModel(harness.repository))
        }

    @Test
    fun testLiveArtifactWarningWarmupGate_suppressesBelowWarmupAndTransitionsAtExactThreshold_TST_PER_040_4() =
        runTest(testDispatcher) {
            verifyLiveArtifactWarmupExactThreshold(newViewModel())
        }

    @Test
    @Suppress("MaxLineLength")
    fun testLiveArtifactWarningWarmupGate_singleArtifactAtThresholdStaysSuppressed_andPostWarmupOutliersTrigger_TST_PER_040_4() =
        runTest(testDispatcher) {
            verifyLiveArtifactWarmupSingleAndPostOutliers(newViewModel())
        }

    @Test
    fun testLiveArtifactWarningWarmupGate_preservesFinalMeasurementQualityVerdict_TST_PER_040_4() =
        runTest(testDispatcher) {
            verifyLiveArtifactWarmupPreservesFinalVerdict(newViewModel(), newViewModel())
        }

    @Test
    fun testCancelAndResetMeasurement_clearsHighArtifactWarningAndResults_TST_PER_040_4() =
        runTest(testDispatcher) {
            verifyCancelAndResetClearsArtifactState(newViewModel())
        }

    @Test
    fun testAlcoholPortions_toggleDefaultAdjustClearAndPersistence_TST_HRV_054_2() = runTest(testDispatcher) {
        verifyAlcoholPortionsToggleAndPersistence(newViewModel(), hrvRepository)
    }

    @Test
    fun testSaveReading_persistsAlcoholPortionsWithHrvMetrics_TST_HRV_054_2() = runTest(testDispatcher) {
        verifyAutoSaveAndInPlaceAlcoholPortionsMerge(newViewModel(), hrvRepository)
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-CON-070.2")
    fun testPolarStreamingLease_scopedStrictlyToActiveMeasurementPhasesAndReleasedOnCleared_TST_CON_070_2() =
        runTest(testDispatcher) {
            com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarStreamingLifecycleCoordinator.resetForTesting()
            try {
                val vm = newViewModel()
                testDispatcher.scheduler.advanceUntilIdle()
                // READY phase holds zero consumer lease (prevents saveState = true drawer retention leak)
                assertFalse(
                    com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarStreamingLifecycleCoordinator.hasActiveLiveConsumer()
                )

                // Feed an RR beat so sensor readiness reaches RR_READY, then start measurement
                vm.setStabilizationDurationSec(2)
                vm.setDurationSec(60)
                vm.handleRrBeat(RrBeatEvent(1_000L, 900.0, 1, ProtocolType.BLE))
                testDispatcher.scheduler.runCurrent()

                vm.startMeasurement()
                assertEquals(MorningHrvPhase.STABILIZING, vm.uiState.value.phase)
                assertTrue(
                    "Active Morning HRV measurement must hold Polar consumer lease",
                    com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarStreamingLifecycleCoordinator.hasActiveLiveConsumer()
                )

                // Cancel returns to READY and immediately releases lease
                vm.cancelMeasurement()
                assertEquals(MorningHrvPhase.READY, vm.uiState.value.phase)
                assertFalse(
                    "Returning to READY must immediately release Polar consumer lease",
                    com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarStreamingLifecycleCoordinator.hasActiveLiveConsumer()
                )

                // Restart then clear ViewModel -> onCleared() releases lease unconditionally
                vm.startMeasurement()
                assertTrue(
                    com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarStreamingLifecycleCoordinator.hasActiveLiveConsumer()
                )
                MorningHrvCheckViewModel::class.java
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
    @Tst("TST-SEN-043.2")
    fun onCleared_clearsUserSelectedSportTypeOnlyWhenTrackingModeReady_tstSen043_2() =
        runTest(testDispatcher) {
            mockkStatic(TrainingApplication::class)
            try {
                // 1. TrackingMode.READY -> exiting Morning HRV Check clears stale pre-HRV sport lock
                every { TrainingApplication.getTrackingMode() } returns TrackingMode.READY
                banalRepository.setUserSelectedSportType(com.atrainingtracker.banalservice.BSportType.RUN)
                assertTrue(banalRepository.isUserSportLocked.value)
                val readyVm = newViewModel()
                testDispatcher.scheduler.advanceUntilIdle()
                readyVm.onCleared()
                assertFalse(banalRepository.isUserSportLocked.value)
                assertEquals(com.atrainingtracker.banalservice.BSportType.UNKNOWN, banalRepository.bSportType.value)

                // 2. TrackingMode.TRACKING -> active workout sport lock must NOT be cleared
                every { TrainingApplication.getTrackingMode() } returns TrackingMode.TRACKING
                banalRepository.setUserSelectedSportType(com.atrainingtracker.banalservice.BSportType.BIKE)
                val trackingVm = newViewModel()
                testDispatcher.scheduler.advanceUntilIdle()
                trackingVm.onCleared()
                assertTrue(banalRepository.isUserSportLocked.value)
                assertEquals(com.atrainingtracker.banalservice.BSportType.BIKE, banalRepository.bSportType.value)

                // 3. TrackingMode.PAUSED -> paused workout sport lock must NOT be cleared
                every { TrainingApplication.getTrackingMode() } returns TrackingMode.PAUSED
                val pausedVm = newViewModel()
                testDispatcher.scheduler.advanceUntilIdle()
                pausedVm.onCleared()
                assertTrue(banalRepository.isUserSportLocked.value)
                assertEquals(com.atrainingtracker.banalservice.BSportType.BIKE, banalRepository.bSportType.value)
            } finally {
                unmockkStatic(TrainingApplication::class)
            }
        }

    @Test
    @Tst("TST-CON-077.1")
    fun init_dispatchesHrmScopedSearchColdBindReplayCancelAndCleanupWithoutSportLockMutation_tstCon077_1() =
        runTest(testDispatcher) {
            val shadowApp = shadowOf(application)
            shadowApp.clearBroadcastIntents()
            assertFalse(banalRepository.isUserSportLocked.value)

            // 1. MorningHrvCheckViewModel.init emits HRM-scoped search without mutating global sport lock
            val vm = newViewModel()
            testDispatcher.scheduler.advanceUntilIdle()
            val searchBroadcasts = shadowApp.broadcastIntents.filter {
                it.action == TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES
            }
            assertTrue("Expected HRM-scoped paired search broadcast", searchBroadcasts.isNotEmpty())
            assertEquals(
                com.atrainingtracker.banalservice.devices.DeviceType.HRM.name,
                searchBroadcasts.last().getStringExtra(com.atrainingtracker.banalservice.BANALService.EXTRA_SEARCH_DEVICE_TYPE)
            )
            assertFalse("Morning HRV Check must NOT mutate global user sport lock", banalRepository.isUserSportLocked.value)

            // 2. Cold-bind replay fires once on onServiceConnected, and does NOT duplicate when already bound
            val connField = BANALServiceRepository::class.java.getDeclaredField("banalServiceConnection").apply {
                isAccessible = true
            }
            val conn = connField.get(banalRepository) as android.content.ServiceConnection
            val mockBinder = mockk<com.atrainingtracker.banalservice.BANALService.BANALServiceComm>(relaxed = true)

            shadowApp.clearBroadcastIntents()
            conn.onServiceConnected(null, mockBinder)
            val replayed = shadowApp.broadcastIntents.filter {
                it.action == TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES &&
                    it.getStringExtra(com.atrainingtracker.banalservice.BANALService.EXTRA_SEARCH_DEVICE_TYPE) ==
                    com.atrainingtracker.banalservice.devices.DeviceType.HRM.name
            }
            assertEquals("Cold-bind pending HRM search must replay once on onServiceConnected", 1, replayed.size)

            // Already bound -> no second replay on reconnect
            shadowApp.clearBroadcastIntents()
            banalRepository.startSearchingForPairedDevices(com.atrainingtracker.banalservice.devices.DeviceType.HRM)
            conn.onServiceDisconnected(null)
            shadowApp.clearBroadcastIntents()
            conn.onServiceConnected(null, mockBinder)
            assertTrue(
                "onServiceDisconnected must clear pendingScopedSearchDeviceType",
                shadowApp.broadcastIntents.none { it.action == TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES }
            )

            // 3. Unscoped call while unbound cancels pending HRM-scoped request before onServiceConnected
            conn.onServiceDisconnected(null)
            banalRepository.startSearchingForPairedDevices(com.atrainingtracker.banalservice.devices.DeviceType.HRM)
            banalRepository.startSearchingForPairedDevices()
            shadowApp.clearBroadcastIntents()
            conn.onServiceConnected(null, mockBinder)
            assertTrue(
                "Unscoped search before onServiceConnected must cancel pending scoped replay",
                shadowApp.broadcastIntents.none { it.action == TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES }
            )

            // 4. unbindFromBANALService, forceUnbindFromBANALService & late-unbind rejection clear pending search
            conn.onServiceDisconnected(null)
            banalRepository.startSearchingForPairedDevices(com.atrainingtracker.banalservice.devices.DeviceType.HRM)
            banalRepository.forceUnbindFromBANALService()
            shadowApp.clearBroadcastIntents()
            conn.onServiceConnected(null, mockBinder) // bindReferenceCount == 0 -> late-unbind rejection
            assertTrue(
                "forceUnbind & late-unbind rejection must not replay pending scoped search",
                shadowApp.broadcastIntents.none { it.action == TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES }
            )

            banalRepository.bindToBANALService()
            banalRepository.startSearchingForPairedDevices(com.atrainingtracker.banalservice.devices.DeviceType.HRM)
            banalRepository.unbindFromBANALService()
            banalRepository.bindToBANALService()
            shadowApp.clearBroadcastIntents()
            conn.onServiceConnected(null, mockBinder)
            assertTrue(
                "unbindFromBANALService reaching 0 must clear pending scoped search",
                shadowApp.broadcastIntents.none { it.action == TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES }
            )
            vm.onCleared()
        }

    @Test
    fun testHasEcgBaselineHistory_hydratesInitiallyAndRefreshesReactivelyOnMutations_TST_HRV_049() =
        runTest(testDispatcher) {
            // REQ-HRV-049.2 / TST-HRV-049.2 (ATT-10472): initial hydration + reactive readinessMutationEvents refresh
            val viewModel = newViewModel()
            advanceUntilIdle()
            assertFalse("Empty DB must initialize hasEcgBaselineHistory = false", viewModel.uiState.value.hasEcgBaselineHistory)

            // Optical PPI entry does not enable ECG baseline note
            hrvRepository.insertEntry(
                HrvReadinessEntry(
                    timestampMs = 1733000000000L,
                    dateIso = "2026-12-01",
                    timezoneId = "UTC",
                    restingHrBpm = 55,
                    rmssdMs = 50.0,
                    lnRmssd = kotlin.math.ln(50.0),
                    hrvScore100 = 78.2,
                    durationSec = 60,
                    posture = HrvPosture.SEATED,
                    isPrimaryForDay = true,
                    sensorModality = HrvSensorModality.OPTICAL_PPI
                )
            )
            advanceUntilIdle()
            assertFalse("Optical-only insert must keep hasEcgBaselineHistory = false", viewModel.uiState.value.hasEcgBaselineHistory)

            // Standalone wellness-only row (rmssdMs = null) does not enable ECG baseline note
            hrvRepository.insertEntry(
                HrvReadinessEntry(
                    timestampMs = 1733086400000L,
                    dateIso = "2026-12-02",
                    timezoneId = "UTC",
                    posture = HrvPosture.SUPINE,
                    isPrimaryForDay = true,
                    sleepDurationMin = 460
                )
            )
            advanceUntilIdle()
            assertFalse("Standalone wellness insert must keep hasEcgBaselineHistory = false", viewModel.uiState.value.hasEcgBaselineHistory)

            // Health Connect OVERNIGHT_WEARABLE import does not enable ECG baseline note
            hrvRepository.insertEntry(
                HrvReadinessEntry(
                    timestampMs = 1733172800000L,
                    dateIso = "2026-12-03",
                    timezoneId = "UTC",
                    restingHrBpm = 48,
                    rmssdMs = 70.0,
                    lnRmssd = kotlin.math.ln(70.0),
                    hrvScore100 = 85.0,
                    durationSec = 3600,
                    posture = HrvPosture.OVERNIGHT_WEARABLE,
                    isPrimaryForDay = true,
                    sensorModality = HrvSensorModality.ECG
                )
            )
            advanceUntilIdle()
            assertFalse("Overnight wearable import must keep hasEcgBaselineHistory = false", viewModel.uiState.value.hasEcgBaselineHistory)

            // Inserting a real ECG morning HRV entry flips hasEcgBaselineHistory reactively to true
            val ecgId = hrvRepository.insertEntry(
                HrvReadinessEntry(
                    timestampMs = 1733259200000L,
                    dateIso = "2026-12-04",
                    timezoneId = "UTC",
                    restingHrBpm = 50,
                    rmssdMs = 64.0,
                    lnRmssd = kotlin.math.ln(64.0),
                    hrvScore100 = 83.2,
                    durationSec = 60,
                    posture = HrvPosture.SUPINE,
                    isPrimaryForDay = true,
                    sensorModality = HrvSensorModality.ECG
                )
            )
            advanceUntilIdle()
            assertTrue("ECG morning HRV insert must reactively set hasEcgBaselineHistory = true", viewModel.uiState.value.hasEcgBaselineHistory)

            // Fresh ViewModel opened with existing ECG history hydrates immediately to true
            val secondViewModel = newViewModel()
            advanceUntilIdle()
            assertTrue("Pre-existing ECG history must hydrate hasEcgBaselineHistory = true", secondViewModel.uiState.value.hasEcgBaselineHistory)

            // Deleting the ECG morning entry flips both active ViewModels back to false
            hrvRepository.deleteEntry(ecgId)
            advanceUntilIdle()
            assertFalse("Deleting ECG entry must reactively reset hasEcgBaselineHistory = false", viewModel.uiState.value.hasEcgBaselineHistory)
            assertFalse("Second ViewModel must also reactively reset hasEcgBaselineHistory = false", secondViewModel.uiState.value.hasEcgBaselineHistory)

            secondViewModel.onCleared()
            viewModel.onCleared()
        }

    @Test
    @Tst("TST-STB-054.1")
    fun testOnCleared_unbindsBANALServiceRepositoryBalancedRefCount() = runTest(testDispatcher) {
        val refField = BANALServiceRepository::class.java
            .getDeclaredField("bindReferenceCount").apply { isAccessible = true }
        val before = refField.getInt(banalRepository)

        val vm = newViewModel()
        assertEquals(before + 1, refField.getInt(banalRepository))

        vm.onCleared()
        assertEquals("MorningHrvCheckViewModel.onCleared() must unbind BANALServiceRepository", before, refField.getInt(banalRepository))
    }

    @Test
    @Tst("TST-HRV-060.1")
    fun testLaunchHealthConnectHrvImport_propagatesCancellationException_andOnClearedUnbinds_TST_HRV_060_1() =
        runTest(testDispatcher) {
            mockkObject(com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectHrvImporter)
            mockkStatic(TrainingApplication::class)
            try {
                every { TrainingApplication.isHealthConnectHrvImportEnabled() } returns true
                every { TrainingApplication.getLastHrvPosture() } returns HrvPosture.SUPINE.name
                every { TrainingApplication.isHrvProtocolHintDismissed() } returns false
                every { TrainingApplication.getTrackingMode() } returns TrackingMode.READY
                var importCalls = 0
                coEvery {
                    com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectHrvImporter.importRecentHrv(
                        any(),
                        any(),
                        any()
                    )
                } coAnswers {
                    importCalls++
                    throw kotlinx.coroutines.CancellationException("cancelled import")
                }

                val refField = BANALServiceRepository::class.java
                    .getDeclaredField("bindReferenceCount").apply { isAccessible = true }
                val before = refField.getInt(banalRepository)

                val vm = newViewModel()
                advanceUntilIdle()
                assertEquals(1, importCalls)
                assertEquals(before + 1, refField.getInt(banalRepository))

                vm.onCleared()
                assertEquals(before, refField.getInt(banalRepository))
            } finally {
                unmockkStatic(TrainingApplication::class)
                unmockkObject(com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectHrvImporter)
            }
        }

    @Test
    @Tst("TST-HRV-060.2")
    fun testHandleRrBeatAndPersistence_guardNonFiniteAndOutOfRangeRr_andUseResourceOnlyErrors_TST_HRV_060_2() =
        runTest(testDispatcher) {
            val vm = newViewModel()
            advanceUntilIdle()

            // Extreme / non-finite / out-of-range RR values must not crash, overflow BPM, or unlock RR_READY
            val badRrs = listOf(0.0, 1e-300, -50.0, 50.0, Double.NaN, Double.POSITIVE_INFINITY, 5000.0)
            badRrs.forEachIndexed { idx, rr ->
                vm.handleRrBeat(RrBeatEvent(1000L + idx * 100L, rr, idx, ProtocolType.BLE))
            }
            assertNull(vm.uiState.value.currentHeartRateBpm)
            assertFalse(vm.uiState.value.isRrStreamAvailable)

            // Valid physiological RR unlocks RR_READY cleanly
            vm.handleRrBeat(RrBeatEvent(2000L, 1000.0, 10, ProtocolType.BLE))
            assertEquals(60, vm.uiState.value.currentHeartRateBpm)
            assertTrue(vm.uiState.value.isRrStreamAvailable)

            // Zero-RR completion sets localized errorMessageResId and keeps errorMessage == null
            vm.setStabilizationDurationSec(1)
            vm.setDurationSec(1)
            vm.startMeasurement()
            advanceTimeBy(2_500L)
            advanceUntilIdle()
            assertEquals(com.atrainingtracker.R.string.morning_hrv_error_no_rr, vm.uiState.value.errorMessageResId)
            assertNull("Hardcoded English fallback errorMessage must be null", vm.uiState.value.errorMessage)

            // WellnessPersistenceHelper.analyzeCompletedBeats & computeSampleSdnn stay finite on corrupted RRs
            val helper = MorningHrvWellnessPersistenceHelper(hrvRepository) { java.time.LocalDate.of(2026, 12, 27) }
            val corruptedBeats = badRrs.mapIndexed { idx, rr ->
                RrBeatEvent(1000L + idx * 100L, rr, idx, ProtocolType.BLE)
            }
            val analysis = helper.analyzeCompletedBeats(
                beats = corruptedBeats,
                artifactFilter = com.atrainingtracker.banalservice.devices.hrv.RrArtifactFilter(),
                durationSec = 60,
                posture = HrvPosture.SUPINE
            )
            assertEquals(60, analysis.entry.restingHrBpm)
            assertNull(analysis.entry.sdnnMs)

            val corruptedNormalFiltered = listOf(
                com.atrainingtracker.banalservice.devices.hrv.FilteredRrBeat(1000L, Double.NaN, 800.0, 0, false),
                com.atrainingtracker.banalservice.devices.hrv.FilteredRrBeat(1800L, 1e-300, 800.0, 0, false)
            )
            assertNull(MorningHrvWellnessPersistenceHelper.computeSampleSdnn(corruptedNormalFiltered))
            vm.onCleared()
        }
}

internal data class MockBanalSensorHarness(
    val activeSensors: MutableStateFlow<Set<SensorType>>,
    val filteredData: MutableStateFlow<List<FilteredSensorData<*>>>,
    val repository: BANALServiceRepository
)
