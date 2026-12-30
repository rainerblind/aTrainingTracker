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

package com.atrainingtracker.trainingtracker.database.hrv

import com.atrainingtracker.trainingtracker.repositories.HrvReadinessRepository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.testing.Tst
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/**
 * TST-PER-038.6: Integration unit tests for [HrvReadinessRepository] verifying bounded window queries.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class HrvReadinessRepositoryTest {

    private lateinit var context: Context
    private lateinit var dbManager: HrvReadinessDatabaseManager
    private lateinit var repository: HrvReadinessRepository
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(HrvReadinessDbHelper.DB_NAME)
        HrvReadinessDatabaseManager.resetForTesting(null)
        HrvReadinessRepository.resetForTesting(null)

        dbManager = HrvReadinessDatabaseManager.getInstance(context)
        repository = HrvReadinessRepository(dbManager, testDispatcher)
    }

    @After
    fun tearDown() {
        dbManager.clearDatabase()
        HrvReadinessDatabaseManager.resetForTesting(null)
        HrvReadinessRepository.resetForTesting(null)
    }

    @Test
    fun calculateReadiness_queriesOnlyBounded60DayWindow_TST_PER_038_6() = runTest(testDispatcher) {
        val targetDate = LocalDate.parse("2026-11-10")
        val dMinus59 = targetDate.minusDays(59).toString() // "2026-09-12"
        val dMinus60 = targetDate.minusDays(60).toString() // "2026-09-11" (outside window)

        // Reading at target date
        repository.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1731222000000L,
                dateIso = targetDate.toString(),
                timezoneId = "UTC",
                restingHrBpm = 52,
                rmssdMs = 60.0,
                lnRmssd = 4.094,
                hrvScore100 = 81.88,
                durationSec = 60,
                posture = HrvPosture.SUPINE
            )
        )

        // Reading at D-59 (inside window boundary)
        repository.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1726124400000L,
                dateIso = dMinus59,
                timezoneId = "UTC",
                restingHrBpm = 50,
                rmssdMs = 62.0,
                lnRmssd = 4.127,
                hrvScore100 = 82.54,
                durationSec = 60,
                posture = HrvPosture.SUPINE
            )
        )

        // Reading at D-60 (outside window)
        repository.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1726038000000L,
                dateIso = dMinus60,
                timezoneId = "UTC",
                restingHrBpm = 51,
                rmssdMs = 61.0,
                lnRmssd = 4.111,
                hrvScore100 = 82.22,
                durationSec = 60,
                posture = HrvPosture.SUPINE
            )
        )

        val result = repository.calculateReadiness(targetDate.toString(), HrvPosture.SUPINE)

        assertNotNull(result)
        assertEquals("Target date must match", targetDate.toString(), result.targetDateIso)
        assertEquals("Posture must match", HrvPosture.SUPINE, result.posture)
        assertEquals("Only readings within [D-59, D] must be counted in 60d window", 2, result.n60d)
        assertEquals(2, result.calibrationDaysCount)
    }

    @Test
    fun repositoryCalculateReadiness_isolatesOpticalFromEcgCohort_TST_HRV_049() = runTest(testDispatcher) {
        // REQ-HRV-049.4 / TST-HRV-049.4: Repository bounded window query filters by sensorModality
        val targetDate = LocalDate.parse("2026-11-20")
        repository.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1732080000000L,
                dateIso = targetDate.toString(),
                timezoneId = "UTC",
                restingHrBpm = 49,
                rmssdMs = 68.0,
                lnRmssd = 4.22,
                hrvScore100 = 84.4,
                durationSec = 60,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                sensorModality = HrvSensorModality.ECG
            )
        )
        repository.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1732080100000L,
                dateIso = targetDate.toString(),
                timezoneId = "UTC",
                restingHrBpm = 53,
                rmssdMs = 45.0,
                lnRmssd = 3.81,
                hrvScore100 = 76.2,
                durationSec = 60,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                sensorModality = HrvSensorModality.OPTICAL_PPI
            )
        )

        val ecgRes = repository.calculateReadiness(targetDate.toString(), HrvPosture.SUPINE, HrvSensorModality.ECG)
        val optRes = repository.calculateReadiness(targetDate.toString(), HrvPosture.SUPINE, HrvSensorModality.OPTICAL_PPI)
        assertEquals(1, ecgRes.n60d)
        assertEquals(HrvSensorModality.ECG, ecgRes.todayEntry?.sensorModality)
        assertEquals(1, optRes.n60d)
        assertEquals(HrvSensorModality.OPTICAL_PPI, optRes.todayEntry?.sensorModality)
    }

    @Test
    fun readinessMutationEvents_emitsOnInsertUpdateDeleteAndSetPrimary_TST_UI_525_8() = runTest(testDispatcher) {
        var eventCount = 0
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            repository.readinessMutationEvents.collect { eventCount++ }
        }

        val entry = HrvReadinessEntry(
            timestampMs = 1732080000000L,
            dateIso = "2026-11-28",
            timezoneId = "Europe/Berlin",
            restingHrBpm = null,
            rmssdMs = null,
            lnRmssd = null,
            hrvScore100 = null,
            durationSec = null,
            posture = HrvPosture.SUPINE,
            sleepDurationMin = 450,
            sleepQuality1To5 = 4
        )

        val insertedId = repository.insertEntry(entry)
        assertTrue(insertedId > 0L)
        assertEquals("Insert must emit readinessMutationEvents", 1, eventCount)

        val updated = repository.updateEntry(entry.copy(id = insertedId, morningEnergy1To5 = 5))
        assertTrue(updated)
        assertEquals("Update must emit readinessMutationEvents", 2, eventCount)

        val pinned = repository.setPrimaryReading(insertedId, true)
        assertTrue(pinned)
        assertEquals("setPrimaryReading must emit readinessMutationEvents", 3, eventCount)

        val deletedMissing = repository.deleteEntry(999_999L)
        assertFalse(deletedMissing)
        assertEquals("No-op delete must not emit readinessMutationEvents", 3, eventCount)

        val deleted = repository.deleteEntry(insertedId)
        assertTrue(deleted)
        assertEquals("Delete must emit readinessMutationEvents", 4, eventCount)

        collectJob.cancel()
    }

    @Test
    fun readinessMutationEvents_sharedAcrossSeparateRepositoryInstances_TST_PER_041() = runTest(testDispatcher) {
        val observerRepository = HrvReadinessRepository(dbManager, testDispatcher)
        val mutatorRepository = HrvReadinessRepository(dbManager, testDispatcher)
        var eventCount = 0
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            observerRepository.readinessMutationEvents.collect { eventCount++ }
        }

        val entry = HrvReadinessEntry(
            timestampMs = 1732800000000L,
            dateIso = "2026-11-29",
            timezoneId = "Europe/Berlin",
            restingHrBpm = 50,
            rmssdMs = 64.0,
            lnRmssd = 4.16,
            hrvScore100 = 83.2,
            durationSec = 60,
            posture = HrvPosture.SUPINE,
            isPrimaryForDay = true
        )

        val insertedId = mutatorRepository.insertEntry(entry)
        assertTrue(insertedId > 0L)
        assertEquals("Insert on separate repository instance must notify observer", 1, eventCount)

        assertTrue(mutatorRepository.updateEntry(entry.copy(id = insertedId, rmssdMs = 66.0)))
        assertEquals("Update on separate repository instance must notify observer", 2, eventCount)

        assertTrue(mutatorRepository.deleteEntry(insertedId))
        assertEquals("Delete on separate repository instance must notify observer", 3, eventCount)

        collectJob.cancel()
    }

    @Test
    fun hasEcgMorningHrvHistory_delegatesOffMainThread_TST_HRV_049() = runTest(testDispatcher) {
        // REQ-HRV-049.2 / TST-HRV-049.2 (ATT-10472): Repository off-Main-thread ECG history check
        assertFalse("Empty repository has no ECG history", repository.hasEcgMorningHrvHistory())

        repository.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1732900000000L,
                dateIso = "2026-12-01",
                timezoneId = "UTC",
                restingHrBpm = 54,
                rmssdMs = 55.0,
                lnRmssd = kotlin.math.ln(55.0),
                hrvScore100 = 80.1,
                durationSec = 60,
                posture = HrvPosture.SEATED,
                isPrimaryForDay = true,
                sensorModality = HrvSensorModality.OPTICAL_PPI
            )
        )
        assertFalse("Optical-only entry must not count as ECG history", repository.hasEcgMorningHrvHistory())

        val ecgId = repository.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1732986400000L,
                dateIso = "2026-12-02",
                timezoneId = "UTC",
                restingHrBpm = 50,
                rmssdMs = 66.0,
                lnRmssd = kotlin.math.ln(66.0),
                hrvScore100 = 83.8,
                durationSec = 60,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                sensorModality = HrvSensorModality.ECG
            )
        )
        assertTrue("Inserted ECG morning HRV entry must return true", repository.hasEcgMorningHrvHistory())

        assertTrue(repository.deleteEntry(ecgId))
        assertFalse("Deleting ECG entry must return false", repository.hasEcgMorningHrvHistory())
    }

    @Tst("TST-SET-153.4")
    @Test
    fun insertAndUpdateEntry_invokeOnEntryPersistedWithAssignedRowIdAndSleepExportFlag_tstSet153_4() = runTest(testDispatcher) {
        val persistedEvents = mutableListOf<Pair<HrvReadinessEntry, Boolean>>()
        val hookedRepo = HrvReadinessRepository(
            databaseManager = dbManager,
            ioDispatcher = testDispatcher,
            onEntryPersisted = { entry, skipSleep -> persistedEvents.add(entry to skipSleep) }
        )

        val unsaved = HrvReadinessEntry(
            timestampMs = 1766385000000L,
            dateIso = "2026-12-22",
            timezoneId = "Europe/Berlin",
            restingHrBpm = 50,
            rmssdMs = 64.0,
            lnRmssd = kotlin.math.ln(64.0),
            hrvScore100 = 83.2,
            durationSec = 60,
            posture = HrvPosture.SUPINE,
            sleepDurationMin = 450
        )

        val rowId = hookedRepo.insertEntry(unsaved, skipHealthConnectSleepExport = true)
        assertTrue(rowId > 0L)
        assertEquals(1, persistedEvents.size)
        assertEquals("insertEntry MUST pass entry.copy(id = rowId) to onEntryPersisted", rowId, persistedEvents[0].first.id)
        assertTrue(persistedEvents[0].second)

        val edited = persistedEvents[0].first.copy(restingHrBpm = 48, sleepDurationMin = 480)
        assertTrue(hookedRepo.updateEntry(edited))
        assertEquals(2, persistedEvents.size)
        assertEquals(rowId, persistedEvents[1].first.id)
        assertEquals(48, persistedEvents[1].first.restingHrBpm)
        assertFalse(persistedEvents[1].second)
    }
}
