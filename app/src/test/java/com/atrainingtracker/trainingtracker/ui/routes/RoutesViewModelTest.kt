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

package com.atrainingtracker.trainingtracker.ui.routes

import com.atrainingtracker.trainingtracker.testing.Tst

import android.app.Application
import android.net.Uri
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import androidx.lifecycle.viewModelScope
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.monetization.ProFeatureManager
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.routes.GpxRouteImporter
import com.atrainingtracker.trainingtracker.routes.RouteImportResult
import com.atrainingtracker.trainingtracker.segments.SegmentsRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import android.util.Log
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.unmockkStatic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * Unit tests verifying batch GPX route importing contracts in [RoutesViewModel]
 * (REQ-MAP-053, TST-MAP-055).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RoutesViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val mockApplication = mockk<Application>(relaxed = true)
    private val mockRoutesRepo = mockk<RoutesRepository>(relaxed = true)
    private val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
    private val mockSegmentsRepo = mockk<SegmentsRepository>(relaxed = true)
    private val mockImporter = mockk<GpxRouteImporter>(relaxed = true)
    private val mockTuningDataStore = mockk<TuningPreferencesDataStore>(relaxed = true)
    private val mockSettingsDataStore = mockk<SettingsDataStore>(relaxed = true)
    private val mockProFeatureManager = mockk<ProFeatureManager>(relaxed = true)

    private var activeViewModel: RoutesViewModel? = null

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
        every { Log.e(any<String>(), any<String>(), any()) } returns 0
        every { Log.isLoggable(any<String>(), any<Int>()) } returns false

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getStravaAccessToken() } returns null

        mockkObject(RoutesRepository.Companion)
        mockkObject(BANALServiceRepository.Companion)
        mockkObject(SegmentsRepository.Companion)

        every { RoutesRepository.getInstance(any()) } returns mockRoutesRepo
        every { BANALServiceRepository.getInstance(any()) } returns mockBanalRepo
        every { SegmentsRepository.getInstance(any()) } returns mockSegmentsRepo

        every { mockRoutesRepo.allRoutes } returns MutableStateFlow(emptyList())
        every { mockRoutesRepo.activeNavigatedRouteId } returns MutableStateFlow(null)
        every { mockBanalRepo.currentLocation } returns MutableStateFlow(null)
        every { mockSegmentsRepo.allSegmentsWithPath } returns MutableStateFlow(emptyList())
        val mockPrefManager = mockk<MyPreferenceManager>(relaxed = true)
        every { mockPrefManager.routeFilterCriteriaFlow } returns MutableStateFlow(RouteFilterCriteria())
        MyPreferenceManager.setInstanceForTesting(mockPrefManager)

        every { mockTuningDataStore.tuningConfigFlow } returns MutableStateFlow(TuningConfig())
        TuningPreferencesDataStore.setInstanceForTesting(mockTuningDataStore)
        SettingsDataStore.setInstanceForTesting(mockSettingsDataStore)
        ProFeatureManager.setInstanceForTesting(mockProFeatureManager)
    }

    private fun createViewModel(): RoutesViewModel {
        return RoutesViewModel(
            application = mockApplication,
            routesRepository = mockRoutesRepo,
            banalServiceRepository = mockBanalRepo,
            segmentsRepository = mockSegmentsRepo,
            gpxRouteImporter = mockImporter,
            defaultDispatcher = testDispatcher
        ).also { activeViewModel = it }
    }

    @After
    fun tearDown() {
        try {
            activeViewModel?.viewModelScope?.cancel()
            activeViewModel = null
            ArchTaskExecutor.getInstance().setDelegate(null)
        } finally {
            MyPreferenceManager.setInstanceForTesting(null)
            TuningPreferencesDataStore.setInstanceForTesting(null)
            SettingsDataStore.setInstanceForTesting(null)
            ProFeatureManager.setInstanceForTesting(null)
            Dispatchers.resetMain()
            unmockkStatic(Log::class)
            unmockkAll()
        }
    }

    private fun createRouteData(idStr: String): RouteImportResult {
        val summary = RouteSummary(
            id = 0,
            externalId = "$idStr.gpx",
            name = "Route $idStr",
            description = "Imported route $idStr",
            isSelected = false,
            distance = 5000.0,
            elevationGain = 100.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX
        )
        val points = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 500.0)
        )
        return RouteImportResult(summary = summary, pathPoints = points, waypoints = emptyList())
    }

    @Tst("TST-GEO-003", "TST-MAP-055", "TST-MAP-056.1")
    @Test
    fun testBatchImport_allValidFiles_TST_MAP_055_1() = runTest(testDispatcher) {
        val uri1 = mockk<Uri>()
        val uri2 = mockk<Uri>()
        val uri3 = mockk<Uri>()

        val route1 = createRouteData("1")
        val route2 = createRouteData("2")
        val route3 = createRouteData("3")

        coEvery { mockImporter.importRouteFromGpx(uri1) } returns Result.success(route1)
        coEvery { mockImporter.importRouteFromGpx(uri2) } returns Result.success(route2)
        coEvery { mockImporter.importRouteFromGpx(uri3) } returns Result.success(route3)
        coEvery { mockRoutesRepo.insertRoute(any(), any(), any()) } returns 1L

        val viewModel = createViewModel()
        viewModel.importRoutesBatch(listOf(uri1, uri2, uri3))
        advanceUntilIdle()

        coVerify(exactly = 1) { mockRoutesRepo.insertRoute(route1.summary, route1.pathPoints, route1.waypoints) }
        coVerify(exactly = 1) { mockRoutesRepo.insertRoute(route2.summary, route2.pathPoints, route2.waypoints) }
        coVerify(exactly = 1) { mockRoutesRepo.insertRoute(route3.summary, route3.pathPoints, route3.waypoints) }

        assertNull(viewModel.batchImportProgress.value)
        assertEquals(
            BatchImportResult(importedCount = 3, failedCount = 0, totalCount = 3),
            viewModel.batchImportResult.value
        )
    }

    @Test
    fun testBatchImport_partialFailure_TST_MAP_055_2() = runTest(testDispatcher) {
        val uri1 = mockk<Uri>()
        val uri2 = mockk<Uri>()
        val uri3 = mockk<Uri>()

        val route1 = createRouteData("1")
        val route3 = createRouteData("3")

        coEvery { mockImporter.importRouteFromGpx(uri1) } returns Result.success(route1)
        coEvery { mockImporter.importRouteFromGpx(uri2) } returns Result.failure(Exception("Corrupt XML"))
        coEvery { mockImporter.importRouteFromGpx(uri3) } returns Result.success(route3)
        coEvery { mockRoutesRepo.insertRoute(any(), any(), any()) } returns 1L

        val viewModel = createViewModel()
        viewModel.importRoutesBatch(listOf(uri1, uri2, uri3))
        advanceUntilIdle()

        coVerify(exactly = 1) { mockRoutesRepo.insertRoute(route1.summary, route1.pathPoints, route1.waypoints) }
        coVerify(exactly = 0) { mockRoutesRepo.insertRoute(match { it.externalId == "2.gpx" }, any(), any()) }
        coVerify(exactly = 1) { mockRoutesRepo.insertRoute(route3.summary, route3.pathPoints, route3.waypoints) }

        assertNull(viewModel.batchImportProgress.value)
        assertEquals(
            BatchImportResult(importedCount = 2, failedCount = 1, totalCount = 3),
            viewModel.batchImportResult.value
        )
    }

    @Test
    fun testBatchImport_allFilesFailed_TST_MAP_055_3() = runTest(testDispatcher) {
        val uri1 = mockk<Uri>()
        val uri2 = mockk<Uri>()
        val uri3 = mockk<Uri>()

        coEvery { mockImporter.importRouteFromGpx(uri1) } returns Result.failure(Exception("Error 1"))
        coEvery { mockImporter.importRouteFromGpx(uri2) } returns Result.failure(Exception("Error 2"))
        coEvery { mockImporter.importRouteFromGpx(uri3) } returns Result.failure(Exception("Error 3"))

        val viewModel = createViewModel()
        viewModel.importRoutesBatch(listOf(uri1, uri2, uri3))
        advanceUntilIdle()

        coVerify(exactly = 0) { mockRoutesRepo.insertRoute(any(), any(), any()) }

        assertNull(viewModel.batchImportProgress.value)
        assertEquals(
            BatchImportResult(importedCount = 0, failedCount = 3, totalCount = 3),
            viewModel.batchImportResult.value
        )
    }

    @Test
    fun testBatchImport_emptyUriList_TST_MAP_055_4() = runTest(testDispatcher) {
        val viewModel = createViewModel()
        viewModel.importRoutesBatch(emptyList())
        advanceUntilIdle()

        coVerify(exactly = 0) { mockImporter.importRouteFromGpx(any()) }
        coVerify(exactly = 0) { mockRoutesRepo.insertRoute(any(), any(), any()) }
        assertNull(viewModel.batchImportProgress.value)
        assertNull(viewModel.batchImportResult.value)
    }

    @Test
    fun testBatchImport_clearBatchImportResult_TST_MAP_055_5() = runTest(testDispatcher) {
        val uri1 = mockk<Uri>()
        val route1 = createRouteData("1")
        coEvery { mockImporter.importRouteFromGpx(uri1) } returns Result.success(route1)
        coEvery { mockRoutesRepo.insertRoute(any(), any(), any()) } returns 1L

        val viewModel = createViewModel()
        viewModel.importRoutesBatch(listOf(uri1))
        advanceUntilIdle()

        assertEquals(
            BatchImportResult(importedCount = 1, failedCount = 0, totalCount = 1),
            viewModel.batchImportResult.value
        )

        viewModel.clearBatchImportResult()
        assertNull(viewModel.batchImportResult.value)
    }

    /**
     * Verifies that [RoutesViewModel.importRoutesBatch] overrides the parsed sport type
     * when a specific [BSportType] is provided, and preserves the original parsed sport
     * type when [BSportType.UNKNOWN] is passed or defaulted (REQ-MAP-053.3, TST-MAP-056.1).
     */
    @Test
    fun testBatchImport_withSportTypeOverride_TST_MAP_056_1() = runTest(testDispatcher) {
        val uri1 = mockk<Uri>()
        val uri2 = mockk<Uri>()
        val uri3 = mockk<Uri>()
        val uri4 = mockk<Uri>()

        val baseSummary = RouteSummary(
            id = 0,
            externalId = "test.gpx",
            name = "Test Route",
            description = "Test Description",
            isSelected = false,
            distance = 5000.0,
            elevationGain = 100.0,
            bSportType = BSportType.UNKNOWN,
            source = RouteSource.LOCAL_GPX
        )
        val route1 = RouteImportResult(summary = baseSummary.copy(externalId = "1.gpx"), pathPoints = emptyList(), waypoints = emptyList())
        val route2 = RouteImportResult(summary = baseSummary.copy(externalId = "2.gpx"), pathPoints = emptyList(), waypoints = emptyList())
        val route3 = RouteImportResult(summary = baseSummary.copy(externalId = "3.gpx"), pathPoints = emptyList(), waypoints = emptyList())
        val route4 = RouteImportResult(summary = baseSummary.copy(externalId = "4.gpx"), pathPoints = emptyList(), waypoints = emptyList())

        coEvery { mockImporter.importRouteFromGpx(uri1) } returns Result.success(route1)
        coEvery { mockImporter.importRouteFromGpx(uri2) } returns Result.success(route2)
        coEvery { mockImporter.importRouteFromGpx(uri3) } returns Result.success(route3)
        coEvery { mockImporter.importRouteFromGpx(uri4) } returns Result.success(route4)
        coEvery { mockRoutesRepo.insertRoute(any(), any(), any()) } returns 1L

        val viewModel = createViewModel()

        // 1. Override with BSportType.BIKE
        viewModel.importRoutesBatch(listOf(uri1, uri2), sportType = BSportType.BIKE)
        advanceUntilIdle()

        coVerify(exactly = 1) { mockRoutesRepo.insertRoute(match { it.externalId == "1.gpx" && it.bSportType == BSportType.BIKE }, any(), any()) }
        coVerify(exactly = 1) { mockRoutesRepo.insertRoute(match { it.externalId == "2.gpx" && it.bSportType == BSportType.BIKE }, any(), any()) }

        // 2. Override with BSportType.RUN
        viewModel.importRoutesBatch(listOf(uri3), sportType = BSportType.RUN)
        advanceUntilIdle()

        coVerify(exactly = 1) { mockRoutesRepo.insertRoute(match { it.externalId == "3.gpx" && it.bSportType == BSportType.RUN }, any(), any()) }

        // 3. Default fallback with BSportType.UNKNOWN (no override)
        viewModel.importRoutesBatch(listOf(uri4))
        advanceUntilIdle()

        coVerify(exactly = 1) { mockRoutesRepo.insertRoute(match { it.externalId == "4.gpx" && it.bSportType == BSportType.UNKNOWN }, any(), any()) }
    }

    /**
     * TST-GEO-003 (ATT-8133): Verifies RoutesViewModel.updateRoute relies on in-place _allRoutes
     * patching in RoutesRepository.updateRouteSummary without triggering a redundant refreshRoutes()
     * full route_points reload from SQLite.
     */
    @Test
    fun testUpdateRoute_updatesSummaryWithoutTriggeringRefreshRoutes_TST_GEO_003() = runTest(testDispatcher) {
        val summary = RouteSummary(
            id = 7L,
            externalId = "ext-7",
            name = "Renamed Alpine Loop",
            description = "Updated description",
            isSelected = false,
            distance = 12000.0,
            elevationGain = 300.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX,
            clusterId = 10L
        )
        coEvery { mockRoutesRepo.updateRouteSummary(summary) } returns Unit

        val viewModel = createViewModel()
        viewModel.updateRoute(summary)
        advanceUntilIdle()

        coVerify(exactly = 1) { mockRoutesRepo.updateRouteSummary(summary) }
        io.mockk.verify(exactly = 0) { mockRoutesRepo.refreshRoutes() }
    }

    @Tst("TST-MAP-088.1")
    @Test
    fun testRoutesFlow_offloadsSortingAndFilteringToDefaultDispatcher_tstMap088_1() = runTest(testDispatcher) {
        val workerThreadName = AtomicReference<String?>()
        val bgExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "att-routes-bg-worker")
        }
        val bgDispatcher = bgExecutor.asCoroutineDispatcher()
        try {
            val allRoutes = MutableStateFlow(
                listOf(
                    com.atrainingtracker.trainingtracker.database.RouteWithPath(
                        summary = createRouteData("b").summary.copy(id = 1L, name = "Beta"),
                        path = emptyList()
                    ),
                    com.atrainingtracker.trainingtracker.database.RouteWithPath(
                        summary = createRouteData("a").summary.copy(id = 2L, name = "Alpha"),
                        path = emptyList()
                    )
                )
            )
            val mockPref = mockk<MyPreferenceManager>(relaxed = true)
            every { mockPref.routeFilterCriteriaFlow } returns MutableStateFlow(
                RouteFilterCriteria(query = "a")
            )
            MyPreferenceManager.setInstanceForTesting(mockPref)
            every { mockRoutesRepo.allRoutes } returns allRoutes

            val spyCriteria = RouteFilterCriteria(query = "")
            every { mockPref.routeFilterCriteriaFlow } returns MutableStateFlow(spyCriteria)
            val routeA = com.atrainingtracker.trainingtracker.database.RouteWithPath(
                summary = createRouteData("a").summary.copy(id = 2L, name = "Alpha"),
                path = listOf(PathPoint(0.0, LatLng(48.0, 11.0), 500.0))
            )
            val routeB = com.atrainingtracker.trainingtracker.database.RouteWithPath(
                summary = createRouteData("b").summary.copy(id = 1L, name = "Beta"),
                path = listOf(PathPoint(0.0, LatLng(48.1, 11.1), 500.0))
            )
            val trackingList = object : AbstractList<com.atrainingtracker.trainingtracker.database.RouteWithPath>() {
                private val delegate = listOf(routeB, routeA)
                override val size: Int get() = delegate.size
                override fun get(index: Int): com.atrainingtracker.trainingtracker.database.RouteWithPath {
                    workerThreadName.set(Thread.currentThread().name)
                    return delegate[index]
                }
            }
            allRoutes.value = trackingList

            val vm = RoutesViewModel(
                application = mockApplication,
                routesRepository = mockRoutesRepo,
                banalServiceRepository = mockBanalRepo,
                segmentsRepository = mockSegmentsRepo,
                gpxRouteImporter = mockImporter,
                defaultDispatcher = bgDispatcher
            ).also { activeViewModel = it }
            vm.setSortOrder(RouteSortOrder.NAME)

            val sorted = vm.routes.first { it.size == 2 }
            assertEquals(listOf("Alpha", "Beta"), sorted.map { it.summary.name })
            assertTrue(
                "Expected att-routes-bg-worker thread, was ${workerThreadName.get()}",
                workerThreadName.get()?.startsWith("att-routes-bg-worker") == true
            )
        } finally {
            activeViewModel?.viewModelScope?.cancel()
            bgDispatcher.close()
            bgExecutor.shutdownNow()
        }
    }

    @Tst("TST-MAP-088.4")
    @Test
    fun testSyncStravaRoutes_reentrancyGuardBooleanResultAndCancellation_tstMap088_4() = runTest(testDispatcher) {
        val syncGate = CompletableDeferred<Boolean>()
        coEvery { mockRoutesRepo.syncRoutesFromStrava() } coAnswers { syncGate.await() }

        val vm = createViewModel()
        vm.syncStravaRoutes()
        vm.syncStravaRoutes() // concurrent call must be ignored
        assertTrue(vm.isSyncingStrava.value)

        syncGate.complete(false)
        advanceUntilIdle()
        coVerify(exactly = 1) { mockRoutesRepo.syncRoutesFromStrava() }
        assertFalse(vm.isSyncingStrava.value)
        assertEquals(false, vm.syncStravaStatus.value)

        vm.resetSyncStravaStatus()
        coEvery { mockRoutesRepo.syncRoutesFromStrava() } throws CancellationException("cancelled")
        vm.syncStravaRoutes()
        advanceUntilIdle()
        assertFalse(vm.isSyncingStrava.value)
        assertNull(vm.syncStravaStatus.value)
    }

    @Tst("TST-MAP-088.4")
    @Test
    fun testBatchImport_cancellationMinusOneAndProgressResetBeforeResult_tstMap088_4() = runTest(testDispatcher) {
        val uri1 = mockk<Uri>()
        val uri2 = mockk<Uri>()
        val route1 = createRouteData("1")
        coEvery { mockImporter.importRouteFromGpx(uri1) } returns Result.success(route1)
        coEvery { mockImporter.importRouteFromGpx(uri2) } returns Result.success(createRouteData("2"))
        coEvery { mockRoutesRepo.insertRoute(any(), any(), any()) } returnsMany listOf(10L, -1L)

        val vm = createViewModel()
        var progressWhenResultEmitted: BatchImportProgress? = BatchImportProgress(99, 99)
        val collector = backgroundScope.launch(testDispatcher) {
            vm.batchImportResult.collect { result ->
                if (result != null) {
                    progressWhenResultEmitted = vm.batchImportProgress.value
                }
            }
        }
        vm.importRoutesBatch(listOf(uri1, uri2))
        advanceUntilIdle()
        collector.cancel()

        assertNull("Progress must be null before batchImportResult emits (Rule 74)", progressWhenResultEmitted)
        assertEquals(BatchImportResult(importedCount = 1, failedCount = 1, totalCount = 2), vm.batchImportResult.value)

        // Result.failure(CancellationException) must rethrow without emitting BatchImportResult and still clear progress
        vm.clearBatchImportResult()
        coEvery { mockImporter.importRouteFromGpx(uri1) } returns Result.failure(CancellationException("aborted"))
        vm.importRoutesBatch(listOf(uri1))
        advanceUntilIdle()
        assertNull(vm.batchImportProgress.value)
        assertNull(vm.batchImportResult.value)

        // Transactional Select-All delegates once to repository.setRoutesSelected
        coEvery { mockRoutesRepo.setRoutesSelected(any(), any()) } returns Unit
        vm.setRoutesSelected(listOf(1L, 2L, 3L), true)
        advanceUntilIdle()
        coVerify(exactly = 1) { mockRoutesRepo.setRoutesSelected(listOf(1L, 2L, 3L), true) }
        coVerify(exactly = 0) { mockRoutesRepo.toggleRouteSelection(any(), any()) }
    }
}
