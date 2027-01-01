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
import com.atrainingtracker.trainingtracker.database.hrv.HrvContextTagCodec
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDatabaseManager
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDbHelper
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.repositories.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.database.hrv.StructuredHrvTagDetails
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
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
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime

/**
 * Robolectric + real SQLite ViewModel tests verifying structured `Injured` & `Sick` context tag
 * defaults, multi-select/note persistence, multi-day carry-over, existing-entry loading, and
 * zero DB schema migration (`REQ-HRV-054`, `TST-HRV-054.5`, `ATT-9978`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MorningHrvStructuredTagsViewModelTest {

    private lateinit var application: Application
    private lateinit var dbManager: HrvReadinessDatabaseManager
    private lateinit var banalRepo: BANALServiceRepository

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext<Context>().applicationContext as Application
        HrvReadinessRepository.resetForTesting(null)
        HrvReadinessDatabaseManager.resetForTesting(null)
        val mockTuningStore = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockTuningStore.tuningConfigFlow } returns MutableSharedFlow<TuningConfig>()
        every { mockTuningStore.lastSleepTimesFlow } returns MutableSharedFlow<Pair<Int, Int>>()
        TuningPreferencesDataStore.setInstanceForTesting(mockTuningStore)
        dbManager = HrvReadinessDatabaseManager.getInstance(application)
        dbManager.clearDatabase()

        banalRepo = mockk(relaxed = true)
        every { banalRepo.activeSensors } returns MutableStateFlow(emptySet())
        every { banalRepo.allFilteredSensorData } returns MutableStateFlow(emptyList())
    }

    @After
    fun tearDown() {
        TuningPreferencesDataStore.setInstanceForTesting(null)
        dbManager.clearDatabase()
        HrvReadinessRepository.resetForTesting(null)
        HrvReadinessDatabaseManager.resetForTesting(null)
    }

    @Test
    @Tst("TST-HRV-054.5")
    fun testStructuredInjuredAndSick_defaultMildMultiSelectNotePersistenceAndReload_TST_HRV_054_5() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repository = HrvReadinessRepository(dbManager, ioDispatcher = dispatcher)
        val today = LocalDate.of(2026, 12, 3)
        val vm = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepo,
            hrvReadinessRepository = repository,
            dispatcher = dispatcher,
            ioDispatcher = dispatcher,
            localTimeProvider = { LocalTime.of(7, 0) },
            localDateProvider = { today }
        )
        advanceUntilIdle()
        vm.setWellnessTogglesForTesting(enableMorningSleepAndWellness = true, enableContextTags = true)

        // Criterion 1: 1 tap on Injured defaults to Mild severity
        vm.toggleContextTag(HrvContextTagCodec.TAG_INJURED)
        assertTrue(HrvContextTagCodec.TAG_INJURED in vm.uiState.value.selectedContextTags)
        assertEquals(
            StructuredHrvTagDetails(severity = HrvContextTagCodec.SEVERITY_MILD),
            vm.uiState.value.effectiveInjuredDetails
        )

        // Criterion 2: Set Moderate, Knee + Other, note with comma & punctuation
        val editedInjured = StructuredHrvTagDetails(
            severity = HrvContextTagCodec.SEVERITY_MODERATE,
            detailKeys = setOf(HrvContextTagCodec.REGION_KNEE, HrvContextTagCodec.DETAIL_OTHER),
            note = "left outer knee, stairs"
        )
        vm.updateStructuredTagDetails(HrvContextTagCodec.TAG_INJURED, editedInjured)

        vm.toggleContextTag(HrvContextTagCodec.TAG_SICK)
        val editedSick = StructuredHrvTagDetails(
            severity = HrvContextTagCodec.SEVERITY_SEVERE,
            detailKeys = setOf(HrvContextTagCodec.SYMPTOM_FEVER, HrvContextTagCodec.SYMPTOM_SORE_THROAT),
            note = "38.5°C; chills"
        )
        vm.updateStructuredTagDetails(HrvContextTagCodec.TAG_SICK, editedSick)

        val rowId = vm.saveStandaloneWellness()
        advanceUntilIdle()
        assertTrue(rowId > 0L)
        assertEquals(4, HrvReadinessDbHelper.DB_VERSION)

        val reloaded = repository.getEntryById(rowId)
        assertNotNull(reloaded)
        assertEquals(editedInjured, reloaded!!.injuredTagDetails)
        assertEquals(editedSick, reloaded.sickTagDetails)

        // Deselecting Sick removes it from state and persistence
        vm.toggleContextTag(HrvContextTagCodec.TAG_SICK)
        assertFalse(HrvContextTagCodec.TAG_SICK in vm.uiState.value.selectedContextTags)
        assertNull(vm.uiState.value.effectiveSickDetails)

        val updatedRowId = vm.saveStandaloneWellness()
        advanceUntilIdle()
        assertEquals(rowId, updatedRowId)
        val afterDeselect = repository.getEntryById(rowId)
        assertEquals(editedInjured, afterDeselect!!.injuredTagDetails)
        assertNull(afterDeselect.sickTagDetails)
    }

    @Test
    @Tst("TST-HRV-054.5")
    fun testMultiDayCarryOver_prefillsYesterdayInjuredDetailsAndAllowsOneTapAdjustment_TST_HRV_054_5() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repository = HrvReadinessRepository(dbManager, ioDispatcher = dispatcher)
        val yesterday = LocalDate.of(2026, 12, 2)
        val today = LocalDate.of(2026, 12, 3)

        val yesterdayDetails = StructuredHrvTagDetails(
            severity = HrvContextTagCodec.SEVERITY_MODERATE,
            detailKeys = setOf(HrvContextTagCodec.REGION_CALF),
            note = "right soleus"
        )
        repository.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1_764_650_000_000L,
                dateIso = yesterday.toString(),
                timezoneId = "Europe/Berlin",
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                contextTags = HrvContextTagCodec.encode(
                    selectedTags = setOf(HrvContextTagCodec.TAG_INJURED),
                    injuredDetails = yesterdayDetails
                )
            )
        )

        val vm = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepo,
            hrvReadinessRepository = repository,
            dispatcher = dispatcher,
            ioDispatcher = dispatcher,
            localTimeProvider = { LocalTime.of(7, 15) },
            localDateProvider = { today }
        )
        advanceUntilIdle()
        vm.setWellnessTogglesForTesting(enableMorningSleepAndWellness = true, enableContextTags = true)

        // Criterion 3: Tapping Injured carries over Moderate + Calf + "right soleus"
        vm.toggleContextTag(HrvContextTagCodec.TAG_INJURED)
        advanceUntilIdle()
        assertEquals(yesterdayDetails, vm.uiState.value.effectiveInjuredDetails)

        // Tapping Sick (not present yesterday) starts fresh at Mild
        vm.toggleContextTag(HrvContextTagCodec.TAG_SICK)
        assertEquals(
            StructuredHrvTagDetails(severity = HrvContextTagCodec.SEVERITY_MILD),
            vm.uiState.value.effectiveSickDetails
        )

        // Adjusting carried-over severity in 1 tap works cleanly
        val improvedToday = yesterdayDetails.copy(severity = HrvContextTagCodec.SEVERITY_MILD)
        vm.updateStructuredTagDetails(HrvContextTagCodec.TAG_INJURED, improvedToday)
        assertEquals(improvedToday, vm.uiState.value.effectiveInjuredDetails)
    }

    @Test
    @Tst("TST-HRV-054.5")
    fun testMultiDayCarryOver_breaksOnHealthyPriorDayAndDoesNotOverrideExistingEntryLoad_TST_HRV_054_5() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repository = HrvReadinessRepository(dbManager, ioDispatcher = dispatcher)
        val twoDaysAgo = LocalDate.of(2026, 12, 1)
        val yesterday = LocalDate.of(2026, 12, 2)
        val today = LocalDate.of(2026, 12, 3)

        // Two days ago: Injured; Yesterday: healthy (null context tags)
        repository.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1_764_560_000_000L,
                dateIso = twoDaysAgo.toString(),
                timezoneId = "Europe/Berlin",
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                contextTags = HrvContextTagCodec.encode(
                    selectedTags = setOf(HrvContextTagCodec.TAG_INJURED),
                    injuredDetails = StructuredHrvTagDetails(
                        severity = HrvContextTagCodec.SEVERITY_SEVERE,
                        detailKeys = setOf(HrvContextTagCodec.REGION_ACHILLES),
                        note = "old flare-up"
                    )
                )
            )
        )
        repository.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1_764_650_000_000L,
                dateIso = yesterday.toString(),
                timezoneId = "Europe/Berlin",
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                contextTags = null
            )
        )

        val vm = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepo,
            hrvReadinessRepository = repository,
            dispatcher = dispatcher,
            ioDispatcher = dispatcher,
            localTimeProvider = { LocalTime.of(7, 15) },
            localDateProvider = { today }
        )
        advanceUntilIdle()
        vm.setWellnessTogglesForTesting(enableMorningSleepAndWellness = true, enableContextTags = true)

        // Healthy yesterday breaks carry-over -> fresh Mild default
        vm.toggleContextTag(HrvContextTagCodec.TAG_INJURED)
        assertEquals(
            StructuredHrvTagDetails(severity = HrvContextTagCodec.SEVERITY_MILD),
            vm.uiState.value.effectiveInjuredDetails
        )

        // Passive OVERNIGHT_WEARABLE entry on yesterday must NOT break waking Injured carry-over
        val overnightCarried = MorningHrvContextTagCoordinator.resolvePriorCarryOver(
            entries = listOf(
                HrvReadinessEntry(
                    id = 10L,
                    timestampMs = 1_764_560_000_000L,
                    dateIso = twoDaysAgo.toString(),
                    timezoneId = "Europe/Berlin",
                    posture = HrvPosture.SUPINE,
                    contextTags = HrvContextTagCodec.encode(
                        selectedTags = setOf(HrvContextTagCodec.TAG_INJURED),
                        injuredDetails = StructuredHrvTagDetails(
                            severity = HrvContextTagCodec.SEVERITY_SEVERE,
                            detailKeys = setOf(HrvContextTagCodec.REGION_ACHILLES)
                        )
                    )
                ),
                HrvReadinessEntry(
                    id = 11L,
                    timestampMs = 1_764_650_000_000L,
                    dateIso = yesterday.toString(),
                    timezoneId = "Europe/Berlin",
                    posture = HrvPosture.OVERNIGHT_WEARABLE,
                    restingHrBpm = 50,
                    sleepDurationMin = 450,
                    contextTags = null
                )
            ),
            todayDateIso = today.toString()
        )
        assertEquals(
            HrvContextTagCodec.SEVERITY_SEVERE,
            overnightCarried.injured?.severity
        )

        // Loading an existing entry hydrates its persisted structured tags directly
        val existingDetails = StructuredHrvTagDetails(
            severity = HrvContextTagCodec.SEVERITY_MODERATE,
            detailKeys = setOf(HrvContextTagCodec.SYMPTOM_HEADACHE, HrvContextTagCodec.SYMPTOM_FATIGUE),
            note = "afternoon onset"
        )
        val existingEntry = HrvReadinessEntry(
            id = 42L,
            timestampMs = 1_764_730_000_000L,
            dateIso = today.toString(),
            timezoneId = "Europe/Berlin",
            posture = HrvPosture.SUPINE,
            contextTags = HrvContextTagCodec.encode(
                selectedTags = setOf(HrvContextTagCodec.TAG_SICK, HrvContextTagCodec.TAG_TRAVEL),
                sickDetails = existingDetails
            )
        )
        vm.loadExistingEntryContextTags(existingEntry)
        assertEquals(setOf(HrvContextTagCodec.TAG_SICK, HrvContextTagCodec.TAG_TRAVEL), vm.uiState.value.selectedContextTags)
        assertEquals(existingDetails, vm.uiState.value.effectiveSickDetails)
        assertNull(vm.uiState.value.effectiveInjuredDetails)
    }

    @Test
    @Tst("TST-HRV-054.5")
    fun testMultiDayCarryOver_togglingBeforePreloadCompletesAppliesLateCarryOverCleanly_TST_HRV_054_5() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repository = HrvReadinessRepository(dbManager, ioDispatcher = dispatcher)
        val yesterday = LocalDate.of(2026, 12, 2)
        val today = LocalDate.of(2026, 12, 3)

        val yesterdaySick = StructuredHrvTagDetails(
            severity = HrvContextTagCodec.SEVERITY_MODERATE,
            detailKeys = setOf(HrvContextTagCodec.SYMPTOM_COLD_RESPIRATORY, HrvContextTagCodec.SYMPTOM_FATIGUE),
            note = "stuffy nose"
        )
        repository.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1_764_650_000_000L,
                dateIso = yesterday.toString(),
                timezoneId = "Europe/Berlin",
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                contextTags = HrvContextTagCodec.encode(
                    selectedTags = setOf(HrvContextTagCodec.TAG_SICK),
                    sickDetails = yesterdaySick
                )
            )
        )

        val vm = MorningHrvCheckViewModel(
            application = application,
            banalServiceRepository = banalRepo,
            hrvReadinessRepository = repository,
            dispatcher = dispatcher,
            ioDispatcher = dispatcher,
            localTimeProvider = { LocalTime.of(7, 15) },
            localDateProvider = { today }
        )
        // Toggle Sick immediately BEFORE preload completes
        vm.toggleContextTag(HrvContextTagCodec.TAG_SICK)
        assertEquals(
            StructuredHrvTagDetails(severity = HrvContextTagCodec.SEVERITY_MILD),
            vm.uiState.value.effectiveSickDetails
        )

        // Once preload finishes, carried-over details hydrate automatically
        advanceUntilIdle()
        assertEquals(yesterdaySick, vm.uiState.value.effectiveSickDetails)
    }

    @Test
    @Tst("TST-HRV-060.1")
    fun testCarryOverLookupTransientErrorAndCancellation_doNotLatchEmptyOrWedgeAndAllowRetry_TST_HRV_060_1() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val yesterday = LocalDate.of(2026, 12, 2)
        val today = LocalDate.of(2026, 12, 3)
        val expectedInjured = StructuredHrvTagDetails(
            severity = HrvContextTagCodec.SEVERITY_MODERATE,
            detailKeys = setOf(HrvContextTagCodec.REGION_KNEE),
            note = "runner knee"
        )
        val yesterdayEntry = HrvReadinessEntry(
            id = 77L,
            timestampMs = 1_764_650_000_000L,
            dateIso = yesterday.toString(),
            timezoneId = "Europe/Berlin",
            posture = HrvPosture.SUPINE,
            isPrimaryForDay = true,
            contextTags = HrvContextTagCodec.encode(
                selectedTags = setOf(HrvContextTagCodec.TAG_INJURED),
                injuredDetails = expectedInjured
            )
        )

        val mockRepo = io.mockk.mockk<HrvReadinessRepository>(relaxed = true)
        var attempts = 0
        io.mockk.coEvery { mockRepo.getAllEntries() } coAnswers {
            attempts++
            when (attempts) {
                1 -> throw IllegalStateException("transient sqlite busy")
                2 -> throw kotlinx.coroutines.CancellationException("cancelled retry")
                else -> listOf(yesterdayEntry)
            }
        }

        val uiState = kotlinx.coroutines.flow.MutableStateFlow(MorningHrvUiState())
        val coordinator = MorningHrvContextTagCoordinator(
            uiState = uiState,
            hrvReadinessRepository = mockRepo,
            localDateProvider = { today }
        )

        // Attempt 1: transient exception -> must clear loading flag and NOT latch loaded=true
        coordinator.launchPriorEntryPreload(this, dispatcher)
        advanceUntilIdle()
        assertEquals(1, attempts)

        // Attempt 2: toggle triggers retry which throws CancellationException -> must clear loading flag in finally
        coordinator.toggleContextTag(HrvContextTagCodec.TAG_INJURED, this, dispatcher)
        advanceUntilIdle()
        assertEquals(2, attempts)
        assertEquals(
            StructuredHrvTagDetails(severity = HrvContextTagCodec.SEVERITY_MILD),
            uiState.value.effectiveInjuredDetails
        )

        // Attempt 3: toggling off and back on retries cleanly and hydrates yesterday's Injured details!
        coordinator.toggleContextTag(HrvContextTagCodec.TAG_INJURED, this, dispatcher)
        coordinator.toggleContextTag(HrvContextTagCodec.TAG_INJURED, this, dispatcher)
        advanceUntilIdle()
        assertEquals(3, attempts)
        assertEquals(expectedInjured, uiState.value.effectiveInjuredDetails)
    }
}
