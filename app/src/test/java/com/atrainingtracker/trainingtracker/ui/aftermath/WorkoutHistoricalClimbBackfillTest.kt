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

package com.atrainingtracker.trainingtracker.ui.aftermath

import android.app.Application
import android.content.IntentFilter
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import android.provider.BaseColumns
import android.util.Log
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import androidx.core.content.ContextCompat
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import com.atrainingtracker.trainingtracker.climbs.LiveClimbsRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.database.ClimbsDatabaseManager
import com.atrainingtracker.trainingtracker.database.ElevationCacheDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.google.android.gms.maps.model.LatLng
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit test suite verifying historical workout climb backfill, idempotency,
 * and LiveClimbsRepository refresh (REQ-MAP-066.1, TST-MAP-068.1, ATT-6691).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkoutHistoricalClimbBackfillTest {

    private val testDispatcher = StandardTestDispatcher()
    private val unconfinedIoDispatcher = UnconfinedTestDispatcher()
    private val mockApplication = mockk<Application>(relaxed = true)
    private val mockSummariesDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
    private val mockSamplesDb = mockk<WorkoutSamplesDatabaseManager>(relaxed = true)
    private val mockClimbsDb = mockk<ClimbsDatabaseManager>(relaxed = true)
    private val mockElevationCache = mockk<ElevationCacheDatabaseManager>(relaxed = true)
    private val mockLiveClimbsRepo = mockk<LiveClimbsRepository>(relaxed = true)
    private val mockSqliteDb = mockk<SQLiteDatabase>(relaxed = true)
    private val mockSettingsStore = mockk<SettingsDataStore>(relaxed = true)
    private lateinit var repository: WorkoutRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread(): Boolean = true
        })

        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0

        mockkConstructor(IntentFilter::class)
        every { anyConstructed<IntentFilter>().addAction(any()) } returns Unit

        mockkStatic(LocalBroadcastManager::class)
        val mockLbm = mockk<LocalBroadcastManager>(relaxed = true)
        every { LocalBroadcastManager.getInstance(any()) } returns mockLbm

        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        every { mockApplication.applicationContext } returns mockApplication

        // Default to true during setUp so init's background launch doesn't race
        coEvery { mockSettingsStore.isClimbsWorkoutBackfillV1Completed() } returns true
        coEvery { mockSettingsStore.isClimbsWorkoutCleanupV2Completed() } returns true
        coEvery { mockSettingsStore.isClimbsWorkoutDeduplicationV3Completed() } returns true
        SettingsDataStore.setInstanceForTesting(mockSettingsStore)

        mockkStatic(WorkoutSummariesDatabaseManager::class)
        every { WorkoutSummariesDatabaseManager.getInstance(any()) } returns mockSummariesDb
        every { mockSummariesDb.database } returns mockSqliteDb
        every { mockSqliteDb.isOpen } returns true

        mockkStatic(WorkoutSamplesDatabaseManager::class)
        every { WorkoutSamplesDatabaseManager.getInstance(any()) } returns mockSamplesDb

        ClimbsDatabaseManager.resetForTesting(mockClimbsDb)
        ElevationCacheDatabaseManager.resetForTesting(mockElevationCache)
        every { mockElevationCache.getElevation(any(), any(), any()) } returns null
        LiveClimbsRepository.resetForTesting(mockLiveClimbsRepo)

        // Inject unconfinedIoDispatcher so init's triggerHistoricalClimbBackfillIfPending() completes
        // synchronously during setUp() while all 3 flags are true instead of racing on Dispatchers.IO.
        repository = spyk(
            WorkoutRepository(
                context = mockApplication,
                ioDispatcher = unconfinedIoDispatcher,
                defaultDispatcher = unconfinedIoDispatcher
            )
        )
    }

    @After
    fun tearDown() {
        repository.cancel()
        ArchTaskExecutor.getInstance().setDelegate(null)
        Dispatchers.resetMain()
        WorkoutRepository.resetForTesting(null)
        SettingsDataStore.setInstanceForTesting(null)
        ClimbsDatabaseManager.resetForTesting(null)
        ElevationCacheDatabaseManager.resetForTesting(null)
        LiveClimbsRepository.resetForTesting(null)
        unmockkAll()
    }

    @Test
    fun testBackfillHistoricalClimbs_whenNotYetRun_processesCandidatesAndSetsFlag() = runBlocking {
        // Flag unset for this test run
        coEvery { mockSettingsStore.isClimbsWorkoutBackfillV1Completed() } returns false

        // 2 outdoor candidate workouts in cursor
        val cursor = MatrixCursor(arrayOf(BaseColumns._ID)).apply {
            addRow(arrayOf(10L))
            addRow(arrayOf(20L))
        }
        every {
            mockSqliteDb.query(
                WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
                arrayOf(BaseColumns._ID),
                any(),
                null,
                null,
                null,
                "${BaseColumns._ID} ASC"
            )
        } returns cursor

        // 1000m climb points for workout 10
        val points10 = mutableListOf<PathPoint>()
        for (i in 0..20) {
            val dist = i * 50.0
            val alt = 200.0 + (dist * 0.08)
            points10.add(PathPoint(distance = dist, latLng = LatLng(47.5 + (i * 0.0005), 10.0), altitude = alt))
        }

        // Flat track for workout 20
        val points20 = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(47.5, 10.0), altitude = 200.0),
            PathPoint(distance = 1000.0, latLng = LatLng(47.51, 10.0), altitude = 200.0)
        )

        coEvery { repository.getWorkoutTrackPoints(10L, TrackType.BEST) } returns points10
        coEvery { repository.getWorkoutTrackPoints(20L, TrackType.BEST) } returns points20

        coEvery { mockClimbsDb.insertClimbsWithDeduplicationBatch(any(), thresholdMeters = 50.0f) } returns listOf(101L)
        coEvery { mockLiveClimbsRepo.refreshClimbs() } returns Unit

        val resultCount = repository.backfillHistoricalClimbs()

        assertEquals("Should report 1 persisted climb from workout 10", 1, resultCount)

        coVerify(exactly = 1) {
            mockClimbsDb.insertClimbsWithDeduplicationBatch(
                match { climbs ->
                    climbs.size == 1 && climbs[0].routeId == null
                },
                thresholdMeters = 50.0f
            )
        }

        coVerify(exactly = 1) {
            mockSettingsStore.setClimbsWorkoutBackfillV1Completed(true)
        }

        coVerify(atLeast = 1) {
            mockLiveClimbsRepo.refreshClimbs()
        }
    }

    @Test
    fun testBackfillHistoricalClimbs_whenAlreadyRun_isIdempotentNoOp() = runBlocking {
        // Flag already set to true
        coEvery { mockSettingsStore.isClimbsWorkoutBackfillV1Completed() } returns true

        val resultCount = repository.backfillHistoricalClimbs()

        assertEquals("Should return 0 immediately without scanning DB", 0, resultCount)

        verify(exactly = 0) {
            mockSqliteDb.query(any(), any(), any(), any(), any(), any(), any())
        }
        coVerify(exactly = 0) {
            mockClimbsDb.insertClimbsWithDeduplicationBatch(any(), any())
        }
    }

    @Test
    @Tst("TST-CLM-012.2")
    fun testCleanupCorruptedWorkoutClimbs_purgesCorruptedEntriesAndSetsFlag() = runBlocking {
        // REQ-CLM-009.3 / REQ-CLM-012.2 / TST-CLM-009.3 / TST-CLM-012.2
        coEvery { mockSettingsStore.isClimbsWorkoutCleanupV2Completed() } returns false

        // 4 climbs:
        // 1. Corrupted workout climb (routeId = null, avgGrade = 104.6%) -> deleted via metadata
        // 2. Corrupted workout climb (routeId = null, single-step jump deltaAlt = 60m) -> deleted via lazy polyline
        // 3. Valid route climb (routeId = 200L) -> excluded (defensive routeId != null guard)
        // 4. Valid workout climb (routeId = null, 6% grade) -> retained
        val corruptedClimb1 = com.atrainingtracker.trainingtracker.climbs.Climb(
            id = 101L,
            name = "Corrupted 104.6%",
            routeId = null,
            startLat = 48.65,
            startLng = 9.05,
            endLat = 48.66,
            endLng = 9.05,
            distanceMeters = 541.0,
            elevationGainMeters = 566.0,
            avgGradePercent = 104.6,
            maxGradePercent = 367.4,
            category = com.atrainingtracker.trainingtracker.climbs.ClimbCategory.CAT_2
        )
        val corruptedClimb2 = com.atrainingtracker.trainingtracker.climbs.Climb(
            id = 102L,
            name = "Corrupted Step Jump",
            routeId = null,
            startLat = 48.65,
            startLng = 9.05,
            endLat = 48.66,
            endLng = 9.05,
            distanceMeters = 800.0,
            elevationGainMeters = 60.0,
            avgGradePercent = 7.5,
            maxGradePercent = 12.0,
            category = com.atrainingtracker.trainingtracker.climbs.ClimbCategory.CAT_4
        )
        val validRouteClimb = com.atrainingtracker.trainingtracker.climbs.Climb(
            id = 103L,
            name = "Valid Route Climb",
            routeId = 200L,
            startLat = 48.0,
            startLng = 11.0,
            endLat = 48.01,
            endLng = 11.0,
            distanceMeters = 1000.0,
            elevationGainMeters = 60.0,
            avgGradePercent = 6.0,
            maxGradePercent = 8.0,
            category = com.atrainingtracker.trainingtracker.climbs.ClimbCategory.CAT_4
        )
        val validWorkoutClimb = com.atrainingtracker.trainingtracker.climbs.Climb(
            id = 104L,
            name = "Valid Workout Climb",
            routeId = null,
            startLat = 48.0,
            startLng = 11.0,
            endLat = 48.01,
            endLng = 11.0,
            distanceMeters = 1000.0,
            elevationGainMeters = 60.0,
            avgGradePercent = 6.0,
            maxGradePercent = 8.0,
            category = com.atrainingtracker.trainingtracker.climbs.ClimbCategory.CAT_4
        )

        coEvery { mockClimbsDb.getWorkoutClimbsMetadata() } returns listOf(
            corruptedClimb1, corruptedClimb2, validRouteClimb, validWorkoutClimb
        )
        coEvery { mockClimbsDb.getClimbPathPoints(102L) } returns listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.65, 9.05), altitude = 200.0),
            PathPoint(distance = 50.0, latLng = LatLng(48.651, 9.05), altitude = 260.0), // +60m jump!
            PathPoint(distance = 800.0, latLng = LatLng(48.66, 9.05), altitude = 260.0)
        )
        coEvery { mockClimbsDb.getClimbPathPoints(104L) } returns emptyList()
        coEvery { mockClimbsDb.deleteClimbsByIds(any()) } returns 2
        coEvery { mockLiveClimbsRepo.refreshClimbs() } returns Unit

        val purgedCount = repository.cleanupCorruptedWorkoutClimbs()

        assertEquals("Should purge exactly 2 corrupted climbs", 2, purgedCount)
        coVerify(exactly = 0) { mockClimbsDb.getAllClimbs() }
        coVerify(exactly = 0) { mockClimbsDb.deleteClimb(any()) }
        coVerify(exactly = 1) { mockClimbsDb.deleteClimbsByIds(match { it.toList() == listOf(101L, 102L) }) }
        coVerify(exactly = 1) {
            mockSettingsStore.setClimbsWorkoutCleanupV2Completed(true)
        }
        coVerify(atLeast = 1) { mockLiveClimbsRepo.refreshClimbs() }
    }

    @Test
    fun testDeduplicateHistoricalClimbs_purgesDuplicatesAndSetsFlag() = runBlocking {
        // REQ-CLM-011.2 / TST-CLM-011.2
        coEvery { mockSettingsStore.isClimbsWorkoutDeduplicationV3Completed() } returns false
        coEvery { mockClimbsDb.deduplicateExistingClimbs(any()) } returns 3
        coEvery { mockLiveClimbsRepo.refreshClimbs() } returns Unit

        val purgedCount = repository.deduplicateHistoricalClimbs()

        assertEquals("Should return purged duplicate count", 3, purgedCount)
        coVerify(exactly = 1) { mockClimbsDb.deduplicateExistingClimbs(thresholdMeters = 100.0f) }
        coVerify(exactly = 1) {
            mockSettingsStore.setClimbsWorkoutDeduplicationV3Completed(true)
        }
        coVerify(atLeast = 1) { mockLiveClimbsRepo.refreshClimbs() }
    }

    @Test
    fun testDeduplicateHistoricalClimbs_whenAlreadyRun_isIdempotentNoOp() = runBlocking {
        coEvery { mockSettingsStore.isClimbsWorkoutDeduplicationV3Completed() } returns true

        val purgedCount = repository.deduplicateHistoricalClimbs()

        assertEquals("Should return 0 immediately", 0, purgedCount)
        coVerify(exactly = 0) { mockClimbsDb.deduplicateExistingClimbs(any()) }
    }

    @Test
    @Tst("TST-DAT-057.4")
    fun testCleanupCorruptedWorkoutClimbs_onTransientDbException_leavesDataStoreFlagUnsetAndAllowsRetry() = runBlocking {
        coEvery { mockSettingsStore.isClimbsWorkoutCleanupV2Completed() } returns false
        coEvery { mockClimbsDb.getWorkoutClimbsMetadata() } throws RuntimeException("SQLITE_BUSY")

        val firstPurged = repository.cleanupCorruptedWorkoutClimbs()

        assertEquals("Transient DB error must return 0", 0, firstPurged)
        coVerify(exactly = 0) { mockSettingsStore.setClimbsWorkoutCleanupV2Completed(true) }

        // Subsequent retry after transient DB fault clears must execute and persist completion flag
        coEvery { mockClimbsDb.getWorkoutClimbsMetadata() } returns emptyList()
        val retryPurged = repository.cleanupCorruptedWorkoutClimbs()

        assertEquals("Clean retry with no corrupted rows must return 0", 0, retryPurged)
        coVerify(exactly = 1) { mockSettingsStore.setClimbsWorkoutCleanupV2Completed(true) }
    }

    @Test
    @Tst("TST-DAT-057.4")
    fun testDeduplicateHistoricalClimbs_onTransientDbException_leavesDataStoreFlagUnsetAndAllowsRetry() = runBlocking {
        coEvery { mockSettingsStore.isClimbsWorkoutDeduplicationV3Completed() } returns false
        coEvery { mockClimbsDb.deduplicateExistingClimbs(any()) } throws RuntimeException("SQLITE_BUSY")

        val firstPurged = repository.deduplicateHistoricalClimbs()

        assertEquals("Transient DB error must return 0", 0, firstPurged)
        coVerify(exactly = 0) { mockSettingsStore.setClimbsWorkoutDeduplicationV3Completed(true) }

        // Subsequent retry after transient DB fault clears must execute and persist completion flag
        coEvery { mockClimbsDb.deduplicateExistingClimbs(any()) } returns 2
        coEvery { mockLiveClimbsRepo.refreshClimbs() } returns Unit
        val retryPurged = repository.deduplicateHistoricalClimbs()

        assertEquals("Retry after DB recovery must purge duplicates", 2, retryPurged)
        coVerify(exactly = 1) { mockSettingsStore.setClimbsWorkoutDeduplicationV3Completed(true) }
    }

    @Test
    fun testBackfillHistoricalClimbs_multiWorkoutRefreshesLiveClimbsOnce() = runBlocking {
        // TST-STB-021.3: Backfilling N historical workouts must NOT invoke LiveClimbsRepository.refreshClimbs()
        // N times; it must defer and execute exactly 1 refreshClimbs() call at completion.
        coEvery { mockSettingsStore.isClimbsWorkoutBackfillV1Completed() } returns false

        val cursor = MatrixCursor(arrayOf(BaseColumns._ID)).apply {
            addRow(arrayOf(101L))
            addRow(arrayOf(102L))
            addRow(arrayOf(103L))
        }
        every {
            mockSqliteDb.query(
                WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
                arrayOf(BaseColumns._ID),
                any(),
                null,
                null,
                null,
                "${BaseColumns._ID} ASC"
            )
        } returns cursor

        val climbPoints = (0..20).map { i ->
            val dist = i * 50.0
            PathPoint(distance = dist, latLng = LatLng(47.5 + (i * 0.0005), 10.0), altitude = 200.0 + (dist * 0.08))
        }
        coEvery { repository.getWorkoutTrackPoints(any(), TrackType.BEST) } returns climbPoints
        coEvery { mockClimbsDb.insertClimbsWithDeduplicationBatch(any(), thresholdMeters = 50.0f) } returns listOf(1001L)
        coEvery { mockLiveClimbsRepo.refreshClimbs() } returns Unit

        val totalPersisted = repository.backfillHistoricalClimbs()

        assertEquals(3, totalPersisted)
        coVerify(exactly = 3) { mockClimbsDb.insertClimbsWithDeduplicationBatch(any(), thresholdMeters = 50.0f) }
        coVerify(exactly = 1) { mockLiveClimbsRepo.refreshClimbs() }
    }
}
