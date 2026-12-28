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
 */

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import com.atrainingtracker.trainingtracker.repositories.AthleteMetricsRepository

import android.app.Application
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.AthleteMetricEntry
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.physiology.WorkoutTrainingLoadSample
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.SleepInputMode
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.HrvTrendMetricMode
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import org.junit.Test

/**
 * Unit tests for [AthleteProfileViewModel] HRV readiness integration
 * and synchronized time-range selection (`REQ-UI-513.4`, `TST-UI-513.3`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AthleteProfileViewModelHrvTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var mockApplication: Application
    private lateinit var mockRepo: AthleteMetricsRepository
    private lateinit var mockWorkoutRepo: WorkoutRepository
    private lateinit var mockHrvRepo: HrvReadinessRepository
    private lateinit var mockSettingsDataStore: SettingsDataStore
    private lateinit var readinessMutationEvents: kotlinx.coroutines.flow.MutableSharedFlow<Unit>

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)

        mockApplication = mockk(relaxed = true)
        val tempFilesDir = java.io.File(System.getProperty("java.io.tmpdir", "/tmp"), "athlete_profile_test_${System.nanoTime()}").apply { mkdirs() }
        every { mockApplication.applicationContext } returns mockApplication
        every { mockApplication.filesDir } returns tempFilesDir

        mockRepo = mockk(relaxed = true)
        mockWorkoutRepo = mockk(relaxed = true)
        mockHrvRepo = mockk(relaxed = true)
        mockSettingsDataStore = mockk(relaxed = true)
        readinessMutationEvents = kotlinx.coroutines.flow.MutableSharedFlow(extraBufferCapacity = 16)
        every { mockHrvRepo.readinessMutationEvents } returns readinessMutationEvents

        mockkObject(AthleteMetricsRepository.Companion)
        every { AthleteMetricsRepository.getInstance(any()) } returns mockRepo
        every { mockRepo.entriesFlow } returns MutableStateFlow<List<AthleteMetricEntry>>(emptyList())
        coEvery { mockRepo.initializeAndRefresh() } returns Unit

        mockkObject(WorkoutRepository.Companion)
        every { WorkoutRepository.getInstance(any()) } returns mockWorkoutRepo
        every { mockWorkoutRepo.allWorkouts } returns MutableStateFlow(emptyList())
        every { mockWorkoutRepo.workoutMutationEvents } returns kotlinx.coroutines.flow.MutableSharedFlow()
        every { mockWorkoutRepo.getWorkoutTrainingLoadRecords() } returns emptyList()
        every { mockWorkoutRepo.getCardioPowerDynamicsFitnessTrendSamples(any()) } returns emptyList()

        mockkObject(SettingsDataStore.Companion)
        every { SettingsDataStore.getInstance(any()) } returns mockSettingsDataStore
        every { mockSettingsDataStore.hrMaxFlow } returns flowOf<Int?>(null)
        every { mockSettingsDataStore.hrvTrendShowRestingHrFlow } returns flowOf(false)
        coEvery { mockSettingsDataStore.setHrvTrendShowRestingHr(any()) } returns Unit

        HrvReadinessRepository.resetForTesting(mockHrvRepo)

        val mockTuningDataStore = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockTuningDataStore.tuningConfigFlow } returns flowOf(
            TuningConfig(enableCardioPowerDynamics = true)
        )
        mockkObject(TuningPreferencesDataStore.Companion)
        every { TuningPreferencesDataStore.getInstance(any()) } returns mockTuningDataStore
    }

    @After
    fun tearDown() {
        HrvReadinessRepository.resetForTesting(null)
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun createViewModel(
        hrvEntries: List<HrvReadinessEntry> = emptyList()
    ): AthleteProfileViewModel {
        coEvery { mockHrvRepo.getAllEntries() } returns hrvEntries
        return AthleteProfileViewModel(
            application = mockApplication,
            workoutRepository = mockWorkoutRepo,
            ioDispatcher = testDispatcher
        )
    }

    @Test
    fun testHrvState_emptyOnboardingWhenNoEntries() = runTest(testDispatcher) {
        val viewModel = createViewModel(emptyList())
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        testScheduler.advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse("hasHrvReadings must be false when 0 entries exist", state.hasHrvReadings)
        assertTrue("hrvReadinessEntries must be empty", state.hrvReadinessEntries.isEmpty())
        assertNull("hrvTrendSeries must be null when empty", state.hrvTrendSeries)

        collectJob.cancel()
    }

    @Test
    fun testHrvState_populatedWhenEntriesExist() = runTest(testDispatcher) {
        val entry = HrvReadinessEntry(
            id = 1L,
            timestampMs = 1730419200000L,
            dateIso = "2026-11-01",
            timezoneId = "UTC",
            restingHrBpm = 52,
            rmssdMs = 65.0,
            lnRmssd = 4.17,
            hrvScore100 = 85.0,
            durationSec = 60,
            posture = HrvPosture.SUPINE,
            isPrimaryForDay = true
        )
        val viewModel = createViewModel(listOf(entry))
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        testScheduler.advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue("hasHrvReadings must be true", state.hasHrvReadings)
        assertEquals(1, state.hrvReadinessEntries.size)
        assertEquals(entry, state.hrvReadinessEntries.first())
        assertNotNull("hrvTrendSeries must be generated", state.hrvTrendSeries)

        collectJob.cancel()
    }

    @Test
    fun testHrvPostureAndMetricModeSelection() = runTest(testDispatcher) {
        val viewModel = createViewModel(emptyList())
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        testScheduler.advanceUntilIdle()

        viewModel.selectHrvPosture(HrvPosture.SEATED)
        viewModel.selectHrvMetricMode(HrvTrendMetricMode.RMSSD)
        viewModel.toggleHrvTrainingLoad(true)
        testScheduler.advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(HrvPosture.SEATED, state.selectedHrvPosture)
        assertEquals(HrvTrendMetricMode.RMSSD, state.selectedHrvMetricMode)
        assertTrue(state.showHrvTrainingLoad)
        assertFalse("showHrvRestingHr must default to false", state.showHrvRestingHr)

        viewModel.toggleHrvRestingHr(true)
        testScheduler.advanceUntilIdle()
        assertTrue("showHrvRestingHr must update to true", viewModel.uiState.value.showHrvRestingHr)
        assertTrue("hrvUiState.showHrvRestingHr must update to true", viewModel.hrvUiState.value.showHrvRestingHr)
        coVerify(exactly = 1) { mockSettingsDataStore.setHrvTrendShowRestingHr(true) }

        viewModel.toggleHrvRestingHr(false)
        testScheduler.advanceUntilIdle()
        assertFalse("showHrvRestingHr must update back to false", viewModel.uiState.value.showHrvRestingHr)
        coVerify(exactly = 1) { mockSettingsDataStore.setHrvTrendShowRestingHr(false) }

        collectJob.cancel()
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-HRV-057")
    fun testHrvRestingHrPreference_restoresPersistedStateFromSettingsDataStore_TST_HRV_057() = runTest(testDispatcher) {
        val persistedPref = MutableStateFlow(true)
        every { mockSettingsDataStore.hrvTrendShowRestingHrFlow } returns persistedPref
        coEvery { mockSettingsDataStore.setHrvTrendShowRestingHr(any()) } answers {
            persistedPref.value = firstArg()
        }

        val viewModel = createViewModel(emptyList())
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        testScheduler.advanceUntilIdle()

        assertTrue(
            "ViewModel must restore persisted showHrvRestingHr == true on startup",
            viewModel.uiState.value.showHrvRestingHr
        )
        assertTrue(viewModel.hrvUiState.value.showHrvRestingHr)

        viewModel.toggleHrvRestingHr(false)
        testScheduler.advanceUntilIdle()
        assertFalse(persistedPref.value)
        assertFalse(viewModel.uiState.value.showHrvRestingHr)

        collectJob.cancel()
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-UI-2825.1")
    fun testDeleteHrvReading_callsRepositoryAndReloads() = runTest(testDispatcher) {
        coEvery { mockHrvRepo.deleteEntry(42L) } coAnswers {
            readinessMutationEvents.tryEmit(Unit)
            true
        }
        val viewModel = createViewModel(emptyList())
        testScheduler.advanceUntilIdle()

        viewModel.deleteHrvReading(42L)
        testScheduler.advanceUntilIdle()

        coVerify(exactly = 1) { mockHrvRepo.deleteEntry(42L) }
        // Initial load (1) + single mutation-driven reload (1) = exactly 2 (no redundant loadHrvData())
        coVerify(exactly = 2) { mockHrvRepo.getAllEntries() }
    }

    @Test
    fun testInitialPmcTimeRange_defaultsToThreeMonthsWhileBodyAndCardioRemainAll_TST_UI_495_4() = runTest(testDispatcher) {
        val viewModel = createViewModel(emptyList())
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        testScheduler.advanceUntilIdle()

        val initialState = viewModel.uiState.value
        assertEquals(MetricsTimeRange.THREE_MONTHS, initialState.selectedPmcTimeRange)
        assertEquals(MetricsTimeRange.THREE_MONTHS, viewModel.pmcUiState.value.selectedPmcTimeRange)
        assertEquals(MetricsTimeRange.ALL, initialState.selectedTimeRange)
        assertEquals(MetricsTimeRange.ALL, initialState.selectedCardioTimeRange)

        // All 5 PMC range options remain selectable
        for (range in MetricsTimeRange.entries) {
            viewModel.selectPmcTimeRange(range)
            testScheduler.advanceUntilIdle()
            assertEquals(range, viewModel.pmcUiState.value.selectedPmcTimeRange)
            assertEquals(range, viewModel.uiState.value.selectedPmcTimeRange)
        }

        collectJob.cancel()
    }

    @Test
    fun testSelectTimeRange_synchronizesPmcAndCardioRanges() = runTest(testDispatcher) {
        val viewModel = createViewModel(emptyList())
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        testScheduler.advanceUntilIdle()

        viewModel.selectTimeRange(MetricsTimeRange.SIX_MONTHS)
        testScheduler.advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(MetricsTimeRange.SIX_MONTHS, state.selectedTimeRange)
        assertEquals(MetricsTimeRange.SIX_MONTHS, state.selectedPmcTimeRange)
        assertEquals(MetricsTimeRange.SIX_MONTHS, state.selectedCardioTimeRange)

        collectJob.cancel()
    }

    @Test
    fun testWellnessState_projectsPureWellnessEntriesAndSwitchesTimeRange_TST_HRV_056_1() = runTest(testDispatcher) {
        val todayIso = java.time.LocalDate.now().toString()
        val pureWellness = HrvReadinessEntry(
            id = 77L,
            timestampMs = System.currentTimeMillis(),
            dateIso = todayIso,
            timezoneId = "UTC",
            rmssdMs = null,
            lnRmssd = null,
            posture = HrvPosture.SUPINE,
            isPrimaryForDay = true,
            sleepDurationMin = 460,
            sleepQuality1To5 = 4,
            morningEnergy1To5 = 5
        )
        val viewModel = createViewModel(listOf(pureWellness))
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        testScheduler.advanceUntilIdle()

        val initial = viewModel.uiState.value
        assertTrue("Pure-wellness entry must populate wellness tab without HRV sensor data", initial.hasAnyWellnessEntries)
        assertEquals(WellnessTimeRange.DAYS_14, initial.selectedWellnessTimeRange)
        assertEquals(14, initial.wellnessTrendSeries.days.size)
        assertEquals(1, initial.wellnessTrendSeries.loggedDayCount)

        viewModel.selectWellnessTimeRange(WellnessTimeRange.DAYS_7)
        testScheduler.advanceUntilIdle()
        assertEquals(WellnessTimeRange.DAYS_7, viewModel.uiState.value.selectedWellnessTimeRange)
        assertEquals(7, viewModel.uiState.value.wellnessTrendSeries.days.size)

        viewModel.selectWellnessTimeRange(WellnessTimeRange.WEEKS_4)
        testScheduler.advanceUntilIdle()
        assertEquals(WellnessTimeRange.WEEKS_4, viewModel.uiState.value.selectedWellnessTimeRange)
        assertEquals(28, viewModel.uiState.value.wellnessTrendSeries.days.size)

        collectJob.cancel()
    }

    @Test
    fun testHrvHistorySortedNewestFirst_whileHrvAndWellnessChartsStayChronological_TST_HRV_040() = runTest(testDispatcher) {
        val today = java.time.LocalDate.now()
        val dOld = today.minusDays(2).toString()
        val dMid = today.minusDays(1).toString()
        val dNew = today.toString()

        val eOld = HrvReadinessEntry(
            id = 1L,
            timestampMs = 1_760_000_000_000L,
            dateIso = dOld,
            timezoneId = "UTC",
            restingHrBpm = 54,
            rmssdMs = 55.0,
            lnRmssd = 4.01,
            posture = HrvPosture.SUPINE,
            isPrimaryForDay = true,
            sleepDurationMin = 420
        )
        val eSameDayEarlier = HrvReadinessEntry(
            id = 2L,
            timestampMs = 1_760_086_400_000L,
            dateIso = dMid,
            timezoneId = "UTC",
            restingHrBpm = 52,
            rmssdMs = 60.0,
            lnRmssd = 4.09,
            posture = HrvPosture.SUPINE,
            isPrimaryForDay = true,
            sleepDurationMin = 450
        )
        val eSameDayLater = HrvReadinessEntry(
            id = 3L,
            timestampMs = 1_760_090_000_000L,
            dateIso = dMid,
            timezoneId = "UTC",
            restingHrBpm = 51,
            rmssdMs = 62.0,
            lnRmssd = 4.13,
            posture = HrvPosture.SUPINE,
            isPrimaryForDay = false
        )
        val eNewest = HrvReadinessEntry(
            id = 4L,
            timestampMs = 1_760_172_800_000L,
            dateIso = dNew,
            timezoneId = "UTC",
            restingHrBpm = 49,
            rmssdMs = 68.0,
            lnRmssd = 4.22,
            posture = HrvPosture.SUPINE,
            isPrimaryForDay = true,
            sleepDurationMin = 480
        )

        val viewModel = createViewModel(listOf(eOld, eSameDayEarlier, eSameDayLater, eNewest))
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        testScheduler.advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(
            "History list must be newest-first (dateIso DESC, timestampMs DESC)",
            listOf(4L, 3L, 2L, 1L),
            state.hrvReadinessEntries.map { it.id }
        )

        val hrvChartDates = state.hrvTrendSeries?.points?.map { it.dateIso }
        assertEquals(
            "HRV trend chart must remain oldest-to-newest left-to-right",
            listOf(dOld, dMid, dNew),
            hrvChartDates
        )

        val wellnessChartDates = state.wellnessTrendSeries.days.map { it.dateIso }
        assertEquals(
            "Wellness trend chart must remain oldest-to-newest left-to-right",
            wellnessChartDates.sorted(),
            wellnessChartDates
        )
        assertEquals(dNew, wellnessChartDates.last())

        collectJob.cancel()
    }

    @Test
    fun testUpdateHrvEntryWellness_preservesMeasuredHrvAndRefreshesHistoryAndWellness_TST_HRV_041() = runTest(testDispatcher) {
        val todayIso = java.time.LocalDate.now().toString()
        val original = HrvReadinessEntry(
            id = 10L,
            timestampMs = 1_760_200_000_000L,
            dateIso = todayIso,
            timezoneId = "Europe/Berlin",
            restingHrBpm = 48,
            rmssdMs = 71.2,
            lnRmssd = 4.27,
            hrvScore100 = 85.4,
            sdnnMs = 78.0,
            artifactRatePct = 0.8,
            durationSec = 60,
            posture = HrvPosture.SUPINE,
            isPrimaryForDay = true,
            sleepDurationMin = null,
            sleepQuality1To5 = null,
            morningEnergy1To5 = null,
            muscleSoreness1To5 = null,
            contextTags = null
        )
        val storedEntries = mutableListOf(original)
        coEvery { mockHrvRepo.getAllEntries() } answers { storedEntries.toList() }
        coEvery { mockHrvRepo.getEntryById(10L) } answers { storedEntries.firstOrNull { it.id == 10L } }
        val savedSlot = io.mockk.slot<HrvReadinessEntry>()
        coEvery { mockHrvRepo.updateEntry(capture(savedSlot)) } answers {
            val updated = savedSlot.captured
            storedEntries.replaceAll { if (it.id == updated.id) updated else it }
            readinessMutationEvents.tryEmit(Unit)
            true
        }

        val allEnabledTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { allEnabledTuning.tuningConfigFlow } returns flowOf(
            TuningConfig(
                enableCardioPowerDynamics = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true,
                enableMuscleSoreness = true,
                enableContextTags = true
            )
        )
        every { TuningPreferencesDataStore.getInstance(any()) } returns allEnabledTuning

        val viewModel = AthleteProfileViewModel(
            application = mockApplication,
            workoutRepository = mockWorkoutRepo,
            ioDispatcher = testDispatcher
        )
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        testScheduler.advanceUntilIdle()
        assertFalse(viewModel.uiState.value.hasAnyWellnessEntries)

        // Attempt to update wellness (even if caller tampered with rmssdMs, VM preserves authoritative DB HRV fields)
        val editedPayload = original.copy(
            rmssdMs = 999.0,
            restingHrBpm = 99,
            sleepDurationMin = 465,
            sleepBedtimeMin = 1380,
            sleepWakeMin = 405,
            sleepQuality1To5 = 4,
            morningEnergy1To5 = 5,
            muscleSoreness1To5 = 2,
            contextTags = "Alcohol:2,Travel"
        )
        viewModel.updateHrvEntryWellness(editedPayload)
        testScheduler.advanceUntilIdle()

        coVerify(exactly = 1) { mockHrvRepo.updateEntry(any()) }
        val persisted = savedSlot.captured
        assertEquals(71.2, persisted.rmssdMs!!, 1e-6)
        assertEquals(4.27, persisted.lnRmssd!!, 1e-6)
        assertEquals(48, persisted.restingHrBpm)
        assertEquals(78.0, persisted.sdnnMs!!, 1e-6)
        assertEquals(0.8, persisted.artifactRatePct!!, 1e-6)
        assertEquals(HrvPosture.SUPINE, persisted.posture)
        assertEquals(todayIso, persisted.dateIso)
        assertEquals(465, persisted.sleepDurationMin)
        assertEquals(1380, persisted.sleepBedtimeMin)
        assertEquals(405, persisted.sleepWakeMin)
        assertEquals(4, persisted.sleepQuality1To5)
        assertEquals(5, persisted.morningEnergy1To5)
        assertEquals(2, persisted.muscleSoreness1To5)
        assertEquals("Alcohol:2,Travel", persisted.contextTags)

        val refreshed = viewModel.uiState.value
        assertEquals(1, refreshed.hrvReadinessEntries.size)
        assertEquals(465, refreshed.hrvReadinessEntries.first().sleepDurationMin)
        assertTrue(refreshed.hasAnyWellnessEntries)
        assertEquals(1, refreshed.wellnessTrendSeries.loggedDayCount)
        val todayPoint = refreshed.wellnessTrendSeries.days.last()
        assertEquals(465, todayPoint.sleepDurationMin)
        assertEquals(4, todayPoint.sleepQuality1To5)
        assertEquals(5, todayPoint.morningEnergy1To5)
        assertEquals(4, todayPoint.muscleFeel1To5)

        collectJob.cancel()
    }

    @Test
    fun testMorningCheckEditConfig_mirrorsExpertSettingsAndLastSleepTimes_TST_HRV_041() = runTest(testDispatcher) {
        val customTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { customTuning.tuningConfigFlow } returns flowOf(
            TuningConfig(
                enableSleepDurationAndQuality = true,
                sleepInputMode = SleepInputMode.DURATION_SLIDER,
                enableMorningEnergy = true,
                enableMuscleSoreness = false,
                enableContextTags = true
            )
        )
        every { customTuning.lastSleepTimesFlow } returns flowOf(1350 to 360)
        every { TuningPreferencesDataStore.getInstance(any()) } returns customTuning

        val viewModel = createViewModel(emptyList())
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        testScheduler.advanceUntilIdle()

        val cfg = viewModel.uiState.value.morningCheckEditConfig
        assertTrue(cfg.enableSleepDurationAndQuality)
        assertEquals(SleepInputMode.DURATION_SLIDER, cfg.sleepInputMode)
        assertTrue(cfg.enableMorningEnergy)
        assertFalse(cfg.enableMuscleSoreness)
        assertTrue(cfg.enableContextTags)
        assertEquals(1350, cfg.defaultSleepBedtimeMin)
        assertEquals(360, cfg.defaultSleepWakeMin)

        collectJob.cancel()
    }

    @Test
    fun testAutoSavedMorningHrvFromSeparateRepository_immediatelyRefreshesTrendSeriesAcrossPostureAndModality_TST_PER_041() =
        runTest(testDispatcher) {
            val today = java.time.LocalDate.now()
            val todayIso = today.toString()
            val storedEntries = mutableListOf(
                HrvReadinessEntry(
                    id = 1L,
                    timestampMs = 1_760_000_000_000L,
                    dateIso = today.minusDays(3).toString(),
                    timezoneId = "UTC",
                    restingHrBpm = 52,
                    rmssdMs = 55.0,
                    lnRmssd = 4.01,
                    posture = HrvPosture.OVERNIGHT_WEARABLE,
                    isPrimaryForDay = true
                ),
                HrvReadinessEntry(
                    id = 2L,
                    timestampMs = 1_760_086_400_000L,
                    dateIso = today.minusDays(2).toString(),
                    timezoneId = "UTC",
                    restingHrBpm = 51,
                    rmssdMs = 57.0,
                    lnRmssd = 4.04,
                    posture = HrvPosture.OVERNIGHT_WEARABLE,
                    isPrimaryForDay = true
                ),
                HrvReadinessEntry(
                    id = 3L,
                    timestampMs = 1_760_172_800_000L,
                    dateIso = today.minusDays(1).toString(),
                    timezoneId = "UTC",
                    restingHrBpm = 50,
                    rmssdMs = 59.0,
                    lnRmssd = 4.08,
                    posture = HrvPosture.OVERNIGHT_WEARABLE,
                    isPrimaryForDay = true
                ),
                // Standalone wellness row for today prior to morning HRV measurement
                HrvReadinessEntry(
                    id = 4L,
                    timestampMs = 1_760_250_000_000L,
                    dateIso = todayIso,
                    timezoneId = "UTC",
                    posture = HrvPosture.SUPINE,
                    isPrimaryForDay = true,
                    sleepDurationMin = 450,
                    sleepQuality1To5 = 4
                )
            )
            var nextId = 5L
            val mockDbManager = mockk<com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDatabaseManager>(relaxed = true)
            every { mockDbManager.getAllEntries(any(), any()) } answers { storedEntries.toList() }
            every { mockDbManager.insertEntry(any()) } answers {
                val e = firstArg<HrvReadinessEntry>()
                val assignedId = nextId++
                storedEntries.add(e.copy(id = assignedId))
                assignedId
            }
            every { mockDbManager.updateEntry(any()) } answers {
                val e = firstArg<HrvReadinessEntry>()
                storedEntries.replaceAll { if (it.id == e.id) e else it }
                true
            }
            every { mockDbManager.deleteEntry(any()) } answers {
                val id = firstArg<Long>()
                storedEntries.removeIf { it.id == id }
            }

            val profileRepo = HrvReadinessRepository(mockDbManager, testDispatcher)
            val morningCheckRepo = HrvReadinessRepository(mockDbManager, testDispatcher)
            HrvReadinessRepository.resetForTesting(profileRepo)

            val viewModel = AthleteProfileViewModel(
                application = mockApplication,
                workoutRepository = mockWorkoutRepo,
                ioDispatcher = testDispatcher
            )
            val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiState.collect {}
            }
            testScheduler.advanceUntilIdle()

            // Initial load ignores standalone wellness in SUPINE and defaults to OVERNIGHT_WEARABLE (3 readings)
            val initialState = viewModel.uiState.value
            assertEquals(HrvPosture.OVERNIGHT_WEARABLE, initialState.selectedHrvPosture)
            assertEquals(3, initialState.hrvTrendSeries?.points?.size)

            // Separate repository instance updates today's standalone wellness row in-place with an Optical PPI HRV check
            val updated = morningCheckRepo.updateEntry(
                storedEntries.last().copy(
                    restingHrBpm = 48,
                    rmssdMs = 64.0,
                    lnRmssd = 4.16,
                    hrvScore100 = 83.2,
                    artifactRatePct = 1.2,
                    durationSec = 60,
                    posture = HrvPosture.SUPINE,
                    sensorModality = com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality.OPTICAL_PPI
                )
            )
            assertTrue(updated)
            testScheduler.advanceUntilIdle()

            val afterUpdateState = viewModel.uiState.value
            assertEquals(HrvPosture.SUPINE, afterUpdateState.selectedHrvPosture)
            assertEquals(
                com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality.OPTICAL_PPI,
                afterUpdateState.hrvTrendSeries?.sensorModality
            )
            assertTrue(
                "Newly auto-saved/merged HRV reading must appear immediately on hrvTrendSeries",
                afterUpdateState.hrvTrendSeries?.points?.any { it.dateIso == todayIso && it.rawValue == 4.16 } == true
            )

            // Deleting via separate repository instance immediately removes it from trend series
            assertTrue(morningCheckRepo.deleteEntry(4L))
            testScheduler.advanceUntilIdle()

            val afterDeleteState = viewModel.uiState.value
            assertEquals(HrvPosture.OVERNIGHT_WEARABLE, afterDeleteState.selectedHrvPosture)
            assertFalse(
                afterDeleteState.hrvTrendSeries?.points?.any { it.dateIso == todayIso } == true
            )

            collectJob.cancel()
        }

    @Test
    fun testMutationReload_doesNotBlockLocalHrvRefreshBehindHealthConnectSync_TST_PER_041() =
        runTest(testDispatcher) {
            val todayIso = java.time.LocalDate.now().toString()
            val storedEntries = mutableListOf<HrvReadinessEntry>()
            val mockDbManager = mockk<com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDatabaseManager>(relaxed = true)
            every { mockDbManager.getAllEntries(any(), any()) } answers { storedEntries.toList() }
            every { mockDbManager.insertEntry(any()) } answers {
                val e = firstArg<HrvReadinessEntry>()
                storedEntries.add(e.copy(id = 101L))
                101L
            }

            val repo = HrvReadinessRepository(mockDbManager, testDispatcher)
            HrvReadinessRepository.resetForTesting(repo)

            mockkStatic(com.atrainingtracker.trainingtracker.TrainingApplication::class)
            every { com.atrainingtracker.trainingtracker.TrainingApplication.isHealthConnectHrvImportEnabled() } returns true
            mockkObject(com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectHrvImporter)
            io.mockk.coEvery {
                com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectHrvImporter.importRecentHrv(
                    any(),
                    any(),
                    any(),
                    any()
                )
            } returns Result.success(0)

            val viewModel = AthleteProfileViewModel(
                application = mockApplication,
                workoutRepository = mockWorkoutRepo,
                ioDispatcher = testDispatcher
            )
            val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiState.collect {}
            }
            testScheduler.advanceUntilIdle()

            // Initial startup sync ran once
            io.mockk.coVerify(exactly = 1) {
                com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectHrvImporter.importRecentHrv(
                    any(),
                    any(),
                    any(),
                    any()
                )
            }

            // Subsequent local auto-save mutation refreshes immediately without re-invoking Health Connect IPC
            repo.insertEntry(
                HrvReadinessEntry(
                    timestampMs = 1_760_260_000_000L,
                    dateIso = todayIso,
                    timezoneId = "UTC",
                    restingHrBpm = 49,
                    rmssdMs = 68.0,
                    lnRmssd = 4.22,
                    hrvScore100 = 84.4,
                    artifactRatePct = 0.5,
                    durationSec = 60,
                    posture = HrvPosture.SUPINE,
                    isPrimaryForDay = true
                )
            )
            testScheduler.advanceUntilIdle()

            io.mockk.coVerify(exactly = 1) {
                com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectHrvImporter.importRecentHrv(
                    any(),
                    any(),
                    any(),
                    any()
                )
            }
            assertEquals(1, viewModel.uiState.value.hrvTrendSeries?.points?.size)
            assertEquals(4.22, viewModel.uiState.value.hrvTrendSeries?.points?.first()?.rawValue!!, 1e-6)

            collectJob.cancel()
        }

    private fun localNoonMillis(date: java.time.LocalDate): Long =
        date.atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun hrvEntryForDate(id: Long, date: java.time.LocalDate, lnRmssd: Double = 4.15): HrvReadinessEntry =
        HrvReadinessEntry(
            id = id,
            timestampMs = localNoonMillis(date) - 18_000_000L,
            dateIso = date.toString(),
            timezoneId = java.time.ZoneId.systemDefault().id,
            restingHrBpm = 50,
            rmssdMs = kotlin.math.exp(lnRmssd),
            lnRmssd = lnRmssd,
            hrvScore100 = 80.0,
            durationSec = 60,
            posture = HrvPosture.SUPINE,
            isPrimaryForDay = true
        )

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-PER-041")
    fun testHrvTrainingLoad_walkWithoutPowerHrOrRpeContributesZeroLoad_TST_PER_041() = runTest(testDispatcher) {
        val zoneId = java.time.ZoneId.systemDefault()
        val d0 = java.time.LocalDate.now(zoneId).minusDays(2)
        val d1 = java.time.LocalDate.now(zoneId).minusDays(1)
        val d2 = java.time.LocalDate.now(zoneId)

        every { mockWorkoutRepo.getWorkoutTrainingLoadRecords() } returns listOf(
            WorkoutTrainingLoadSample(
                timestampMs = localNoonMillis(d1),
                activeTimeSeconds = 16_038, // ~4.455 h walk without power, HR, or RPE
                powerTss = null,
                normalizedPowerWatts = null,
                avgPowerWatts = null,
                avgHrBpm = null,
                rpe = null,
                bSportType = BSportType.UNKNOWN
            )
        )

        val viewModel = createViewModel(listOf(hrvEntryForDate(1L, d0), hrvEntryForDate(2L, d1), hrvEntryForDate(3L, d2)))
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        testScheduler.advanceUntilIdle()

        val series = viewModel.hrvUiState.value.hrvTrendSeries
        assertNotNull(series)
        assertEquals(0.0, series!!.maxTrainingLoad, 1e-6)
        assertNull(
            "Walk without power, HR, or RPE must yield 0.0 load (no phantom 50 TSS/h bar)",
            series.points.first { it.dateIso == d1.toString() }.trainingLoad
        )

        collectJob.cancel()
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-PER-041")
    fun testHrvTrainingLoad_hrRunAndRideResolveSportSpecificHrTss_TST_PER_041() = runTest(testDispatcher) {
        val zoneId = java.time.ZoneId.systemDefault()
        val d0 = java.time.LocalDate.now(zoneId).minusDays(2)
        val dRun = java.time.LocalDate.now(zoneId).minusDays(1)
        val dBike = java.time.LocalDate.now(zoneId)
        val tsRun = localNoonMillis(dRun)
        val tsBike = localNoonMillis(dBike)

        val entries = listOf(
            AthleteMetricEntry(id = 1L, timestampMs = tsRun - 86_400_000L, metricType = AthleteMetricType.HR_REST_BPM, value = 48.0),
            AthleteMetricEntry(id = 2L, timestampMs = tsRun - 86_400_000L, metricType = AthleteMetricType.HR_MAX_RUN_BPM, value = 192.0),
            AthleteMetricEntry(id = 3L, timestampMs = tsRun - 86_400_000L, metricType = AthleteMetricType.LTHR_RUN_BPM, value = 172.0),
            AthleteMetricEntry(id = 4L, timestampMs = tsRun - 86_400_000L, metricType = AthleteMetricType.HR_MAX_BIKE_BPM, value = 184.0),
            AthleteMetricEntry(id = 5L, timestampMs = tsRun - 86_400_000L, metricType = AthleteMetricType.LTHR_BIKE_BPM, value = 164.0)
        )
        every { mockRepo.entriesFlow } returns MutableStateFlow(entries)

        val runSample = WorkoutTrainingLoadSample(
            timestampMs = tsRun,
            activeTimeSeconds = 4_092,
            powerTss = null,
            avgHrBpm = 152.0,
            bSportType = BSportType.RUN
        )
        val bikeSample = WorkoutTrainingLoadSample(
            timestampMs = tsBike,
            activeTimeSeconds = 3_600,
            powerTss = null,
            avgHrBpm = 148.0,
            bSportType = BSportType.BIKE
        )
        every { mockWorkoutRepo.getWorkoutTrainingLoadRecords() } returns listOf(runSample, bikeSample)

        val expectedRunHrTss = PowerPhysiologyCalculator.resolveWorkoutTrainingLoad(
            sample = runSample,
            ftpWatts = null,
            hrRestBpm = 48.0,
            hrMaxBpm = 192.0,
            lthrBpm = 172.0
        )
        val expectedBikeHrTss = PowerPhysiologyCalculator.resolveWorkoutTrainingLoad(
            sample = bikeSample,
            ftpWatts = null,
            hrRestBpm = 48.0,
            hrMaxBpm = 184.0,
            lthrBpm = 164.0
        )

        val viewModel = createViewModel(listOf(hrvEntryForDate(1L, d0), hrvEntryForDate(2L, dRun), hrvEntryForDate(3L, dBike)))
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        testScheduler.advanceUntilIdle()

        val pointsByDate = viewModel.hrvUiState.value.hrvTrendSeries!!.points.associateBy { it.dateIso }
        assertEquals(expectedRunHrTss, pointsByDate[dRun.toString()]!!.trainingLoad!!, 1e-6)
        assertEquals(expectedBikeHrTss, pointsByDate[dBike.toString()]!!.trainingLoad!!, 1e-6)

        collectJob.cancel()
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-PER-041")
    fun testHrvTrainingLoad_rpeOnlyWorkoutUsesCalculateRpeTss_TST_PER_041() = runTest(testDispatcher) {
        val zoneId = java.time.ZoneId.systemDefault()
        val d0 = java.time.LocalDate.now(zoneId).minusDays(1)
        val dRpe = java.time.LocalDate.now(zoneId)

        every { mockWorkoutRepo.getWorkoutTrainingLoadRecords() } returns listOf(
            WorkoutTrainingLoadSample(
                timestampMs = localNoonMillis(dRpe),
                activeTimeSeconds = 5_400,
                powerTss = null,
                avgPowerWatts = null,
                avgHrBpm = null,
                rpe = 7,
                bSportType = BSportType.RUN
            )
        )

        val expectedRpeTss = PowerPhysiologyCalculator.calculateRpeTss(7, 5_400.0)
        val viewModel = createViewModel(listOf(hrvEntryForDate(1L, d0), hrvEntryForDate(2L, dRpe)))
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        testScheduler.advanceUntilIdle()

        val load = viewModel.hrvUiState.value.hrvTrendSeries!!.points.first { it.dateIso == dRpe.toString() }.trainingLoad!!
        assertEquals(expectedRpeTss, load, 1e-6)

        collectJob.cancel()
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-PER-041")
    fun testHrvTrainingLoad_matchesPmcSummaryDailyTssDayByDay_TST_PER_041() = runTest(testDispatcher) {
        val zoneId = java.time.ZoneId.systemDefault()
        val d0 = java.time.LocalDate.now(zoneId).minusDays(4)
        val d1 = java.time.LocalDate.now(zoneId).minusDays(3)
        val d2 = java.time.LocalDate.now(zoneId).minusDays(2)
        val d3 = java.time.LocalDate.now(zoneId).minusDays(1)
        val d4 = java.time.LocalDate.now(zoneId)

        val entries = listOf(
            AthleteMetricEntry(id = 1L, timestampMs = localNoonMillis(d0), metricType = AthleteMetricType.FTP_WATTS, value = 280.0),
            AthleteMetricEntry(id = 2L, timestampMs = localNoonMillis(d0), metricType = AthleteMetricType.HR_REST_BPM, value = 50.0),
            AthleteMetricEntry(id = 3L, timestampMs = localNoonMillis(d0), metricType = AthleteMetricType.HR_MAX_RUN_BPM, value = 190.0),
            AthleteMetricEntry(id = 4L, timestampMs = localNoonMillis(d0), metricType = AthleteMetricType.LTHR_RUN_BPM, value = 170.0)
        )
        every { mockRepo.entriesFlow } returns MutableStateFlow(entries)

        every { mockWorkoutRepo.getWorkoutTrainingLoadRecords() } returns listOf(
            // d0: stored power TSS + zero-load walk
            WorkoutTrainingLoadSample(localNoonMillis(d0), activeTimeSeconds = 3600, powerTss = 72.5, bSportType = BSportType.BIKE),
            WorkoutTrainingLoadSample(localNoonMillis(d0) + 3600_000L, activeTimeSeconds = 16_000, bSportType = BSportType.UNKNOWN),
            // d1: derived power TSS (NP + FTP) + HR run
            WorkoutTrainingLoadSample(localNoonMillis(d1), activeTimeSeconds = 3600, normalizedPowerWatts = 240.0, bSportType = BSportType.BIKE),
            WorkoutTrainingLoadSample(localNoonMillis(d1) + 7200_000L, activeTimeSeconds = 2700, avgHrBpm = 155.0, bSportType = BSportType.RUN),
            // d2: workout-only day (no morning HRV) with RPE-only session
            WorkoutTrainingLoadSample(localNoonMillis(d2), activeTimeSeconds = 1800, rpe = 5, bSportType = BSportType.UNKNOWN),
            // d3: walk only -> 0.0
            WorkoutTrainingLoadSample(localNoonMillis(d3), activeTimeSeconds = 9000, bSportType = BSportType.UNKNOWN)
        )

        val viewModel = createViewModel(
            listOf(hrvEntryForDate(1L, d0), hrvEntryForDate(2L, d1), hrvEntryForDate(3L, d3), hrvEntryForDate(4L, d4))
        )
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        testScheduler.advanceUntilIdle()

        val pmcDailyTssByDate = viewModel.pmcUiState.value.pmcSummary.dailyPoints.associate {
            java.time.LocalDate.ofEpochDay(it.dayEpochIndex).toString() to it.dailyTss
        }
        val hrvPoints = viewModel.hrvUiState.value.hrvTrendSeries!!.points
        assertTrue("Workout-only RPE day d2 must be retained inside HRV span", hrvPoints.any { it.dateIso == d2.toString() })
        for (pt in hrvPoints) {
            val hrvLoad = pt.trainingLoad ?: 0.0
            val pmcLoad = pmcDailyTssByDate[pt.dateIso] ?: 0.0
            assertEquals("HRV load for ${pt.dateIso} must equal PMC dailyTss", pmcLoad, hrvLoad, 1e-6)
        }

        collectJob.cancel()
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-PER-041")
    fun testHrvTrainingLoad_reactivelyRecomputesWhenThresholdsChange_TST_PER_041() = runTest(testDispatcher) {
        val zoneId = java.time.ZoneId.systemDefault()
        val dBike = java.time.LocalDate.now(zoneId).minusDays(2)
        val dRun = java.time.LocalDate.now(zoneId).minusDays(1)
        val dUnknown = java.time.LocalDate.now(zoneId)
        val tsBase = localNoonMillis(dBike) - 86_400_000L

        val entriesFlow = MutableStateFlow(
            listOf(
                AthleteMetricEntry(id = 1L, timestampMs = tsBase, metricType = AthleteMetricType.FTP_WATTS, value = 250.0),
                AthleteMetricEntry(id = 2L, timestampMs = tsBase, metricType = AthleteMetricType.HR_REST_BPM, value = 50.0),
                AthleteMetricEntry(id = 3L, timestampMs = tsBase, metricType = AthleteMetricType.HR_MAX_RUN_BPM, value = 190.0),
                AthleteMetricEntry(id = 4L, timestampMs = tsBase, metricType = AthleteMetricType.LTHR_RUN_BPM, value = 170.0)
            )
        )
        val hrMaxPrefFlow = MutableStateFlow<Int?>(185)
        every { mockRepo.entriesFlow } returns entriesFlow
        every { mockSettingsDataStore.hrMaxFlow } returns hrMaxPrefFlow

        every { mockWorkoutRepo.getWorkoutTrainingLoadRecords() } returns listOf(
            WorkoutTrainingLoadSample(localNoonMillis(dBike), activeTimeSeconds = 3600, avgPowerWatts = 225.0, bSportType = BSportType.BIKE),
            WorkoutTrainingLoadSample(localNoonMillis(dRun), activeTimeSeconds = 3600, avgHrBpm = 155.0, bSportType = BSportType.RUN),
            WorkoutTrainingLoadSample(localNoonMillis(dUnknown), activeTimeSeconds = 3600, avgHrBpm = 150.0, bSportType = BSportType.UNKNOWN)
        )

        val viewModel = createViewModel(listOf(hrvEntryForDate(1L, dBike), hrvEntryForDate(2L, dRun), hrvEntryForDate(3L, dUnknown)))
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        testScheduler.advanceUntilIdle()

        fun loadOn(date: java.time.LocalDate): Double =
            viewModel.hrvUiState.value.hrvTrendSeries!!.points.first { it.dateIso == date.toString() }.trainingLoad!!

        fun pmcOn(date: java.time.LocalDate): Double =
            viewModel.pmcUiState.value.pmcSummary.dailyPoints
                .first { java.time.LocalDate.ofEpochDay(it.dayEpochIndex) == date }.dailyTss

        val initialBike = loadOn(dBike)
        val initialRun = loadOn(dRun)
        val initialUnknown = loadOn(dUnknown)
        assertEquals(pmcOn(dBike), initialBike, 1e-6)
        assertEquals(pmcOn(dRun), initialRun, 1e-6)
        assertEquals(pmcOn(dUnknown), initialUnknown, 1e-6)

        // 1. FTP_WATTS changes -> Bike derived power TSS recomputes reactively
        entriesFlow.value = listOf(
            AthleteMetricEntry(id = 10L, timestampMs = tsBase, metricType = AthleteMetricType.FTP_WATTS, value = 300.0)
        ) + entriesFlow.value.filterNot { it.metricType == AthleteMetricType.FTP_WATTS }
        testScheduler.advanceUntilIdle()
        val afterFtpBike = loadOn(dBike)
        assertTrue("FTP increase (250 -> 300) must lower bike TSS ($initialBike -> $afterFtpBike)", afterFtpBike < initialBike)
        assertEquals(pmcOn(dBike), afterFtpBike, 1e-6)

        // 2. HR_REST_BPM changes -> HR run TSS recomputes reactively
        entriesFlow.value = listOf(
            AthleteMetricEntry(id = 11L, timestampMs = tsBase, metricType = AthleteMetricType.HR_REST_BPM, value = 60.0)
        ) + entriesFlow.value.filterNot { it.metricType == AthleteMetricType.HR_REST_BPM }
        testScheduler.advanceUntilIdle()
        val afterRestRun = loadOn(dRun)
        assertTrue("HR_REST increase (50 -> 60) must change run hrTSS ($initialRun -> $afterRestRun)", afterRestRun != initialRun)
        assertEquals(pmcOn(dRun), afterRestRun, 1e-6)

        // 3. LTHR_RUN_BPM changes -> HR run TSS recomputes reactively
        entriesFlow.value = listOf(
            AthleteMetricEntry(id = 12L, timestampMs = tsBase, metricType = AthleteMetricType.LTHR_RUN_BPM, value = 160.0)
        ) + entriesFlow.value.filterNot { it.metricType == AthleteMetricType.LTHR_RUN_BPM }
        testScheduler.advanceUntilIdle()
        val afterLthrRun = loadOn(dRun)
        assertTrue("LTHR_RUN change (170 -> 160) must change run hrTSS ($afterRestRun -> $afterLthrRun)", afterLthrRun != afterRestRun)
        assertEquals(pmcOn(dRun), afterLthrRun, 1e-6)

        // 4. HR_MAX_RUN_BPM changes -> HR run TSS recomputes reactively
        entriesFlow.value = listOf(
            AthleteMetricEntry(id = 13L, timestampMs = tsBase, metricType = AthleteMetricType.HR_MAX_RUN_BPM, value = 202.0)
        ) + entriesFlow.value.filterNot { it.metricType == AthleteMetricType.HR_MAX_RUN_BPM }
        testScheduler.advanceUntilIdle()
        val afterHrMaxRun = loadOn(dRun)
        assertTrue("HR_MAX_RUN change (190 -> 202) must change run hrTSS ($afterLthrRun -> $afterHrMaxRun)", afterHrMaxRun != afterLthrRun)
        assertEquals(pmcOn(dRun), afterHrMaxRun, 1e-6)

        // 5. Fallback HR_MAX in SettingsDataStore changes when sport HR_MAX entries are absent
        entriesFlow.value = entriesFlow.value.filterNot { it.metricType == AthleteMetricType.HR_MAX_RUN_BPM }
        testScheduler.advanceUntilIdle()
        val beforePrefHrMaxUnknown = loadOn(dUnknown)
        hrMaxPrefFlow.value = 205
        testScheduler.advanceUntilIdle()
        val afterPrefHrMaxUnknown = loadOn(dUnknown)
        assertTrue("Fallback hrMaxFlow change (185 -> 205) must recompute UNKNOWN hrTSS", afterPrefHrMaxUnknown != beforePrefHrMaxUnknown)
        assertEquals(pmcOn(dUnknown), afterPrefHrMaxUnknown, 1e-6)

        collectJob.cancel()
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-UI-2825.1")
    fun testReloadLocalHrvEntries_preservesLoadedEntriesOnTransientError_andPropagatesCancellation_tstUi2825_1() =
        runTest(testDispatcher) {
            val existing = HrvReadinessEntry(
                id = 55L,
                timestampMs = 1_760_200_000_000L,
                dateIso = java.time.LocalDate.now().toString(),
                timezoneId = "UTC",
                restingHrBpm = 50,
                rmssdMs = 64.0,
                lnRmssd = 4.16,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true
            )
            var callCount = 0
            coEvery { mockHrvRepo.getAllEntries() } coAnswers {
                callCount++
                when (callCount) {
                    1 -> listOf(existing)
                    2 -> throw IllegalStateException("Transient SQLite busy error")
                    else -> throw kotlinx.coroutines.CancellationException("Cancelled reload")
                }
            }
            val viewModel = AthleteProfileViewModel(
                application = mockApplication,
                workoutRepository = mockWorkoutRepo,
                ioDispatcher = testDispatcher
            )
            val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.hrvUiState.collect {} }
            testScheduler.advanceUntilIdle()
            assertEquals(1, viewModel.hrvUiState.value.hrvReadinessEntries.size)

            // Non-cancellation error must NOT wipe previously loaded HRV entries
            viewModel.loadHrvData()
            testScheduler.advanceUntilIdle()
            assertEquals(
                "Transient DB error must preserve previously loaded HRV entries",
                listOf(existing),
                viewModel.hrvUiState.value.hrvReadinessEntries
            )

            // CancellationException must propagate rather than wiping entries
            viewModel.loadHrvData()
            testScheduler.advanceUntilIdle()
            assertEquals(
                "CancellationException must not wipe previously loaded HRV entries",
                listOf(existing),
                viewModel.hrvUiState.value.hrvReadinessEntries
            )
            collectJob.cancel()
        }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-UI-2825.1")
    fun testDisabledModels_skipSqliteQueriesAndHydrateWhenReEnabled_tstUi2825_1() =
        runTest(testDispatcher) {
            val tuningFlow = MutableStateFlow(
                TuningConfig(
                    enablePmcModel = false,
                    enableCardioPowerDynamics = false
                )
            )
            val customTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
            every { customTuning.tuningConfigFlow } returns tuningFlow
            every { TuningPreferencesDataStore.getInstance(any()) } returns customTuning
            every { mockSettingsDataStore.mmpDensityHeatmapEnabledFlow } returns flowOf(false)
            every { mockWorkoutRepo.getAthleteMmpBenchmarks(any(), any()) } returns emptyList()

            val viewModel = createViewModel(emptyList())
            val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
            testScheduler.advanceUntilIdle()

            io.mockk.verify(exactly = 0) { mockWorkoutRepo.getCardioPowerDynamicsFitnessTrendSamples(any()) }
            io.mockk.verify(exactly = 0) { mockWorkoutRepo.getWorkoutTrainingLoadRecords() }
            io.mockk.verify(exactly = 1) {
                mockWorkoutRepo.getAthleteMmpBenchmarks(com.atrainingtracker.trainingtracker.database.MmpTimeWindow.ALL_TIME, any())
            }
            io.mockk.verify(exactly = 0) { mockWorkoutRepo.getAthleteMmpDensityGrid(any(), any()) }

            // Re-enabling Cardio-Power & PMC hydrates skipped queries reactively
            tuningFlow.value = TuningConfig(enablePmcModel = true, enableCardioPowerDynamics = true)
            testScheduler.advanceUntilIdle()
            io.mockk.verify(exactly = 1) { mockWorkoutRepo.getCardioPowerDynamicsFitnessTrendSamples(0.50) }
            io.mockk.verify(exactly = 1) { mockWorkoutRepo.getWorkoutTrainingLoadRecords() }

            collectJob.cancel()
        }
}
