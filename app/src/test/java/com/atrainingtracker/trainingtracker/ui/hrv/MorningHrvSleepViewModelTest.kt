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
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectManager
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectSleepSession
import com.atrainingtracker.trainingtracker.database.hrv.HrvContextTagCodec
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDatabaseManager
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDbHelper
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.repositories.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.database.hrv.StructuredHrvTagDetails
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.settings.SleepInputMode
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.yield
import java.util.concurrent.atomic.AtomicBoolean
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
import java.time.LocalTime
import java.util.UUID

/**
 * ViewModel & DataStore integration tests for Morning Check Bedtime & Wake-up smart defaults,
 * Health Connect prefill precedence, today-entry hydration safety, and mode-aware persistence
 * (`REQ-HRV-055.1`–`.3`, `TST-HRV-055.3`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MorningHrvSleepViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var application: Application
    private lateinit var hrvRepository: HrvReadinessRepository
    private lateinit var banalRepository: BANALServiceRepository
    private lateinit var tuningDataStore: TuningPreferencesDataStore
    private lateinit var dataStoreScope: CoroutineScope
    private val testDispatcher = StandardTestDispatcher()
    private val fixedDate = LocalDate.of(2026, 12, 1)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        application = ApplicationProvider.getApplicationContext()
        val prefs = application.getSharedPreferences("test_prefs_sleep_vm", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        TrainingApplication.setSharedPreferencesForTesting(prefs)

        application.deleteDatabase(HrvReadinessDbHelper.DB_NAME)
        HrvReadinessDatabaseManager.resetForTesting(null)
        HrvReadinessRepository.resetForTesting(null)
        TuningPreferencesDataStore.setInstanceForTesting(null)
        BANALServiceRepository.resetForTesting(null)

        val dbManager = HrvReadinessDatabaseManager.getInstance(application)
        hrvRepository = HrvReadinessRepository(dbManager, testDispatcher)
        HrvReadinessRepository.resetForTesting(hrvRepository)
        banalRepository = BANALServiceRepository.getInstance(application)
        dataStoreScope = CoroutineScope(testDispatcher + SupervisorJob())
        val rawDataStore = PreferenceDataStoreFactory.create(
            scope = dataStoreScope,
            produceFile = { File(tempFolder.root, "tuning_${UUID.randomUUID()}.preferences_pb") }
        )
        tuningDataStore = TuningPreferencesDataStore.createForTesting(
            context = application,
            testScope = dataStoreScope,
            dataStoreOverride = rawDataStore
        )
        TuningPreferencesDataStore.setInstanceForTesting(tuningDataStore)
    }

    @After
    fun tearDown() {
        unmockkObject(HealthConnectManager)
        BANALServiceRepository.resetForTesting(null)
        TuningPreferencesDataStore.setInstanceForTesting(null)
        dataStoreScope.cancel()
        Dispatchers.resetMain()
        application.deleteDatabase(HrvReadinessDbHelper.DB_NAME)
        HrvReadinessDatabaseManager.resetForTesting(null)
        HrvReadinessRepository.resetForTesting(null)
    }

    private fun createViewModel(nowTime: LocalTime): MorningHrvCheckViewModel = MorningHrvCheckViewModel(
        application = application,
        banalServiceRepository = banalRepository,
        hrvReadinessRepository = hrvRepository,
        dispatcher = testDispatcher,
        ioDispatcher = testDispatcher,
        localTimeProvider = { nowTime },
        localDateProvider = { fixedDate }
    )

    @Test
    fun testSmartDefaults_beforeCutoffAfterCutoffAndOver14hFallback_TST_HRV_055_3() = runTest(testDispatcher) {
        mockkObject(HealthConnectManager)
        coEvery { HealthConnectManager.getLastNightSleepSession(any(), any()) } returns null

        tuningDataStore.saveLastSleepTimes(22 * 60 + 45, 6 * 60 + 15)
        tuningDataStore.saveTuningConfig(
            TuningConfig(
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                morningCheckCutoffHour = 8
            )
        )

        // AC 3: Opened at 06:32 before cutoff (8:00) -> bedtime 22:45, wake 06:30, duration 465m (7h 45m)
        val morningVm = createViewModel(LocalTime.of(6, 32))
        advanceUntilIdle()
        assertEquals(22 * 60 + 45, morningVm.uiState.value.sleepBedtimeMinutes)
        assertEquals(6 * 60 + 30, morningVm.uiState.value.sleepWakeMinutes)
        assertEquals(465, morningVm.uiState.value.sleepDurationMinutes)

        // Opened past cutoff (09:15 >= 8:00) -> fallback wake 06:15
        val lateVm = createViewModel(LocalTime.of(9, 15))
        advanceUntilIdle()
        assertEquals(22 * 60 + 45, lateVm.uiState.value.sleepBedtimeMinutes)
        assertEquals(6 * 60 + 15, lateVm.uiState.value.sleepWakeMinutes)
        assertEquals(450, lateVm.uiState.value.sleepDurationMinutes)

        // Duration > 14h (bed 16:00 -> now 06:30 = 14h 30m > 14h) -> fallback wake 06:15
        tuningDataStore.saveLastSleepTimes(16 * 60, 6 * 60 + 15)
        val over14hVm = createViewModel(LocalTime.of(6, 30))
        advanceUntilIdle()
        assertEquals(16 * 60, over14hVm.uiState.value.sleepBedtimeMinutes)
        assertEquals(6 * 60 + 15, over14hVm.uiState.value.sleepWakeMinutes)
    }

    @Test
    fun testHealthConnectPrefill_appliesWhenUneditedAndBlockedByManualEdit_TST_HRV_055_3() = runTest(testDispatcher) {
        mockkObject(HealthConnectManager)
        coEvery { HealthConnectManager.getLastNightSleepSession(any(), any()) } returns HealthConnectSleepSession(
            durationMinutes = 460,
            bedtimeMin = 23 * 60 + 10,
            wakeTimeMin = 6 * 60 + 50
        )

        // AC 4: Unedited -> HC pre-fills 23:10 -> 06:50 (460m)
        val uneditedVm = createViewModel(LocalTime.of(7, 12))
        advanceUntilIdle()
        assertEquals(23 * 60 + 10, uneditedVm.uiState.value.sleepBedtimeMinutes)
        assertEquals(6 * 60 + 50, uneditedVm.uiState.value.sleepWakeMinutes)
        assertEquals(460, uneditedVm.uiState.value.sleepDurationMinutes)

        // Manual edit before HC finishes -> HC must NOT overwrite manual choice
        val manualVm = createViewModel(LocalTime.of(7, 12))
        manualVm.setSleepBedtimeMinutes(22 * 60)
        manualVm.setSleepWakeMinutes(6 * 60)
        advanceUntilIdle()
        assertEquals(22 * 60, manualVm.uiState.value.sleepBedtimeMinutes)
        assertEquals(6 * 60, manualVm.uiState.value.sleepWakeMinutes)
        assertEquals(480, manualVm.uiState.value.sleepDurationMinutes)
    }

    @Test
    fun testHydratedTodayEntry_blocksSmartDefaultAndHcWithoutBindingHrvRow_TST_HRV_055_3() = runTest(testDispatcher) {
        mockkObject(HealthConnectManager)
        coEvery { HealthConnectManager.getLastNightSleepSession(any(), any()) } returns HealthConnectSleepSession(
            durationMinutes = 460,
            bedtimeMin = 23 * 60 + 10,
            wakeTimeMin = 6 * 60 + 50
        )

        // Insert a pre-existing HRV-bearing row for today with persisted bedtime/wake
        hrvRepository.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1_733_032_800_000L,
                dateIso = fixedDate.toString(),
                timezoneId = "Europe/Berlin",
                restingHrBpm = 50,
                rmssdMs = 66.0,
                lnRmssd = 4.19,
                hrvScore100 = 83.8,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                sleepDurationMin = 445,
                sleepBedtimeMin = 23 * 60 + 15,
                sleepWakeMin = 6 * 60 + 40
            )
        )

        val vm = createViewModel(LocalTime.of(7, 0))
        advanceUntilIdle()

        // Hydrated Entry > HC Prefill > Smart Default
        assertEquals(23 * 60 + 15, vm.uiState.value.sleepBedtimeMinutes)
        assertEquals(6 * 60 + 40, vm.uiState.value.sleepWakeMinutes)
        assertEquals(445, vm.uiState.value.sleepDurationMinutes)
        assertNull("Hydration must NEVER bind savedWellnessEntryId to pre-existing HRV row", vm.uiState.value.savedWellnessEntryId)
        assertNull("Hydration must NEVER bind savedEntryId to pre-existing HRV row", vm.uiState.value.savedEntryId)
    }

    @Test
    fun testSaveBedtimeWakePersistsColumnsAndLastSleepTimes_unclobberedBySaveTuningConfig_TST_HRV_055_3() =
        runTest(testDispatcher) {
            mockkObject(HealthConnectManager)
            coEvery { HealthConnectManager.getLastNightSleepSession(any(), any()) } returns null

            val vm = createViewModel(LocalTime.of(7, 0))
            advanceUntilIdle()
            vm.setWellnessTogglesForTesting(
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                sleepInputMode = SleepInputMode.BEDTIME_AND_WAKE
            )
            vm.setSleepBedtimeMinutes(23 * 60 + 15)
            vm.setSleepWakeMinutes(6 * 60 + 40)

            val savedId = vm.saveStandaloneWellness()
            advanceUntilIdle()
            assertTrue(savedId > 0L)

            val persisted = hrvRepository.getEntryById(savedId)
            assertNotNull(persisted)
            assertEquals(445, persisted!!.sleepDurationMin)
            assertEquals(23 * 60 + 15, persisted.sleepBedtimeMin)
            assertEquals(6 * 60 + 40, persisted.sleepWakeMin)
            assertEquals(23 * 60 + 15 to 6 * 60 + 40, tuningDataStore.lastSleepTimesFlow.first())

            // Saving unrelated TuningConfig must NOT clobber learned last-sleep times
            tuningDataStore.saveTuningConfig(TuningConfig(morningCheckCutoffHour = 10))
            assertEquals(23 * 60 + 15 to 6 * 60 + 40, tuningDataStore.lastSleepTimesFlow.first())
        }

    @Test
    fun testSwitchToDurationSlider_nullsBedtimeWakeOnExistingRowAndSkipsLastSleepSave_TST_HRV_055_3() =
        runTest(testDispatcher) {
            mockkObject(HealthConnectManager)
            coEvery { HealthConnectManager.getLastNightSleepSession(any(), any()) } returns null

            tuningDataStore.saveLastSleepTimes(22 * 60 + 30, 6 * 60)

            val vm = createViewModel(LocalTime.of(9, 0))
            advanceUntilIdle()
            vm.setWellnessTogglesForTesting(
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                sleepInputMode = SleepInputMode.BEDTIME_AND_WAKE
            )
            vm.setSleepBedtimeMinutes(23 * 60)
            vm.setSleepWakeMinutes(7 * 60)
            val rowId = vm.saveStandaloneWellness()
            advanceUntilIdle()
            assertEquals(23 * 60, hrvRepository.getEntryById(rowId)!!.sleepBedtimeMin)

            // Switch to DURATION_SLIDER and re-save existing row -> bedtime/wake explicitly nulled & lastSleepTimes untouched
            vm.setWellnessTogglesForTesting(
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                sleepInputMode = SleepInputMode.DURATION_SLIDER
            )
            vm.setSleepDurationMinutes(420)
            vm.saveStandaloneWellness()
            advanceUntilIdle()

            val updated = hrvRepository.getEntryById(rowId)!!
            assertEquals(420, updated.sleepDurationMin)
            assertNull("Slider mode save must null sleepBedtimeMin", updated.sleepBedtimeMin)
            assertNull("Slider mode save must null sleepWakeMin", updated.sleepWakeMin)
            assertEquals(23 * 60 to 7 * 60, tuningDataStore.lastSleepTimesFlow.first())
        }

    @Test
    fun testDurationSliderMode_preservesDefault450At0100AcrossBothEmissionOrderings_TST_HRV_055_3() =
        runTest(testDispatcher) {
            mockkObject(HealthConnectManager)
            coEvery { HealthConnectManager.getLastNightSleepSession(any(), any()) } returns null

            // End-to-end real DataStore: DURATION_SLIDER opened at 01:00 before cutoff without HC
            // must preserve classic 450 min (7h 30m) instead of clobbering to 120 min (23:00 -> 01:00).
            val sliderConfig = TuningConfig(
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                sleepInputMode = SleepInputMode.DURATION_SLIDER,
                morningCheckCutoffHour = 8
            )
            tuningDataStore.saveLastSleepTimes(23 * 60, 6 * 60 + 30)
            tuningDataStore.saveTuningConfig(sliderConfig)

            val realVm = createViewModel(LocalTime.of(1, 0))
            advanceUntilIdle()
            assertEquals(SleepInputMode.DURATION_SLIDER, realVm.uiState.value.sleepInputMode)
            assertEquals(SleepScheduleMath.DEFAULT_SLEEP_DURATION_MIN, realVm.uiState.value.sleepDurationMinutes)

            // Deterministic emission-order tests: both lastSleepTimesFlow-before-tuningConfigFlow
            // and tuningConfigFlow-before-lastSleepTimesFlow must preserve/restore 450 min.
            try {
                // Ordering A: lastSleepTimesFlow emits BEFORE tuningConfigFlow
                val configFlowA = MutableSharedFlow<TuningConfig>()
                val lastSleepFlowA = MutableSharedFlow<Pair<Int, Int>>()
                val mockStoreA = mockk<TuningPreferencesDataStore>(relaxed = true)
                every { mockStoreA.tuningConfigFlow } returns configFlowA
                every { mockStoreA.lastSleepTimesFlow } returns lastSleepFlowA
                TuningPreferencesDataStore.setInstanceForTesting(mockStoreA)

                val vmOrderA = createViewModel(LocalTime.of(1, 0))
                runCurrent()
                lastSleepFlowA.emit(23 * 60 to 6 * 60 + 30)
                runCurrent()
                configFlowA.emit(sliderConfig)
                advanceUntilIdle()
                assertEquals(SleepInputMode.DURATION_SLIDER, vmOrderA.uiState.value.sleepInputMode)
                assertEquals(
                    "lastSleepTimesFlow-before-tuningConfigFlow must restore 450 min in DURATION_SLIDER mode",
                    SleepScheduleMath.DEFAULT_SLEEP_DURATION_MIN,
                    vmOrderA.uiState.value.sleepDurationMinutes
                )

                // Ordering B: tuningConfigFlow emits BEFORE lastSleepTimesFlow
                val configFlowB = MutableSharedFlow<TuningConfig>()
                val lastSleepFlowB = MutableSharedFlow<Pair<Int, Int>>()
                val mockStoreB = mockk<TuningPreferencesDataStore>(relaxed = true)
                every { mockStoreB.tuningConfigFlow } returns configFlowB
                every { mockStoreB.lastSleepTimesFlow } returns lastSleepFlowB
                TuningPreferencesDataStore.setInstanceForTesting(mockStoreB)

                val vmOrderB = createViewModel(LocalTime.of(1, 0))
                runCurrent()
                configFlowB.emit(sliderConfig)
                runCurrent()
                lastSleepFlowB.emit(23 * 60 to 6 * 60 + 30)
                advanceUntilIdle()
                assertEquals(SleepInputMode.DURATION_SLIDER, vmOrderB.uiState.value.sleepInputMode)
                assertEquals(
                    "tuningConfigFlow-before-lastSleepTimesFlow must preserve 450 min in DURATION_SLIDER mode",
                    SleepScheduleMath.DEFAULT_SLEEP_DURATION_MIN,
                    vmOrderB.uiState.value.sleepDurationMinutes
                )
            } finally {
                TuningPreferencesDataStore.setInstanceForTesting(tuningDataStore)
            }
        }

    @Test
    fun testSaveStandaloneWellness_persistsLastSleepTimesBeforeReturningWithoutExtraAdvance_TST_HRV_055_3() =
        runTest(testDispatcher) {
            mockkObject(HealthConnectManager)
            coEvery { HealthConnectManager.getLastNightSleepSession(any(), any()) } returns null

            // Part 1: Deterministic synchronous-before-return proof (would fail with fire-and-forget launch)
            val persistedBeforeReturn = AtomicBoolean(false)
            val mockStore = mockk<TuningPreferencesDataStore>(relaxed = true)
            every { mockStore.tuningConfigFlow } returns MutableSharedFlow()
            every { mockStore.lastSleepTimesFlow } returns MutableSharedFlow()
            coEvery { mockStore.saveLastSleepTimes(22 * 60 + 40, 6 * 60 + 25) } coAnswers {
                yield()
                persistedBeforeReturn.set(true)
            }
            TuningPreferencesDataStore.setInstanceForTesting(mockStore)
            try {
                val mockVm = createViewModel(LocalTime.of(7, 0))
                advanceUntilIdle()
                mockVm.setWellnessTogglesForTesting(
                    enableMorningSleepAndWellness = true,
                    enableSleepDurationAndQuality = true,
                    sleepInputMode = SleepInputMode.BEDTIME_AND_WAKE
                )
                mockVm.setSleepBedtimeMinutes(22 * 60 + 40)
                mockVm.setSleepWakeMinutes(6 * 60 + 25)

                val mockSavedId = mockVm.saveStandaloneWellness()
                assertTrue("Standalone wellness row must be saved", mockSavedId > 0L)
                assertTrue(
                    "saveLastSleepTimes must complete before saveStandaloneWellness() returns without advanceUntilIdle()",
                    persistedBeforeReturn.get()
                )
            } finally {
                TuningPreferencesDataStore.setInstanceForTesting(tuningDataStore)
            }

            // Part 2: End-to-end real DataStore persistence without extra advanceUntilIdle()
            val realVm = createViewModel(LocalTime.of(7, 0))
            advanceUntilIdle()
            realVm.setWellnessTogglesForTesting(
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                sleepInputMode = SleepInputMode.BEDTIME_AND_WAKE
            )
            realVm.setSleepBedtimeMinutes(22 * 60 + 40)
            realVm.setSleepWakeMinutes(6 * 60 + 25)

            val savedId = realVm.saveStandaloneWellness()
            assertTrue("Standalone wellness row must be saved", savedId > 0L)
            assertEquals(22 * 60 + 40 to 6 * 60 + 25, tuningDataStore.lastSleepTimesFlow.first())
        }

    @Test
    fun testSleepPrefillAndSmartDefault_keepHasUserEditedWellnessFalseUntilManualEdit_TST_HRV_055_3() =
        runTest(testDispatcher) {
            mockkObject(HealthConnectManager)
            coEvery { HealthConnectManager.getLastNightSleepSession(any(), any()) } returns
                com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectSleepSession(
                    durationMinutes = 460,
                    bedtimeMin = 23 * 60 + 10,
                    wakeTimeMin = 6 * 60 + 50
                )

            val vm = createViewModel(LocalTime.of(6, 55))
            advanceUntilIdle()
            assertEquals(460, vm.uiState.value.sleepDurationMinutes)
            assertFalse(
                "Smart defaults and Health Connect prefill must not mark wellness as user-edited",
                vm.uiState.value.hasUserEditedWellness
            )

            vm.setSleepBedtimeMinutes(23 * 60 + 5)
            assertTrue(
                "Manual bedtime edit must mark wellness as user-edited",
                vm.uiState.value.hasUserEditedWellness
            )
        }

    @com.atrainingtracker.trainingtracker.testing.Tst("TST-SET-153.6")
    @Test
    fun testExternalHealthConnectSleepPrefill_suppressesSleepExportUntilManualEdit_tstSet153_6() =
        runTest(testDispatcher) {
            mockkObject(HealthConnectManager)
            coEvery { HealthConnectManager.getLastNightSleepSession(any(), any()) } returns
                com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectSleepSession(
                    durationMinutes = 460,
                    bedtimeMin = 23 * 60 + 10,
                    wakeTimeMin = 6 * 60 + 50,
                    sourcePackageName = "com.samsung.android.shealth"
                )

            val persistedEvents = mutableListOf<Pair<com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry, Boolean>>()
            val hookedRepo = com.atrainingtracker.trainingtracker.repositories.HrvReadinessRepository(
                databaseManager = com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDatabaseManager.getInstance(
                    androidx.test.core.app.ApplicationProvider.getApplicationContext()
                ),
                ioDispatcher = testDispatcher,
                onEntryPersisted = { entry, skipSleep -> persistedEvents.add(entry to skipSleep) }
            )
            hrvRepository = hookedRepo

            val vm = createViewModel(LocalTime.of(6, 55))
            advanceUntilIdle()
            vm.setWellnessTogglesForTesting(
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                sleepInputMode = SleepInputMode.BEDTIME_AND_WAKE
            )
            assertTrue(
                "External HC sleep prefill must flag isSleepPrefilledFromExternalHealthConnect",
                vm.uiState.value.isSleepPrefilledFromExternalHealthConnect
            )

            // Saving without editing sleep suppresses SleepSessionRecord export (skipSleep == true)
            val savedId = vm.saveStandaloneWellness()
            advanceUntilIdle()
            assertTrue(savedId > 0L)
            assertEquals(1, persistedEvents.size)
            assertTrue("Unedited external HC sleep must skip sleep export", persistedEvents[0].second)

            // Once user explicitly edits sleep, flag clears and re-save exports sleep (skipSleep == false)
            vm.setSleepWakeMinutes(7 * 60)
            assertFalse(vm.uiState.value.isSleepPrefilledFromExternalHealthConnect)
            vm.saveStandaloneWellness()
            advanceUntilIdle()
            assertEquals(2, persistedEvents.size)
            assertFalse("Manually edited sleep must allow sleep export", persistedEvents[1].second)
        }

    @Tst("TST-HRV-041")
    @Test
    fun testSameDayHydration_restoresAllStoredWellnessFieldsIncludingRatingsAndStructuredContextTags_TST_HRV_041() =
        runTest(testDispatcher) {
            mockkObject(HealthConnectManager)
            coEvery { HealthConnectManager.getLastNightSleepSession(any(), any()) } returns null

            val storedInjured = StructuredHrvTagDetails(
                severity = HrvContextTagCodec.SEVERITY_MODERATE,
                detailKeys = setOf(HrvContextTagCodec.REGION_KNEE),
                note = "stairs"
            )
            val storedSick = StructuredHrvTagDetails(
                severity = HrvContextTagCodec.SEVERITY_SEVERE,
                detailKeys = setOf(HrvContextTagCodec.SYMPTOM_FEVER, HrvContextTagCodec.SYMPTOM_SORE_THROAT),
                note = "38.5C"
            )

            val firstVm = createViewModel(LocalTime.of(7, 0))
            advanceUntilIdle()
            firstVm.setWellnessTogglesForTesting(
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true,
                enableMuscleSoreness = true,
                enableContextTags = true,
                sleepInputMode = SleepInputMode.BEDTIME_AND_WAKE
            )
            firstVm.setSleepBedtimeMinutes(22 * 60 + 30)
            firstVm.setSleepWakeMinutes(6 * 60 + 15)
            firstVm.setSleepQuality(4)
            firstVm.setMorningEnergy(2)
            firstVm.setMuscleFeel(2)
            firstVm.toggleContextTag(HrvContextTagCodec.TAG_ALCOHOL)
            firstVm.setAlcoholPortions(3)
            firstVm.toggleContextTag(HrvContextTagCodec.TAG_INJURED)
            firstVm.updateStructuredTagDetails(HrvContextTagCodec.TAG_INJURED, storedInjured)
            firstVm.toggleContextTag(HrvContextTagCodec.TAG_SICK)
            firstVm.updateStructuredTagDetails(HrvContextTagCodec.TAG_SICK, storedSick)
            firstVm.toggleContextTag(HrvContextTagCodec.TAG_TRAVEL)

            val savedId = firstVm.saveStandaloneWellness()
            advanceUntilIdle()
            assertTrue(savedId > 0L)
            firstVm.onCleared()

            // Re-enter Morning Check on the same day
            val reopenedVm = createViewModel(LocalTime.of(7, 25))
            advanceUntilIdle()

            val state = reopenedVm.uiState.value
            assertEquals(22 * 60 + 30, state.sleepBedtimeMinutes)
            assertEquals(6 * 60 + 15, state.sleepWakeMinutes)
            assertEquals(465, state.sleepDurationMinutes)
            assertEquals(4, state.sleepQuality1To5)
            assertEquals(2, state.morningEnergy1To5)
            assertEquals(2, state.muscleFeel1To5)
            assertEquals(
                setOf(
                    HrvContextTagCodec.TAG_ALCOHOL,
                    HrvContextTagCodec.TAG_INJURED,
                    HrvContextTagCodec.TAG_SICK,
                    HrvContextTagCodec.TAG_TRAVEL
                ),
                state.selectedContextTags
            )
            assertEquals(3, state.alcoholPortions)
            assertEquals(storedInjured, state.injuredDetails)
            assertEquals(storedSick, state.sickDetails)
            assertFalse("Same-day hydration must keep hasUserEditedWellness=false", state.hasUserEditedWellness)
            assertEquals("Standalone row must bind savedWellnessEntryId for duplicate-free re-save", savedId, state.savedWellnessEntryId)
            assertTrue("Hydrated standalone row must reflect already-saved state", state.isWellnessSaved)
            assertNull("Hydration must never bind savedEntryId", state.savedEntryId)
        }

    @Tst("TST-HRV-055.3")
    @Test
    fun testSameDayHydration_durationSliderModeRestoresStoredDurationAndBlocksHcAndSmartDefault_TST_HRV_055_3() =
        runTest(testDispatcher) {
            mockkObject(HealthConnectManager)
            coEvery { HealthConnectManager.getLastNightSleepSession(any(), any()) } returns HealthConnectSleepSession(
                durationMinutes = 460,
                bedtimeMin = 23 * 60 + 10,
                wakeTimeMin = 6 * 60 + 50,
                sourcePackageName = "com.samsung.android.shealth"
            )

            tuningDataStore.saveTuningConfig(
                TuningConfig(
                    enableMorningSleepAndWellness = true,
                    enableSleepDurationAndQuality = true,
                    enableMorningEnergy = true,
                    sleepInputMode = SleepInputMode.DURATION_SLIDER,
                    morningCheckCutoffHour = 8
                )
            )
            hrvRepository.insertEntry(
                HrvReadinessEntry(
                    timestampMs = 1_733_032_800_000L,
                    dateIso = fixedDate.toString(),
                    timezoneId = "Europe/Berlin",
                    posture = HrvPosture.SUPINE,
                    isPrimaryForDay = true,
                    sleepDurationMin = 390,
                    sleepBedtimeMin = null,
                    sleepWakeMin = null,
                    sleepQuality1To5 = 2,
                    morningEnergy1To5 = 4
                )
            )

            val vm = createViewModel(LocalTime.of(6, 45))
            advanceUntilIdle()

            assertEquals(SleepInputMode.DURATION_SLIDER, vm.uiState.value.sleepInputMode)
            assertEquals(390, vm.uiState.value.sleepDurationMinutes)
            assertEquals(2, vm.uiState.value.sleepQuality1To5)
            assertEquals(4, vm.uiState.value.morningEnergy1To5)
            assertFalse(vm.uiState.value.isSleepPrefilledFromExternalHealthConnect)
            assertFalse(vm.uiState.value.hasUserEditedWellness)
        }

    @Tst("TST-HRV-041")
    @Test
    fun testSameDayHydration_hrvBearingEntryHydratesAllFieldsWhileKeepingHasUserEditedFalseAndIdsUnbound_TST_HRV_041() =
        runTest(testDispatcher) {
            mockkObject(HealthConnectManager)
            coEvery { HealthConnectManager.getLastNightSleepSession(any(), any()) } returns null

            hrvRepository.insertEntry(
                HrvReadinessEntry(
                    timestampMs = 1_733_032_800_000L,
                    dateIso = fixedDate.toString(),
                    timezoneId = "Europe/Berlin",
                    restingHrBpm = 50,
                    rmssdMs = 66.0,
                    lnRmssd = 4.19,
                    hrvScore100 = 83.8,
                    posture = HrvPosture.SUPINE,
                    isPrimaryForDay = true,
                    sleepDurationMin = 445,
                    sleepBedtimeMin = 23 * 60 + 15,
                    sleepWakeMin = 6 * 60 + 40,
                    sleepQuality1To5 = 5,
                    morningEnergy1To5 = 2,
                    muscleSoreness1To5 = 4, // Muscle Feel = 2
                    contextTags = "Alcohol:2,Travel"
                )
            )

            val vm = createViewModel(LocalTime.of(7, 10))
            advanceUntilIdle()

            val state = vm.uiState.value
            assertEquals(23 * 60 + 15, state.sleepBedtimeMinutes)
            assertEquals(6 * 60 + 40, state.sleepWakeMinutes)
            assertEquals(445, state.sleepDurationMinutes)
            assertEquals(5, state.sleepQuality1To5)
            assertEquals(2, state.morningEnergy1To5)
            assertEquals(2, state.muscleFeel1To5)
            assertEquals(setOf(HrvContextTagCodec.TAG_ALCOHOL, HrvContextTagCodec.TAG_TRAVEL), state.selectedContextTags)
            assertEquals(2, state.alcoholPortions)
            assertFalse(state.hasUserEditedWellness)
            assertFalse(state.isWellnessSaved)
            assertNull("Hydration must NEVER bind savedWellnessEntryId to prior HRV row", state.savedWellnessEntryId)
            assertNull("Hydration must NEVER bind savedEntryId to prior HRV row", state.savedEntryId)
        }

    @Tst("TST-HRV-041")
    @Test
    fun testSameDayHydration_manualEditsBeforeAsyncHydrationCompletesAreNeverOverwritten_TST_HRV_041() =
        runTest(testDispatcher) {
            mockkObject(HealthConnectManager)
            coEvery { HealthConnectManager.getLastNightSleepSession(any(), any()) } returns null

            val standaloneId = hrvRepository.insertEntry(
                HrvReadinessEntry(
                    timestampMs = 1_733_032_800_000L,
                    dateIso = fixedDate.toString(),
                    timezoneId = "Europe/Berlin",
                    posture = HrvPosture.SUPINE,
                    isPrimaryForDay = true,
                    sleepDurationMin = 390,
                    sleepBedtimeMin = 23 * 60,
                    sleepWakeMin = 5 * 60 + 30,
                    sleepQuality1To5 = 2,
                    morningEnergy1To5 = 1,
                    muscleSoreness1To5 = 5, // Muscle Feel = 1
                    contextTags = "Alcohol:3,Travel"
                )
            )

            val vm = createViewModel(LocalTime.of(7, 10))
            // User edits sleep, sleepQuality, muscleFeel, and context tags BEFORE async hydration finishes
            vm.setSleepDurationMinutes(510)
            vm.setSleepQuality(5)
            vm.setMuscleFeel(4)
            vm.toggleContextTag(HrvContextTagCodec.TAG_REST)

            advanceUntilIdle()

            val state = vm.uiState.value
            assertEquals("Manual sleep edit must win over hydration", 510, state.sleepDurationMinutes)
            assertEquals("Manual sleepQuality edit must win over hydration", 5, state.sleepQuality1To5)
            assertEquals("Manual muscleFeel edit must win over hydration", 4, state.muscleFeel1To5)
            assertEquals(
                "Manual context tag edit must win over hydration",
                setOf(HrvContextTagCodec.TAG_REST),
                state.selectedContextTags
            )
            assertNull("Manual tag edit must not be clobbered by stored alcohol portions", state.alcoholPortions)
            assertEquals("Unedited morningEnergy must still hydrate from stored entry", 1, state.morningEnergy1To5)
            assertTrue(state.hasUserEditedWellness)
            assertFalse("Unsaved manual edit must keep isWellnessSaved=false", state.isWellnessSaved)
            assertEquals(standaloneId, state.savedWellnessEntryId)
        }

    @Tst("TST-HRV-041")
    @Test
    fun testSameDayHydration_noWellnessTodayPreservesDefaultsHcPrefillAndPriorDayCarryOver_andTodayTagOverridesYesterday_TST_HRV_041() =
        runTest(testDispatcher) {
            mockkObject(HealthConnectManager)
            coEvery { HealthConnectManager.getLastNightSleepSession(any(), any()) } returns HealthConnectSleepSession(
                durationMinutes = 460,
                bedtimeMin = 23 * 60 + 10,
                wakeTimeMin = 6 * 60 + 50
            )

            val yesterday = fixedDate.minusDays(1)
            val yesterdayInjured = StructuredHrvTagDetails(
                severity = HrvContextTagCodec.SEVERITY_MODERATE,
                detailKeys = setOf(HrvContextTagCodec.REGION_CALF),
                note = "soleus"
            )
            val yesterdaySick = StructuredHrvTagDetails(
                severity = HrvContextTagCodec.SEVERITY_SEVERE,
                detailKeys = setOf(HrvContextTagCodec.SYMPTOM_FEVER),
                note = "yesterday flu"
            )
            hrvRepository.insertEntry(
                HrvReadinessEntry(
                    timestampMs = 1_732_946_400_000L,
                    dateIso = yesterday.toString(),
                    timezoneId = "Europe/Berlin",
                    posture = HrvPosture.SUPINE,
                    isPrimaryForDay = true,
                    contextTags = HrvContextTagCodec.encode(
                        selectedTags = setOf(HrvContextTagCodec.TAG_INJURED, HrvContextTagCodec.TAG_SICK),
                        injuredDetails = yesterdayInjured,
                        sickDetails = yesterdaySick
                    )
                )
            )
            // Also insert an HRV-only entry for today (all wellness columns null) -> must not block defaults/HC/carry-over
            hrvRepository.insertEntry(
                HrvReadinessEntry(
                    timestampMs = 1_733_032_800_000L,
                    dateIso = fixedDate.toString(),
                    timezoneId = "Europe/Berlin",
                    restingHrBpm = 52,
                    rmssdMs = 64.0,
                    lnRmssd = 4.16,
                    hrvScore100 = 83.2,
                    posture = HrvPosture.SUPINE,
                    isPrimaryForDay = true
                )
            )

            val noWellnessVm = createViewModel(LocalTime.of(7, 15))
            advanceUntilIdle()
            assertEquals(460, noWellnessVm.uiState.value.sleepDurationMinutes)
            assertEquals(3, noWellnessVm.uiState.value.sleepQuality1To5)
            assertEquals(3, noWellnessVm.uiState.value.morningEnergy1To5)
            assertEquals(HrvReadinessEntry.DEFAULT_MUSCLE_FEEL_1_5, noWellnessVm.uiState.value.muscleFeel1To5)
            assertTrue(noWellnessVm.uiState.value.selectedContextTags.isEmpty())
            assertFalse(noWellnessVm.uiState.value.hasUserEditedWellness)
            assertNull(noWellnessVm.uiState.value.savedWellnessEntryId)

            noWellnessVm.toggleContextTag(HrvContextTagCodec.TAG_INJURED)
            advanceUntilIdle()
            assertEquals(yesterdayInjured, noWellnessVm.uiState.value.effectiveInjuredDetails)

            // Now add today's stored Sick entry -> today's structured details must NOT be clobbered by yesterday's carry-over
            val todaySick = StructuredHrvTagDetails(
                severity = HrvContextTagCodec.SEVERITY_MILD,
                detailKeys = setOf(HrvContextTagCodec.SYMPTOM_HEADACHE),
                note = "recovering"
            )
            hrvRepository.insertEntry(
                HrvReadinessEntry(
                    timestampMs = 1_733_036_400_000L,
                    dateIso = fixedDate.toString(),
                    timezoneId = "Europe/Berlin",
                    posture = HrvPosture.SUPINE,
                    isPrimaryForDay = false,
                    contextTags = HrvContextTagCodec.encode(
                        selectedTags = setOf(HrvContextTagCodec.TAG_SICK),
                        sickDetails = todaySick
                    )
                )
            )

            val hydratedTagVm = createViewModel(LocalTime.of(7, 20))
            advanceUntilIdle()
            assertEquals(setOf(HrvContextTagCodec.TAG_SICK), hydratedTagVm.uiState.value.selectedContextTags)
            assertEquals(todaySick, hydratedTagVm.uiState.value.sickDetails)
            assertFalse(hydratedTagVm.uiState.value.hasUserEditedWellness)
        }

    @Tst("TST-HRV-060.1")
    @Test
    fun testSleepCoordinator_propagatesCancellationExceptionOnLastSleepReadAndPersist_TST_HRV_060_1() =
        runTest(testDispatcher) {
            val mockStore = mockk<TuningPreferencesDataStore>(relaxed = true)
            every { mockStore.lastSleepTimesFlow } returns kotlinx.coroutines.flow.flow {
                throw kotlinx.coroutines.CancellationException("read cancelled")
            }
            coEvery { mockStore.saveLastSleepTimes(any(), any()) } throws
                kotlinx.coroutines.CancellationException("save cancelled")

            val uiState = kotlinx.coroutines.flow.MutableStateFlow(
                MorningHrvUiState(
                    enableSleepDurationAndQuality = true,
                    sleepInputMode = SleepInputMode.BEDTIME_AND_WAKE
                )
            )
            val coordinator = MorningHrvSleepCoordinator(
                uiState = uiState,
                tuningDataStore = mockStore,
                localTimeProvider = { LocalTime.of(7, 0) }
            )

            // 1. persistLastSleepTimesIfApplicable must rethrow CancellationException
            var caughtPersistCancel = false
            try {
                coordinator.persistLastSleepTimesIfApplicable(uiState.value)
            } catch (_: kotlinx.coroutines.CancellationException) {
                caughtPersistCancel = true
            }
            assertTrue("persistLastSleepTimesIfApplicable must propagate CancellationException", caughtPersistCancel)

            // 2. launchInitialLoads lastSleepTimesFlow cancellation must propagate without applying fallback defaults
            mockkObject(HealthConnectManager)
            coEvery { HealthConnectManager.getLastNightSleepSession(any(), any()) } returns null
            val childScope = CoroutineScope(testDispatcher + SupervisorJob())
            try {
                coordinator.launchInitialLoads(childScope, application, testDispatcher, testDispatcher)
                advanceUntilIdle()
                // Sleep bedtime/wake remain at untouched initial values since cancelled flow did not swallow & proceed
                assertEquals(
                    com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults.DEFAULT_LAST_SLEEP_BEDTIME_MIN,
                    uiState.value.sleepBedtimeMinutes
                )
            } finally {
                childScope.cancel()
            }
        }

    @Tst("TST-HRV-041")
    @Test
    fun testTodayOvernightWearableRow_excludedFromHydrationAndPreservesExternalSleepPrefillEchoGuard_tstHrv041_tstSet153_6() =
        runTest(testDispatcher) {
            // Re-wire repository with persistence observer to verify skipHealthConnectSleepExport
            val persistedCalls = mutableListOf<Pair<HrvReadinessEntry, Boolean>>()
            val dbManager = HrvReadinessDatabaseManager.getInstance(application)
            hrvRepository = HrvReadinessRepository(
                databaseManager = dbManager,
                ioDispatcher = testDispatcher,
                onEntryPersisted = { entry, skipSleep -> persistedCalls.add(entry to skipSleep) }
            )
            HrvReadinessRepository.resetForTesting(hrvRepository)

            // Seed today's imported OVERNIGHT_WEARABLE Sleep-only row (rmssdMs == null, restingHrBpm == null)
            val overnightId = hrvRepository.insertEntry(
                HrvReadinessEntry(
                    timestampMs = 1_764_570_000_000L,
                    dateIso = fixedDate.toString(),
                    timezoneId = "Europe/Berlin",
                    restingHrBpm = null,
                    rmssdMs = null,
                    lnRmssd = null,
                    posture = HrvPosture.OVERNIGHT_WEARABLE,
                    isPrimaryForDay = true,
                    notes = "HealthConnect:fi.polar.polarflow",
                    sleepDurationMin = 440,
                    sleepBedtimeMin = 23 * 60 + 10,
                    sleepWakeMin = 6 * 60 + 30
                )
            )
            persistedCalls.clear()

            mockkObject(HealthConnectManager)
            coEvery { HealthConnectManager.getLastNightSleepSession(any(), any()) } returns HealthConnectSleepSession(
                durationMinutes = 440,
                bedtimeMin = 23 * 60 + 10,
                wakeTimeMin = 6 * 60 + 30,
                sourcePackageName = "fi.polar.polarflow"
            )

            val vm = createViewModel(LocalTime.of(7, 15))
            advanceUntilIdle()
            vm.setWellnessTogglesForTesting(
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                sleepInputMode = SleepInputMode.BEDTIME_AND_WAKE
            )
            advanceUntilIdle()

            // OVERNIGHT_WEARABLE must NOT bind as standalone waking wellness or clear external HC prefill flag
            assertNull("OVERNIGHT_WEARABLE must not bind savedWellnessEntryId", vm.uiState.value.savedWellnessEntryId)
            assertFalse("OVERNIGHT_WEARABLE must not mark isWellnessSaved=true", vm.uiState.value.isWellnessSaved)
            assertTrue(
                "External HC sleep prefill flag must stay true despite today's OVERNIGHT_WEARABLE row",
                vm.uiState.value.isSleepPrefilledFromExternalHealthConnect
            )

            // Saving waking wellness without editing prefilled sleep must create a separate waking row & skip HC sleep export
            vm.setMorningEnergy(5)
            val savedWakingId = vm.saveStandaloneWellness()
            advanceUntilIdle()

            assertTrue(savedWakingId > 0L)
            assertTrue("Must insert separate waking row rather than overwriting OVERNIGHT_WEARABLE", savedWakingId != overnightId)
            val allToday = hrvRepository.getEntriesForDateIso(fixedDate.toString())
            assertEquals(2, allToday.size)
            val overnightAfter = hrvRepository.getEntryById(overnightId)!!
            assertEquals(HrvPosture.OVERNIGHT_WEARABLE, overnightAfter.posture)
            assertNull(overnightAfter.morningEnergy1To5)
            assertEquals(1, persistedCalls.size)
            assertEquals(HrvPosture.SUPINE, persistedCalls[0].first.posture)
            assertTrue("Unedited external HC sleep prefill must skip SleepSessionRecord export", persistedCalls[0].second)
            vm.onCleared()
        }
}
