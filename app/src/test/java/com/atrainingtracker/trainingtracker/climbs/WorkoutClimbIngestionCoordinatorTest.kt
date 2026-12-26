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

package com.atrainingtracker.trainingtracker.climbs

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.preference.PreferenceManager
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.ClimbsDatabaseManager
import com.atrainingtracker.trainingtracker.database.ElevationCacheDatabaseManager
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Direct unit test suite for [WorkoutClimbIngestionCoordinator] covering DEM-calibrated FIETS
 * categorization, display title regeneration, memory-bounded metadata-first cleanup with atomic
 * batch deletion, and structured `Exception`/`CancellationException`/`Error` handling
 * (`REQ-CLM-012.1`, `REQ-CLM-012.2`, `TST-CLM-012.1`, `TST-CLM-012.2`).
 */
class WorkoutClimbIngestionCoordinatorTest {

    private lateinit var mockContext: Context
    private lateinit var mockClimbsDb: ClimbsDatabaseManager
    private lateinit var mockElevationCache: ElevationCacheDatabaseManager
    private lateinit var mockLiveClimbsRepo: LiveClimbsRepository
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor

    @Before
    fun setUp() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)

        mockContext = mockk(relaxed = true)
        mockClimbsDb = mockk(relaxed = true)
        mockElevationCache = mockk(relaxed = true)
        mockLiveClimbsRepo = mockk(relaxed = true)
        mockPrefs = mockk(relaxed = true)
        mockEditor = mockk(relaxed = true)

        every { mockContext.applicationContext } returns mockContext
        every { mockContext.getString(R.string.climb_title) } returns "Climb"

        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any<Throwable>()) } returns 0

        mockkStatic(PreferenceManager::class)
        every { PreferenceManager.getDefaultSharedPreferences(any<Context>()) } returns mockPrefs
        every { mockPrefs.getBoolean(any(), any()) } returns false
        every { mockPrefs.edit() } returns mockEditor
        every { mockEditor.putBoolean(any(), any()) } returns mockEditor

        ClimbsDatabaseManager.resetForTesting(mockClimbsDb)
        ElevationCacheDatabaseManager.resetForTesting(mockElevationCache)
        LiveClimbsRepository.resetForTesting(mockLiveClimbsRepo)
    }

    @After
    fun tearDown() {
        TrainingApplication.setUnitForTesting(null)
        ClimbsDatabaseManager.resetForTesting(null)
        ElevationCacheDatabaseManager.resetForTesting(null)
        LiveClimbsRepository.resetForTesting(null)
        unmockkAll()
    }

    @Test
    @Tst("TST-CLM-012.1")
    fun extractAndPersistClimbs_demCalibrationUsesFietsWithAltitudeBonusAndRegeneratesName() = runBlocking {
        // 2000m barometric climb: 1100m -> 1220m (120m gain, 6.0% avg grade)
        val points = (0..20).map { i ->
            val dist = i * 100.0
            PathPoint(
                distance = dist,
                latLng = LatLng(47.20 + i * 0.0009, 11.40),
                altitude = 1100.0 + i * 6.0
            )
        }
        // Cached DEM ground truth: 1500m -> 1660m (demGain = 160m, demAvgGrade = 8.0%, endDem = 1660m)
        // Legacy Strava/Garmin fromScore(2000 * 8.0 = 16000) == CAT_3,
        // whereas FIETS(2000, 160, 1660) = 1.28 + 0.66 = 1.94 == CAT_4.
        every { mockElevationCache.getElevation(47.20, 11.40, 20) } returns 1500.0
        every { mockElevationCache.getElevation(47.20 + 20 * 0.0009, 11.40, 20) } returns 1660.0

        val persistedSlot = slot<List<Climb>>()
        coEvery { mockClimbsDb.insertClimbsWithDeduplicationBatch(capture(persistedSlot), thresholdMeters = 50.0f) } returns listOf(7L)
        coEvery { mockLiveClimbsRepo.refreshClimbs() } returns Unit

        val ids = WorkoutClimbIngestionCoordinator.extractAndPersistClimbs(
            context = mockContext,
            workoutId = 99L,
            refreshLiveClimbs = true
        ) { points }

        assertEquals(listOf(7L), ids)
        val saved = persistedSlot.captured.single()
        val expectedFiets = ClimbCategory.fromFietsIndex(saved.distanceMeters, 160.0, 1660.0)
        val legacyStrava = ClimbCategory.fromScore(saved.distanceMeters * 8.0)
        assertNotEquals("Test fixture must distinguish FIETS from legacy Strava/Garmin", legacyStrava, expectedFiets)
        assertEquals("DEM calibration must assign FIETS category", expectedFiets, saved.category)
        assertEquals(160.0, saved.elevationGainMeters, 0.01)
        assertEquals(8.0, saved.avgGradePercent, 0.01)
        assertEquals(
            "DEM calibration must regenerate Climb.name from calibrated metrics",
            ClimbDetector.formatClimbName(saved.distanceMeters, 8.0, mockContext),
            saved.name
        )
    }

    @Test
    @Tst("TST-CLM-012.1")
    fun extractAndPersistClimbs_handlesDemCacheMissNonFiniteDemAndBaroDrift() = runBlocking {
        val points = (0..20).map { i ->
            PathPoint(
                distance = i * 50.0,
                latLng = LatLng(47.30 + i * 0.00045, 11.50),
                altitude = 300.0 + i * 4.0 // 80m baro gain over 1000m (8.0%)
            )
        }
        // Non-finite DEM value treated as cache miss -> retains ClimbDetector climb
        every { mockElevationCache.getElevation(any(), any(), 20) } returns Double.NaN
        coEvery { mockClimbsDb.insertClimbsWithDeduplicationBatch(any(), thresholdMeters = 50.0f) } returns listOf(11L)

        val retainedIds = WorkoutClimbIngestionCoordinator.extractAndPersistClimbs(
            context = mockContext,
            workoutId = 100L,
            refreshLiveClimbs = false
        ) { points }
        assertEquals(listOf(11L), retainedIds)

        // Excess baro drift vs DEM (DEM gain = 20m -> maxBaroGain = max(50, 55) = 55m < 80m baro) -> rejected
        every { mockElevationCache.getElevation(47.30, 11.50, 20) } returns 300.0
        every { mockElevationCache.getElevation(47.30 + 20 * 0.00045, 11.50, 20) } returns 320.0

        val rejectedIds = WorkoutClimbIngestionCoordinator.extractAndPersistClimbs(
            context = mockContext,
            workoutId = 101L,
            refreshLiveClimbs = false
        ) { points }
        assertTrue("Excessive barometric over-reporting must be rejected", rejectedIds.isEmpty())
    }

    @Test
    @Tst("TST-CLM-012.2")
    fun cleanupCorruptedWorkoutClimbs_scansMetadataLazilyAndBatchDeletesOnce() = runBlocking {
        val extremeGradeClimb = Climb(
            id = 1L, name = "Extreme", routeId = null,
            startLat = 48.0, startLng = 11.0, endLat = 48.01, endLng = 11.0,
            distanceMeters = 1000.0, elevationGainMeters = 300.0,
            avgGradePercent = 30.0, maxGradePercent = 35.0, category = ClimbCategory.CAT_2
        )
        val nanMetricClimb = Climb(
            id = 2L, name = "NaN", routeId = null,
            startLat = 48.1, startLng = 11.0, endLat = 48.11, endLng = 11.0,
            distanceMeters = 1000.0, elevationGainMeters = 60.0,
            avgGradePercent = Double.NaN, maxGradePercent = 8.0, category = ClimbCategory.CAT_4
        )
        val stepJumpClimb = Climb(
            id = 3L, name = "StepJump", routeId = null,
            startLat = 48.2, startLng = 11.0, endLat = 48.21, endLng = 11.0,
            distanceMeters = 1000.0, elevationGainMeters = 60.0,
            avgGradePercent = 6.0, maxGradePercent = 10.0, category = ClimbCategory.CAT_4
        )
        val validClimb = Climb(
            id = 4L, name = "Valid", routeId = null,
            startLat = 48.3, startLng = 11.0, endLat = 48.31, endLng = 11.0,
            distanceMeters = 1000.0, elevationGainMeters = 60.0,
            avgGradePercent = 6.0, maxGradePercent = 9.0, category = ClimbCategory.CAT_4
        )

        every { mockElevationCache.getElevation(any(), any(), 20) } returns null
        coEvery { mockClimbsDb.getWorkoutClimbsMetadata() } returns listOf(
            extremeGradeClimb, nanMetricClimb, stepJumpClimb, validClimb
        )
        coEvery { mockClimbsDb.getClimbPathPoints(3L) } returns listOf(
            PathPoint(0.0, LatLng(48.2, 11.0), 200.0),
            PathPoint(40.0, LatLng(48.201, 11.0), 240.0), // +40m within 40m -> vertical jump
            PathPoint(1000.0, LatLng(48.21, 11.0), 260.0)
        )
        coEvery { mockClimbsDb.getClimbPathPoints(4L) } returns listOf(
            PathPoint(0.0, LatLng(48.3, 11.0), 200.0),
            PathPoint(500.0, LatLng(48.305, 11.0), 230.0),
            PathPoint(1000.0, LatLng(48.31, 11.0), 260.0)
        )
        val deletedSlot = slot<Collection<Long>>()
        coEvery { mockClimbsDb.deleteClimbsByIds(capture(deletedSlot)) } returns 3

        val purged = WorkoutClimbIngestionCoordinator.cleanupCorruptedWorkoutClimbs(
            context = mockContext,
            prefKey = "pref_cleanup_test",
            ioDispatcher = Dispatchers.Unconfined
        )

        assertEquals(3, purged)
        assertEquals(listOf(1L, 2L, 3L), deletedSlot.captured.toList())
        coVerify(exactly = 0) { mockClimbsDb.getAllClimbs() }
        coVerify(exactly = 0) { mockClimbsDb.deleteClimb(any()) }
        coVerify(exactly = 0) { mockClimbsDb.getClimbPathPoints(1L) }
        coVerify(exactly = 0) { mockClimbsDb.getClimbPathPoints(2L) }
        coVerify(exactly = 1) { mockClimbsDb.getClimbPathPoints(3L) }
        coVerify(exactly = 1) { mockClimbsDb.getClimbPathPoints(4L) }
        coVerify(exactly = 1) { mockClimbsDb.deleteClimbsByIds(any()) }
        verify(exactly = 1) { mockEditor.putBoolean("pref_cleanup_test", true) }
        coVerify(exactly = 1) { mockLiveClimbsRepo.refreshClimbs() }
    }

    @Test
    @Tst("TST-CLM-012.2")
    fun cleanupAndDedup_dbExceptionLeavesPrefUnsetAndRethrowsCancellationAndError() = runBlocking {
        // 1. Transient DB exception in cleanup returns 0 and leaves pref unset
        coEvery { mockClimbsDb.getWorkoutClimbsMetadata() } throws RuntimeException("db locked")
        assertEquals(
            0,
            WorkoutClimbIngestionCoordinator.cleanupCorruptedWorkoutClimbs(
                mockContext, "pref_cleanup_err", Dispatchers.Unconfined
            )
        )
        verify(exactly = 0) { mockEditor.putBoolean("pref_cleanup_err", true) }

        // 2. Transient DB exception in deduplicate returns 0 and leaves pref unset
        coEvery { mockClimbsDb.deduplicateExistingClimbs(any()) } throws RuntimeException("db locked")
        assertEquals(
            0,
            WorkoutClimbIngestionCoordinator.deduplicateHistoricalClimbs(
                mockContext, "pref_dedup_err", Dispatchers.Unconfined
            )
        )
        verify(exactly = 0) { mockEditor.putBoolean("pref_dedup_err", true) }

        // 3. CancellationException propagates from cleanup and dedup
        coEvery { mockClimbsDb.getWorkoutClimbsMetadata() } throws CancellationException("cancel-cleanup")
        try {
            WorkoutClimbIngestionCoordinator.cleanupCorruptedWorkoutClimbs(
                mockContext, "pref_c1", Dispatchers.Unconfined
            )
            fail("cleanupCorruptedWorkoutClimbs must rethrow CancellationException")
        } catch (_: CancellationException) {
            // Expected
        }
        coEvery { mockClimbsDb.deduplicateExistingClimbs(any()) } throws CancellationException("cancel-dedup")
        try {
            WorkoutClimbIngestionCoordinator.deduplicateHistoricalClimbs(
                mockContext, "pref_c2", Dispatchers.Unconfined
            )
            fail("deduplicateHistoricalClimbs must rethrow CancellationException")
        } catch (_: CancellationException) {
            // Expected
        }

        // 4. Fatal JVM Error propagates from cleanup and dedup (never swallowed)
        coEvery { mockClimbsDb.getWorkoutClimbsMetadata() } throws AssertionError("fatal-cleanup")
        try {
            WorkoutClimbIngestionCoordinator.cleanupCorruptedWorkoutClimbs(
                mockContext, "pref_e1", Dispatchers.Unconfined
            )
            fail("cleanupCorruptedWorkoutClimbs must propagate JVM Error")
        } catch (_: AssertionError) {
            // Expected
        }
        coEvery { mockClimbsDb.deduplicateExistingClimbs(any()) } throws AssertionError("fatal-dedup")
        try {
            WorkoutClimbIngestionCoordinator.deduplicateHistoricalClimbs(
                mockContext, "pref_e2", Dispatchers.Unconfined
            )
            fail("deduplicateHistoricalClimbs must propagate JVM Error")
        } catch (_: AssertionError) {
            // Expected
        }
    }

    @Test
    @Tst("TST-CLM-012.1", "TST-GEO-005.4")
    fun extractAndPersistClimbs_handlesEmptyShortPointsAndExceptionFallback() = runBlocking {
        // 1. Empty / single point track returns emptyList without hitting DB
        val emptyResult = WorkoutClimbIngestionCoordinator.extractAndPersistClimbs(
            context = mockContext,
            workoutId = 201L
        ) { emptyList() }
        assertTrue(emptyResult.isEmpty())

        val singleResult = WorkoutClimbIngestionCoordinator.extractAndPersistClimbs(
            context = mockContext,
            workoutId = 202L
        ) { listOf(PathPoint(0.0, LatLng(47.0, 11.0), 500.0)) }
        assertTrue(singleResult.isEmpty())
        coVerify(exactly = 0) { mockClimbsDb.insertClimbsWithDeduplicationBatch(any(), any()) }

        // 2. Provider exception is swallowed when rethrowErrors = false and rethrown when rethrowErrors = true
        val swallowed = WorkoutClimbIngestionCoordinator.extractAndPersistClimbs(
            context = mockContext,
            workoutId = 203L,
            rethrowErrors = false
        ) { throw IllegalStateException("boom") }
        assertTrue(swallowed.isEmpty())

        try {
            WorkoutClimbIngestionCoordinator.extractAndPersistClimbs(
                context = mockContext,
                workoutId = 204L,
                rethrowErrors = true
            ) { throw IllegalStateException("boom") }
            fail("Expected IllegalStateException when rethrowErrors=true")
        } catch (_: IllegalStateException) {
            // Expected
        }
    }
}
