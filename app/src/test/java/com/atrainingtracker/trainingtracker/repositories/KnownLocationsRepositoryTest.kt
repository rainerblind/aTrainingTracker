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

package com.atrainingtracker.trainingtracker.repositories

import android.content.Context
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager
import com.atrainingtracker.trainingtracker.database.RoutesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.elevation.ElevationResult
import com.atrainingtracker.trainingtracker.elevation.ElevationService
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.location.LocationNameResolver
import com.atrainingtracker.trainingtracker.testing.Tst
import com.google.android.gms.maps.model.LatLng
import android.util.Log
import io.mockk.clearAllMocks
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Unit test suite for [KnownLocationsRepository].
 *
 * Traceability:
 * - TST-UI-117.2: Concurrency serialization on KnownLocationsDB-Thread with 0 deadlocks.
 * - TST-UI-117.3: updateLocation atomically persists name, altitude, source=MANUAL_USER, is_locked=1.
 */
class KnownLocationsRepositoryTest {

    private lateinit var mockContext: Context
    private lateinit var mockDbManager: KnownLocationsDatabaseManager
    private lateinit var mockElevationService: ElevationService
    private lateinit var testDispatcher: ExecutorCoroutineDispatcher

    private lateinit var repository: KnownLocationsRepository

    @Before
    fun setUp() {
        testDispatcher = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "Test-KnownLocationsDB-Thread").apply { isDaemon = true }
        }.asCoroutineDispatcher()
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        mockContext = mockk(relaxed = true)
        mockDbManager = mockk(relaxed = true)
        mockElevationService = mockk(relaxed = true)

        every { mockDbManager.allLocations } returns emptyList()
        every { mockDbManager.reconcileHitCountsWithWorkoutSummaries(any()) } returns 0
        every { mockContext.getString(any<Int>()) } returns "Startort"
        every { mockContext.getString(any<Int>(), *anyVararg()) } returns "Startort (48.137, 11.576)"

        repository = KnownLocationsRepository(
            context = mockContext,
            databaseManager = mockDbManager,
            elevationService = mockElevationService,
            dbDispatcher = testDispatcher
        )

        runBlocking {
            withContext(testDispatcher) {
                // Wait for init launch tasks (reconcileHitCounts, loadLocations, healLegacyNames) to complete on testDispatcher
            }
        }
    }

    @After
    fun tearDown() {
        if (::repository.isInitialized) {
            repository.cancelScopeForTesting()
        }
        if (::testDispatcher.isInitialized) {
            runBlocking {
                withContext(testDispatcher) {
                    // Drain any pending coroutine tasks on single-threaded dispatcher before clearing mocks
                }
            }
            testDispatcher.close()
        }
        clearAllMocks()
        unmockkStatic(Log::class)
        KnownLocationsRepository.resetForTesting(null)
    }

    @Test
    fun testLoadLocations_populatesFlow() = runTest {
        val sampleLoc = KnownLocationsDatabaseManager.MyLocation(
            1L, 48.137, 11.576, "Marienplatz", 520.0, 200, 10, true, ElevationSource.MANUAL_USER
        )
        every { mockDbManager.allLocations } returns listOf(sampleLoc)

        val items = repository.loadLocations()

        assertEquals(1, items.size)
        val item = items[0]
        assertEquals(1L, item.id)
        assertEquals("Marienplatz", item.name)
        assertEquals(520.0, item.altitude, 0.001)
        assertTrue(item.isLocked)
        assertEquals(ElevationSource.MANUAL_USER, item.source)
        assertEquals(1, repository.locationsFlow.value.size)
    }

    /**
     * TST-UI-131.1: Updating location with custom radius persists radius to database and refreshes flow.
     */
    @Test
    fun testUpdateLocation_withCustomRadius_persistsRadiusAndRefreshesFlow() = runTest {
        val updatedLoc = KnownLocationsDatabaseManager.MyLocation(
            10L, 48.137, 11.576, "Trailhead North", 450.0, 500, 3, true, ElevationSource.MANUAL_USER
        )
        every { mockDbManager.allLocations } returns listOf(updatedLoc)

        repository.updateLocation(
            id = 10L,
            name = "Trailhead North",
            altitude = 450.0,
            radius = 500,
            source = ElevationSource.MANUAL_USER
        )

        verify(exactly = 1) {
            mockDbManager.updateLocation(10L, "Trailhead North", 450.0, 500, ElevationSource.MANUAL_USER, true)
        }
        assertEquals(1, repository.locationsFlow.value.size)
        assertEquals(500, repository.locationsFlow.value[0].radius)
        assertTrue(repository.locationsFlow.value[0].isLocked)
    }

    /**
     * TST-UI-131.2: Backward-compatible 4-argument overload delegates cleanly and automatically locks for MANUAL_USER.
     */
    @Test
    fun testUpdateLocation_manualSource_automaticallyLocksRecord() = runTest {
        val updatedLoc = KnownLocationsDatabaseManager.MyLocation(
            2L, 48.137, 11.576, "Home Base", 535.5, 200, 5, true, ElevationSource.MANUAL_USER
        )
        every { mockDbManager.allLocations } returns listOf(updatedLoc)

        repository.updateLocation(
            id = 2L,
            name = "Home Base",
            altitude = 535.5,
            source = ElevationSource.MANUAL_USER
        )

        verify(exactly = 1) {
            mockDbManager.updateLocation(2L, "Home Base", 535.5, ElevationSource.MANUAL_USER, true)
        }
        assertEquals(1, repository.locationsFlow.value.size)
        assertTrue(repository.locationsFlow.value[0].isLocked)
    }

    @Test
    fun testUpdateLocation_demSource_unlocksRecord() = runTest {
        val updatedLoc = KnownLocationsDatabaseManager.MyLocation(
            3L, 48.137, 11.576, "Park Entrance", 518.0, 200, 2, false, ElevationSource.INTERNET_DEM
        )
        every { mockDbManager.allLocations } returns listOf(updatedLoc)

        repository.updateLocation(
            id = 3L,
            name = "Park Entrance",
            altitude = 518.0,
            source = ElevationSource.INTERNET_DEM
        )

        verify(exactly = 1) {
            mockDbManager.updateLocation(3L, "Park Entrance", 518.0, ElevationSource.INTERNET_DEM, false)
        }
        assertEquals(1, repository.locationsFlow.value.size)
        assertFalse(repository.locationsFlow.value[0].isLocked)
    }

    @Test
    fun testDeleteLocation_invokesDbAndRefreshesFlow() = runTest {
        every { mockDbManager.allLocations } returns emptyList()

        repository.deleteLocation(5L)

        verify(exactly = 1) {
            mockDbManager.deleteId(5L)
        }
        assertTrue(repository.locationsFlow.value.isEmpty())
    }

    @Test
    fun testRefreshDem_success_persistsDemElevationAndSource() = runTest {
        val latLng = LatLng(48.13715, 11.57612)
        val existingLoc = KnownLocationsDatabaseManager.MyLocation(
            10L, latLng.latitude, latLng.longitude, "Odeonsplatz", 500.0, 200, 3, false, ElevationSource.LEGACY_RAW
        )
        every { mockDbManager.getMyLocation(10L) } returns existingLoc
        every { mockElevationService.fetchElevation(latLng.latitude, latLng.longitude) } returns ElevationResult.Success(
            elevationMeters = 523.4,
            latitude = 48.13715,
            longitude = 11.57612
        )

        val updatedLoc = KnownLocationsDatabaseManager.MyLocation(
            10L, latLng.latitude, latLng.longitude, "Odeonsplatz", 523.4, 200, 3, false, ElevationSource.INTERNET_DEM
        )
        every { mockDbManager.allLocations } returns listOf(updatedLoc)

        val result = repository.refreshDem(10L, latLng)

        assertTrue(result is ElevationResult.Success)
        assertEquals(523.4, (result as ElevationResult.Success).elevationMeters, 0.001)
        verify(exactly = 1) {
            mockDbManager.updateLocation(10L, "Odeonsplatz", 523.4, ElevationSource.INTERNET_DEM, false)
        }
    }

    /**
     * TST-UI-117.2: Concurrency serialization on KnownLocationsDB-Thread with 0 deadlocks.
     */
    @Test
    fun testConcurrency_fiftyConcurrentUpdates_executesCleanlyWithoutDeadlock() = runBlocking {
        every { mockDbManager.allLocations } returns emptyList()

        val jobs = (1..50).map { i ->
            async(Dispatchers.Default) {
                repository.updateLocation(
                    id = i.toLong(),
                    name = "Location $i",
                    altitude = 500.0 + i,
                    source = ElevationSource.MANUAL_USER
                )
            }
        }
        jobs.awaitAll()

        verify(exactly = 50) {
            mockDbManager.updateLocation(any(), any(), any(), any(), true)
        }
    }

    /**
     * TST-MAP-038.2: Verify loadLocations evaluates effectiveHomeId using HomeLocationResolver hierarchy.
     */
    @Test
    fun testLoadLocations_resolvesEffectiveHomeId_whenNoExplicitHomeSet() = runTest {
        val loc1 = KnownLocationsDatabaseManager.MyLocation(
            10L, 48.137, 11.576, "Start Point Low Starts", 500.0, 200, 3, false, ElevationSource.LEGACY_RAW, false
        )
        val loc2 = KnownLocationsDatabaseManager.MyLocation(
            20L, 48.155, 11.590, "Start Point High Starts", 510.0, 200, 42, false, ElevationSource.LEGACY_RAW, false
        )
        every { mockDbManager.allLocations } returns listOf(loc1, loc2)

        val items = repository.loadLocations()

        assertEquals(2, items.size)
        val item1 = items.first { it.id == 10L }
        val item2 = items.first { it.id == 20L }

        assertFalse("Item 10 should not be home", item1.isHome)
        assertTrue("Item 20 should be effective home due to highest start count", item2.isHome)
    }

    @Test
    fun testLoadLocations_explicitHome_overridesStartCountHierarchy() = runTest {
        val loc1 = KnownLocationsDatabaseManager.MyLocation(
            10L, 48.137, 11.576, "Designated Home", 500.0, 200, 2, false, ElevationSource.MANUAL_USER, true
        )
        val loc2 = KnownLocationsDatabaseManager.MyLocation(
            20L, 48.155, 11.590, "Popular Trailhead", 510.0, 200, 80, false, ElevationSource.LEGACY_RAW, false
        )
        every { mockDbManager.allLocations } returns listOf(loc1, loc2)

        val items = repository.loadLocations()

        assertEquals(2, items.size)
        val item1 = items.first { it.id == 10L }
        val item2 = items.first { it.id == 20L }

        assertTrue("Item 10 should be home due to explicit designation", item1.isHome)
        assertFalse("Item 20 should not be home despite higher start count", item2.isHome)
    }

    @Test
    @Tst("TST-STB-044.1", "TST-ARC-014.3")
    fun testRefreshDem_runsNetworkOffDbDispatcher_andHandlesConcurrentRenameAndDeletion() = runBlocking {
        val ioExec = Executors.newSingleThreadExecutor { r -> Thread(r, "Test-KL-IO") }.asCoroutineDispatcher()
        var repo: KnownLocationsRepository? = null
        try {
            val fetchEntered = CountDownLatch(1)
            val releaseFetch = CountDownLatch(1)
            val latLng = LatLng(48.13715, 11.57612)
            val existingLoc = KnownLocationsDatabaseManager.MyLocation(
                10L, latLng.latitude, latLng.longitude, "Odeonsplatz", 500.0, 200, 3, false, ElevationSource.LEGACY_RAW
            )
            every { mockDbManager.getMyLocation(10L) } returns existingLoc
            every { mockElevationService.fetchElevation(latLng.latitude, latLng.longitude) } answers {
                assertTrue(Thread.currentThread().name.startsWith("Test-KL-IO"))
                fetchEntered.countDown()
                assertTrue(releaseFetch.await(5, TimeUnit.SECONDS))
                ElevationResult.Success(523.4, latLng.latitude, latLng.longitude)
            }

            val localRepo = KnownLocationsRepository(
                context = mockContext,
                databaseManager = mockDbManager,
                elevationService = mockElevationService,
                dbDispatcher = testDispatcher,
                ioDispatcher = ioExec
            )
            repo = localRepo
            val demJob = async(Dispatchers.Default) { localRepo.refreshDem(10L, latLng) }
            assertTrue("fetchElevation must start on ioDispatcher", fetchEntered.await(5, TimeUnit.SECONDS))
            // DB thread MUST NOT be blocked while Open-Meteo HTTP call is in flight
            val loaded = localRepo.loadLocations()
            assertEquals(0, loaded.size)
            releaseFetch.countDown()
            assertTrue(demJob.await() is ElevationResult.Success)
            verify(exactly = 1) {
                mockDbManager.updateLocation(10L, "Odeonsplatz", 523.4, ElevationSource.INTERNET_DEM, false)
            }

            // TOCTOU check: placeholder location renamed concurrently while Geocoder runs -> preserves custom name
            mockkObject(LocationNameResolver)
            try {
                val placeholder = KnownLocationsDatabaseManager.MyLocation(
                    11L, latLng.latitude, latLng.longitude, "Auto-learned start", 500.0, 200, 1, false, ElevationSource.LEGACY_RAW
                )
                val renamedByUser = KnownLocationsDatabaseManager.MyLocation(
                    11L, latLng.latitude, latLng.longitude, "User Custom Name", 500.0, 200, 1, false, ElevationSource.LEGACY_RAW
                )
                every { mockElevationService.fetchElevation(latLng.latitude, latLng.longitude) } returns
                    ElevationResult.Success(530.0, latLng.latitude, latLng.longitude)
                every { mockDbManager.getMyLocation(11L) } returnsMany listOf(placeholder, renamedByUser)
                coEvery { LocationNameResolver.resolveLocationName(mockContext, latLng.latitude, latLng.longitude) } returns
                    "Geocoded Street"

                localRepo.refreshDem(11L, latLng)
                verify(exactly = 1) {
                    mockDbManager.updateLocation(11L, "User Custom Name", 530.0, ElevationSource.INTERNET_DEM, false)
                }

                // TOCTOU check: placeholder location deleted concurrently while Geocoder runs -> skips update
                every { mockDbManager.getMyLocation(12L) } returnsMany listOf(placeholder, null)
                localRepo.refreshDem(12L, latLng)
                verify(exactly = 0) {
                    mockDbManager.updateLocation(eq(12L), any(), any(), any(), any())
                }
            } finally {
                unmockkObject(LocationNameResolver)
            }
        } finally {
            repo?.cancelScopeForTesting()
            ioExec.close()
        }
    }

    @Test
    @Tst("TST-STB-044.1", "TST-ARC-014.3")
    fun testHealLegacyNames_runsOffDbDispatcher_andUsesLatestDbFieldsWithoutClobberingEdits() = runBlocking {
        val ioExec = Executors.newSingleThreadExecutor { r -> Thread(r, "Test-KL-Heal-IO") }.asCoroutineDispatcher()
        var repo: KnownLocationsRepository? = null
        try {
            val geocodeEntered = CountDownLatch(1)
            val releaseGeocode = CountDownLatch(1)
            val locEdited = KnownLocationsDatabaseManager.MyLocation(
                21L, 48.10, 11.50, "Auto-learned start", 500.0, 200, 1, false, ElevationSource.LEGACY_RAW
            )
            val locUpdatedMeta = KnownLocationsDatabaseManager.MyLocation(
                22L, 48.20, 11.60, "Start location (48.2, 11.6)", 500.0, 200, 1, false, ElevationSource.LEGACY_RAW
            )
            val latestEdited = KnownLocationsDatabaseManager.MyLocation(
                21L, 48.10, 11.50, "My Favorite Trail", 500.0, 200, 1, true, ElevationSource.MANUAL_USER
            )
            val latestUpdatedMeta = KnownLocationsDatabaseManager.MyLocation(
                22L, 48.20, 11.60, "Start location (48.2, 11.6)", 612.0, 200, 5, true, ElevationSource.MANUAL_USER
            )

            mockkObject(LocationNameResolver)
            try {
                val localRepo = KnownLocationsRepository(
                    context = mockContext,
                    databaseManager = mockDbManager,
                    elevationService = mockElevationService,
                    dbDispatcher = testDispatcher,
                    ioDispatcher = ioExec
                )
                repo = localRepo
                withContext(testDispatcher) {}
                every { mockDbManager.allLocations } returns listOf(locEdited, locUpdatedMeta)
                every { mockDbManager.getMyLocation(21L) } returns latestEdited
                every { mockDbManager.getMyLocation(22L) } returns latestUpdatedMeta
                coEvery { LocationNameResolver.resolveLocationName(mockContext, 48.10, 11.50) } coAnswers {
                    geocodeEntered.countDown()
                    assertTrue(releaseGeocode.await(5, TimeUnit.SECONDS))
                    "Geocoded Place 1"
                }
                coEvery { LocationNameResolver.resolveLocationName(mockContext, 48.20, 11.60) } returns "Geocoded Place 2"

                val healJob = async(Dispatchers.Default) { localRepo.healLegacyNames() }
                assertTrue(geocodeEntered.await(5, TimeUnit.SECONDS))
                // DB thread remains responsive during Geocoder call
                assertEquals(2, localRepo.loadLocations().size)
                releaseGeocode.countDown()
                healJob.await()

                verify(exactly = 0) { mockDbManager.updateLocation(eq(21L), any(), any(), any(), any()) }
                verify(exactly = 1) {
                    mockDbManager.updateLocation(22L, "Geocoded Place 2", 612.0, ElevationSource.MANUAL_USER, true)
                }
            } finally {
                unmockkObject(LocationNameResolver)
            }
        } finally {
            repo?.cancelScopeForTesting()
            ioExec.close()
        }
    }

    @Test
    @Tst("TST-STB-044.1")
    fun testOwnedExecutor_closesOnCancelAndReset_whileInjectedDispatcherStaysOpen_andMockkResetSafe() = runBlocking {
        // 1. Default-created repository allocates owned KnownLocationsDB-Thread, stays active on same-instance reset,
        //    and shuts down executor + cancels repositoryScope on resetForTesting(null)
        val ownedRepo = KnownLocationsRepository(
            context = mockContext,
            databaseManager = mockDbManager,
            elevationService = mockElevationService
        )
        val ownedDispatcher = ownedRepo.ownedDbDispatcher
        assertNotNull("Default repository must allocate an owned dbDispatcher", ownedDispatcher)
        val ownedExecutor = ownedDispatcher!!.executor as ExecutorService
        ownedRepo.loadLocations()
        assertFalse("Owned executor must be active before reset", ownedExecutor.isShutdown)
        assertTrue("repositoryScope must be active before reset", ownedRepo.repositoryScope.isActive)

        KnownLocationsRepository.resetForTesting(ownedRepo)
        KnownLocationsRepository.resetForTesting(ownedRepo)
        assertFalse("resetForTesting(sameInstance) must keep owned executor active", ownedExecutor.isShutdown)
        assertTrue("resetForTesting(sameInstance) must keep repositoryScope active", ownedRepo.repositoryScope.isActive)

        KnownLocationsRepository.resetForTesting(null)
        assertTrue("resetForTesting(null) must shut down owned executor", ownedExecutor.isShutdown)
        assertTrue("Owned executor must terminate cleanly", ownedExecutor.awaitTermination(5, TimeUnit.SECONDS))
        assertFalse("resetForTesting(null) must cancel repositoryScope", ownedRepo.repositoryScope.isActive)
        // Idempotent second cancel must not throw
        ownedRepo.cancelScopeForTesting()

        // 2. Direct cancelScopeForTesting() shuts down owned executor and cancels repositoryScope
        val directCancelRepo = KnownLocationsRepository(
            context = mockContext,
            databaseManager = mockDbManager,
            elevationService = mockElevationService
        )
        val directExecutor = directCancelRepo.ownedDbDispatcher!!.executor as ExecutorService
        directCancelRepo.loadLocations()
        directCancelRepo.cancelScopeForTesting()
        assertTrue("cancelScopeForTesting() must shut down owned executor", directExecutor.isShutdown)
        assertTrue("Directly cancelled executor must terminate cleanly", directExecutor.awaitTermination(5, TimeUnit.SECONDS))
        assertFalse("cancelScopeForTesting() must cancel repositoryScope", directCancelRepo.repositoryScope.isActive)

        // 3. MockK/Objenesis instance in resetForTesting must not throw
        val mockRepo = mockk<KnownLocationsRepository>(relaxed = true)
        KnownLocationsRepository.resetForTesting(mockRepo)
        KnownLocationsRepository.resetForTesting(null)

        // 4. Caller-injected dbDispatcher has no owned executor and stays usable after cancelScopeForTesting()
        assertNull("Injected dbDispatcher must not allocate an owned executor", repository.ownedDbDispatcher)
        repository.cancelScopeForTesting()
        assertFalse("cancelScopeForTesting() must cancel repositoryScope on injected-dispatcher repo", repository.repositoryScope.isActive)
        val ranOnInjected = withContext(testDispatcher) { Thread.currentThread().name }
        assertTrue(ranOnInjected.startsWith("Test-KnownLocationsDB-Thread"))
    }

    @Test
    @Tst("TST-STB-044.1")
    fun testMergeLocations_guardsInvalidIdsAndDbFailures_andPropagatesCancellation() = runBlocking {
        val loc1 = KnownLocationItem(1L, "A", 500.0, 200, LatLng(48.1, 11.5), 2, false, ElevationSource.LEGACY_RAW)
        val loc2 = KnownLocationItem(2L, "B", 510.0, 200, LatLng(48.101, 11.501), 3, false, ElevationSource.LEGACY_RAW)
        val invalidLoc = loc1.copy(id = 0L)

        assertFalse(repository.mergeLocations(loc1, loc1))
        assertFalse(repository.mergeLocations(invalidLoc, loc2))
        assertFalse(repository.mergeLocations(loc1, invalidLoc))
        verify(exactly = 0) {
            mockDbManager.mergeLocations(any(), any(), any(), any(), any(), any(), any(), any(), any())
        }

        every {
            mockDbManager.mergeLocations(any(), any(), any(), any(), any(), any(), any(), any(), any())
        } throws IllegalStateException("SQLite busy")
        assertFalse(repository.mergeLocations(loc1, loc2))

        every {
            mockDbManager.mergeLocations(any(), any(), any(), any(), any(), any(), any(), any(), any())
        } throws CancellationException("cancelled")
        try {
            repository.mergeLocations(loc1, loc2)
            fail("Expected CancellationException to propagate from mergeLocations")
        } catch (_: CancellationException) {
            // Expected
        }

        every {
            mockDbManager.mergeLocations(any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns Unit
        assertTrue(repository.mergeLocations(loc1, loc2))

        every { mockDbManager.allLocations } throws CancellationException("heal cancelled")
        try {
            repository.healLegacyNames()
            fail("Expected CancellationException to propagate from healLegacyNames")
        } catch (_: CancellationException) {
            // Expected
        }
    }

    @Test
    fun testReconcileHitCounts_passesBothStartsAndRoutes_andSkipsPruningWhenEitherDbUnavailableOrThrows() = runBlocking {
        val mockSummariesDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
        val mockRoutesDb = mockk<RoutesDatabaseManager>(relaxed = true)
        val starts = listOf(LatLng(48.1, 11.5))
        val routeStarts = listOf(LatLng(48.2, 11.6))
        every { mockSummariesDb.allWorkoutStartLocations } returns starts
        every { mockRoutesDb.getAllRouteStartLocations() } returns routeStarts
        every { mockDbManager.reconcileHitCountsWithWorkoutSummaries(starts, routeStarts) } returns 1
        every { mockDbManager.allLocations } returns emptyList()

        val repo = KnownLocationsRepository(
            context = mockContext,
            databaseManager = mockDbManager,
            elevationService = mockElevationService,
            dbDispatcher = testDispatcher,
            workoutSummariesDatabaseManager = mockSummariesDb,
            routesDatabaseManager = mockRoutesDb
        )
        try {
            withContext(testDispatcher) {}
            verify(exactly = 1) {
                mockDbManager.reconcileHitCountsWithWorkoutSummaries(starts, routeStarts)
            }

            // Fail-safe guard (AC-6): RoutesDatabaseManager throws -> must NOT call 2-arg pruning method
            every { mockRoutesDb.getAllRouteStartLocations() } throws IllegalStateException("routes db corrupt")
            every { mockDbManager.reconcileHitCountsWithWorkoutSummaries(starts) } returns 0
            repo.reconcileHitCounts()
            verify(exactly = 1) {
                mockDbManager.reconcileHitCountsWithWorkoutSummaries(starts)
            }
            verify(exactly = 1) {
                mockDbManager.reconcileHitCountsWithWorkoutSummaries(starts, any())
            }

            // Fail-safe guard (AC-6): WorkoutSummariesDatabaseManager throws -> 0 updates & 0 prunes
            every { mockSummariesDb.allWorkoutStartLocations } throws IllegalStateException("summaries locked")
            assertEquals(0, repo.reconcileHitCounts())
            verify(exactly = 1) {
                mockDbManager.reconcileHitCountsWithWorkoutSummaries(starts)
            }
        } finally {
            repo.cancelScopeForTesting()
        }
    }

    @Test
    fun testAddLocationAndManualCalibration_initializeAtZeroAndReconcileImmediately() = runBlocking {
        val mockSummariesDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
        val mockRoutesDb = mockk<RoutesDatabaseManager>(relaxed = true)
        every { mockSummariesDb.allWorkoutStartLocations } returns emptyList()
        every { mockRoutesDb.getAllRouteStartLocations() } returns emptyList()
        every { mockDbManager.reconcileHitCountsWithWorkoutSummaries(any(), any()) } returns 0
        every { mockDbManager.reconcileHitCountsWithWorkoutSummaries(any()) } returns 0

        val createdZero = KnownLocationsDatabaseManager.MyLocation(
            77L, 48.137, 11.576, "Manual Spot", 520.0, 200, 0, true, ElevationSource.MANUAL_USER
        )
        every {
            mockDbManager.addNewLocation("Manual Spot", 520.0, 200, 48.137, 11.576, any(), true, ElevationSource.MANUAL_USER, 0)
        } returns createdZero
        every { mockDbManager.allLocations } returns listOf(createdZero)

        val repo = KnownLocationsRepository(
            context = mockContext,
            databaseManager = mockDbManager,
            elevationService = mockElevationService,
            dbDispatcher = testDispatcher,
            workoutSummariesDatabaseManager = mockSummariesDb,
            routesDatabaseManager = mockRoutesDb
        )
        try {
            withContext(testDispatcher) {}
            val added = repo.addLocation(
                name = "Manual Spot",
                altitude = 520.0,
                radius = 200,
                latLng = LatLng(48.137, 11.576)
            )
            assertNotNull(added)
            assertEquals(0, added!!.hitCount)
            verify(exactly = 1) {
                mockDbManager.addNewLocation("Manual Spot", 520.0, 200, 48.137, 11.576, any(), true, ElevationSource.MANUAL_USER, 0)
            }

            // Cockpit manual calibration upsert reconciles immediately without pruning
            every {
                mockDbManager.upsertLocationByGeofence(LatLng(48.137, 11.576), 525.0, "Manual Spot", any(), ElevationSource.MANUAL_USER, true)
            } returns createdZero
            every { mockDbManager.getMyLocation(77L) } returns createdZero
            val upserted = repo.upsertLocationByGeofence(
                latLng = LatLng(48.137, 11.576),
                altitude = 525.0,
                name = "Manual Spot",
                extremaType = com.atrainingtracker.trainingtracker.database.ExtremaType.START,
                source = ElevationSource.MANUAL_USER,
                isLocked = true
            )
            assertNotNull(upserted)
            assertEquals(0, upserted!!.hitCount)
        } finally {
            repo.cancelScopeForTesting()
        }
    }
}
