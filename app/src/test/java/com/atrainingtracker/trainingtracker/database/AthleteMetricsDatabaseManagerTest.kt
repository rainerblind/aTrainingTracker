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

package com.atrainingtracker.trainingtracker.database

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Behavioral, error-path, and concurrency-contention tests for [AthleteMetricsDatabaseManager]
 * covering CRUD, historical `effectiveAt` queries, zone snapshots, transactional seeding,
 * bounds validation, and synchronized `resetForTesting()` handle closure (`REQ-UI-391.2`, `REQ-SET-082.1`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AthleteMetricsDatabaseManagerTest {

    private lateinit var context: Context
    private lateinit var manager: AthleteMetricsDatabaseManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setAppContextForTesting(context)
        TrainingApplication.setSharedPreferencesForTesting(
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        )
        AthleteMetricsDatabaseManager.resetForTesting(null)
        context.deleteDatabase(AthleteMetricsDbHelper.DB_NAME)
        manager = AthleteMetricsDatabaseManager.getInstance(context)
    }

    @After
    fun tearDown() {
        AthleteMetricsDatabaseManager.resetForTesting(null)
        context.deleteDatabase(AthleteMetricsDbHelper.DB_NAME)
        TrainingApplication.setAppContextForTesting(null)
        TrainingApplication.setSharedPreferencesForTesting(null)
    }

    @Test
    @Tst("TST-DAT-055.5")
    fun metricCrud_and_effectiveAtLookup_respectsTimestampOrderAndFallback() {
        assertNull(manager.getLatestEntry(AthleteMetricType.FTP_WATTS))
        assertNull(manager.getEntryEffectiveAt(AthleteMetricType.FTP_WATTS, 5_000L))

        val id1 = manager.insertEntry(1_000L, AthleteMetricType.FTP_WATTS, 240.0)
        val id2 = manager.insertEntry(3_000L, AthleteMetricType.FTP_WATTS, 260.0)
        manager.insertEntry(2_000L, AthleteMetricType.WEIGHT_KG, 71.5)

        assertTrue(id1 > 0 && id2 > 0)
        assertEquals(260.0, manager.getLatestEntry(AthleteMetricType.FTP_WATTS)!!.value, 0.001)
        assertEquals(240.0, manager.getEntryEffectiveAt(AthleteMetricType.FTP_WATTS, 2_500L)!!.value, 0.001)
        assertEquals(260.0, manager.getEntryEffectiveAt(AthleteMetricType.FTP_WATTS, 3_000L)!!.value, 0.001)
        // Timestamp predating all rows falls back to latest entry per contract
        assertEquals(260.0, manager.getEntryEffectiveAt(AthleteMetricType.FTP_WATTS, 500L)!!.value, 0.001)
        assertEquals(260.0, manager.getEntryEffectiveAt(AthleteMetricType.FTP_WATTS, 0L)!!.value, 0.001)

        assertEquals(2, manager.getEntriesByType(AthleteMetricType.FTP_WATTS).size)
        assertEquals(3, manager.getAllEntries().size)

        assertEquals(1, manager.updateEntry(id1, AthleteMetricType.FTP_WATTS, 1_000L, 250.0))
        assertEquals(250.0, manager.getEntryEffectiveAt(AthleteMetricType.FTP_WATTS, 2_500L)!!.value, 0.001)

        assertEquals(1, manager.deleteEntry(id2))
        assertEquals(1, manager.getEntriesByType(AthleteMetricType.FTP_WATTS).size)
    }

    @Test
    @Tst("TST-DAT-055.5")
    fun insertAndUpdate_rejectOutOfRangeAndNonFiniteValues() {
        val invalidCases = listOf(
            Triple(AthleteMetricType.WEIGHT_KG, 0.0, "zero weight"),
            Triple(AthleteMetricType.WEIGHT_KG, Double.NaN, "NaN weight"),
            Triple(AthleteMetricType.FTP_WATTS, -5.0, "negative FTP"),
            Triple(AthleteMetricType.CP_WATTS, 2000.0, "above-max CP")
        )
        for ((type, invalidVal, label) in invalidCases) {
            try {
                manager.insertEntry(1_000L, type, invalidVal)
                fail("Expected IllegalArgumentException for $label")
            } catch (_: IllegalArgumentException) {
            }
        }

        val validId = manager.insertEntry(1_000L, AthleteMetricType.FTP_WATTS, 250.0)
        try {
            manager.updateEntry(validId, AthleteMetricType.FTP_WATTS, 1_000L, Double.POSITIVE_INFINITY)
            fail("Expected IllegalArgumentException on update with Infinity")
        } catch (_: IllegalArgumentException) {
        }
        assertEquals(250.0, manager.getLatestEntry(AthleteMetricType.FTP_WATTS)!!.value, 0.001)
    }

    @Test
    @Tst("TST-DAT-055.5")
    fun zoneSnapshots_crudEffectiveAtAndTransactionalSeeding_skipInvalidAndExisting() {
        val hrBounds = listOf(120, 140, 160, 175)
        val id1 = manager.insertZoneSnapshot(1_000L, SettingsDataStore.ZoneType.HR_RUN, hrBounds)
        assertTrue(id1 > 0)
        assertEquals(hrBounds, manager.getLatestZoneSnapshot(SettingsDataStore.ZoneType.HR_RUN)?.boundaries)

        // Effective lookup before first snapshot falls back to earliest recorded snapshot
        assertEquals(hrBounds, manager.getEffectiveZoneSnapshot(SettingsDataStore.ZoneType.HR_RUN, 500L)?.boundaries)

        val hrBoundsV2 = listOf(125, 145, 165, 180)
        manager.insertZoneSnapshot(3_000L, SettingsDataStore.ZoneType.HR_RUN, hrBoundsV2)
        assertEquals(hrBounds, manager.getEffectiveZoneSnapshot(SettingsDataStore.ZoneType.HR_RUN, 2_000L)?.boundaries)
        assertEquals(hrBoundsV2, manager.getEffectiveZoneSnapshot(SettingsDataStore.ZoneType.HR_RUN, 4_000L)?.boundaries)

        // Transactional seeding skips invalid boundaries, skips existing HR_RUN, and inserts missing PWR_BIKE
        val pwrBounds = listOf(140, 190, 230, 270, 310, 380)
        manager.seedZoneSnapshotsInTransaction(
            listOf(
                ZoneSnapshotEntry(timestampMs = 5_000L, zoneType = SettingsDataStore.ZoneType.HR_RUN, boundaries = listOf(100, 110, 120, 130)),
                ZoneSnapshotEntry(timestampMs = 5_000L, zoneType = SettingsDataStore.ZoneType.HR_BIKE, boundaries = listOf(140, 130, 150, 160)), // non-monotonic -> skipped
                ZoneSnapshotEntry(timestampMs = 5_000L, zoneType = SettingsDataStore.ZoneType.PWR_BIKE, boundaries = pwrBounds)
            )
        )
        assertEquals(2, manager.getZoneHistory(SettingsDataStore.ZoneType.HR_RUN).size)
        assertNull(manager.getLatestZoneSnapshot(SettingsDataStore.ZoneType.HR_BIKE))
        assertEquals(pwrBounds, manager.getLatestZoneSnapshot(SettingsDataStore.ZoneType.PWR_BIKE)?.boundaries)
        assertEquals(3, manager.getAllZoneSnapshots().size)
    }

    @Test
    @Tst("TST-DAT-055.5")
    fun concurrentWritesAndReads_underContention_preserveAllRowsAndResetClosesCleanly() {
        val threads = 4
        val insertsPerThread = 15
        val pool = Executors.newFixedThreadPool(threads)
        val startGate = CountDownLatch(1)
        try {
            val tasks = (0 until threads).map { workerIdx ->
                Callable {
                    assertTrue(startGate.await(5, TimeUnit.SECONDS))
                    for (i in 0 until insertsPerThread) {
                        val ts = (workerIdx * 100 + i + 1).toLong()
                        manager.insertEntry(ts, AthleteMetricType.FTP_WATTS, 200.0 + workerIdx * 10 + i)
                        manager.getLatestEntry(AthleteMetricType.FTP_WATTS)
                    }
                    threads
                }
            }
            val futures = tasks.map { pool.submit(it) }
            startGate.countDown()
            futures.forEach { it.get(15, TimeUnit.SECONDS) }

            assertEquals(threads * insertsPerThread, manager.getEntriesByType(AthleteMetricType.FTP_WATTS).size)

            AthleteMetricsDatabaseManager.resetForTesting(null)
            val reopened = AthleteMetricsDatabaseManager.getInstance(context)
            assertNotNull(reopened.getLatestEntry(AthleteMetricType.FTP_WATTS))
            assertEquals(threads * insertsPerThread, reopened.getEntriesByType(AthleteMetricType.FTP_WATTS).size)
        } finally {
            pool.shutdownNow()
        }
    }
}
