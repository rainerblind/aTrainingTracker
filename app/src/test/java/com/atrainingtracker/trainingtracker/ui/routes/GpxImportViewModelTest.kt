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

import android.net.Uri
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.routes.GpxRouteImporter
import com.atrainingtracker.trainingtracker.routes.RouteImportResult
import com.atrainingtracker.trainingtracker.routes.RouteWaypoint
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests verifying GpxImportViewModel intent handling, state emissions,
 * and route saving contracts (REQ-MAP-025 / TST-MAP-027).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GpxImportViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var mockImporter: GpxRouteImporter
    private lateinit var mockRepository: RoutesRepository
    private lateinit var viewModel: GpxImportViewModel
    private val testUri = mockk<Uri>()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockImporter = mockk(relaxed = true)
        mockRepository = mockk(relaxed = true)
        viewModel = GpxImportViewModel(mockImporter, mockRepository)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Tst("TST-MAP-027", "TST-MAP-056.2", "TST-MAP-056.3")
    @Test
    fun testInitialState_isLoading() {
        assertTrue(viewModel.uiState is GpxImportViewModel.ImportState.Loading)
    }

    @Test
    fun testHandleIntent_nullUri_emitsError() {
        viewModel.handleIntent(null)
        assertTrue(viewModel.uiState is GpxImportViewModel.ImportState.Error)
        val error = viewModel.uiState as GpxImportViewModel.ImportState.Error
        assertEquals(R.string.gpx_import_error_no_file, error.messageResId)
    }

    @Test
    fun testHandleIntent_validGpx_emitsEditingState() = runTest {
        val summary = RouteSummary(
            id = 0,
            externalId = "test.gpx",
            name = "Test Route",
            description = "Enriched elevation route",
            isSelected = false,
            distance = 5000.0,
            elevationGain = 120.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX
        )
        val points = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 500.0),
            PathPoint(distance = 5000.0, latLng = LatLng(48.05, 11.05), altitude = 620.0)
        )

        coEvery { mockImporter.importRouteFromGpx(testUri) } returns Result.success(RouteImportResult(summary, points))

        viewModel.handleIntent(testUri)
        advanceUntilIdle()

        assertTrue(viewModel.uiState is GpxImportViewModel.ImportState.Editing)
        val editing = viewModel.uiState as GpxImportViewModel.ImportState.Editing
        assertEquals("Test Route", editing.summary.name)
        assertEquals(120.0, editing.summary.elevationGain, 0.001)
        assertEquals(2, editing.points.size)
        assertEquals(500.0, editing.points[0].altitude!!, 0.001)
        assertEquals(620.0, editing.points[1].altitude!!, 0.001)
    }

    @Test
    fun testHandleIntent_parseFailure_emitsError() = runTest {
        coEvery { mockImporter.importRouteFromGpx(testUri) } returns
                Result.failure(Exception("Corrupted GPX XML"))

        viewModel.handleIntent(testUri)
        advanceUntilIdle()

        assertTrue(viewModel.uiState is GpxImportViewModel.ImportState.Error)
        val error = viewModel.uiState as GpxImportViewModel.ImportState.Error
        assertEquals(R.string.gpx_import_error_parse_failed, error.messageResId)
        assertEquals("Corrupted GPX XML", error.detailMessage)
    }

    @Test
    fun testSaveRoute_delegatesToRepository_andEmitsSuccess() = runTest {
        val summary = RouteSummary(
            id = 0,
            externalId = "test.gpx",
            name = "Test Route",
            description = "Enriched elevation route",
            isSelected = false,
            distance = 5000.0,
            elevationGain = 120.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX
        )
        val points = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 500.0)
        )

        coEvery { mockRepository.insertRoute(summary, points, emptyList()) } returns 42L

        viewModel.saveRoute(summary, points)
        advanceUntilIdle()

        coVerify(exactly = 1) { mockRepository.insertRoute(summary, points, emptyList()) }
        assertTrue(viewModel.uiState is GpxImportViewModel.ImportState.Success)
    }

    @Test
    fun testSaveRoute_withWaypoints_delegatesToRepository_andEmitsSuccess() = runTest {
        val summary = RouteSummary(
            id = 0,
            externalId = "jusi.gpx",
            name = "Gipfelkreuz auf dem Jusi",
            description = "Schwäbische Alb",
            isSelected = false,
            distance = 8500.0,
            elevationGain = 320.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX
        )
        val points = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.553, 9.330), altitude = 450.0)
        )
        val waypoints = listOf(
            RouteWaypoint(
                id = 1L,
                routeId = 0L,
                latLng = LatLng(48.5527, 9.3347),
                altitude = 673.0,
                name = "Gipfelkreuz auf dem Jusi",
                type = com.atrainingtracker.trainingtracker.routes.WaypointType.POI_SUMMIT
            )
        )

        coEvery { mockRepository.insertRoute(summary, points, waypoints) } returns 100L

        viewModel.saveRoute(summary, points, waypoints)
        advanceUntilIdle()

        coVerify(exactly = 1) { mockRepository.insertRoute(summary, points, waypoints) }
        assertTrue(viewModel.uiState is GpxImportViewModel.ImportState.Success)
    }

    @Test
    fun testHandleBatchUris_emptyList_emitsError() {
        viewModel.handleBatchUris(emptyList())
        assertTrue(viewModel.uiState is GpxImportViewModel.ImportState.Error)
        val error = viewModel.uiState as GpxImportViewModel.ImportState.Error
        assertEquals(R.string.gpx_import_error_no_files, error.messageResId)
    }

    @Test
    fun testHandleBatchUris_singleUri_delegatesToHandleIntent() = runTest {
        val summary = RouteSummary(
            id = 0,
            externalId = "single.gpx",
            name = "Single Route",
            description = "Single route description",
            isSelected = false,
            distance = 3000.0,
            elevationGain = 50.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX
        )
        val points = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 500.0)
        )
        coEvery { mockImporter.importRouteFromGpx(testUri) } returns Result.success(RouteImportResult(summary, points))

        viewModel.handleBatchUris(listOf(testUri))
        advanceUntilIdle()

        assertTrue(viewModel.uiState is GpxImportViewModel.ImportState.Editing)
    }

    @Test
    fun testHandleBatchUris_multipleValidUris_insertsAllAndEmitsBatchSuccess() = runTest {
        val uri1 = mockk<Uri>()
        val uri2 = mockk<Uri>()
        val summary1 = RouteSummary(id = 0, externalId = "1.gpx", name = "Route 1", description = "Desc 1", isSelected = false, distance = 1000.0, elevationGain = 10.0, bSportType = BSportType.BIKE, source = RouteSource.LOCAL_GPX)
        val summary2 = RouteSummary(id = 0, externalId = "2.gpx", name = "Route 2", description = "Desc 2", isSelected = false, distance = 2000.0, elevationGain = 20.0, bSportType = BSportType.BIKE, source = RouteSource.LOCAL_GPX)
        val points1 = listOf(PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 500.0))
        val points2 = listOf(PathPoint(distance = 0.0, latLng = LatLng(48.1, 11.1), altitude = 510.0))

        coEvery { mockImporter.importRouteFromGpx(uri1) } returns Result.success(RouteImportResult(summary1, points1))
        coEvery { mockImporter.importRouteFromGpx(uri2) } returns Result.success(RouteImportResult(summary2, points2))
        coEvery { mockRepository.insertRoute(any(), any(), any()) } returns 1L

        viewModel.handleBatchUris(listOf(uri1, uri2))
        advanceUntilIdle()

        coVerify(exactly = 1) { mockRepository.insertRoute(summary1, points1, emptyList()) }
        coVerify(exactly = 1) { mockRepository.insertRoute(summary2, points2, emptyList()) }
        assertTrue(viewModel.uiState is GpxImportViewModel.ImportState.BatchSuccess)
        val state = viewModel.uiState as GpxImportViewModel.ImportState.BatchSuccess
        assertEquals(2, state.importedCount)
        assertEquals(0, state.failedCount)
    }

    @Test
    fun testHandleBatchUris_partialFailure_insertsSuccessfulAndReportsFailed() = runTest {
        val uriValid = mockk<Uri>()
        val uriCorrupted = mockk<Uri>()
        val summary = RouteSummary(id = 0, externalId = "valid.gpx", name = "Valid Route", description = "Desc valid", isSelected = false, distance = 1000.0, elevationGain = 10.0, bSportType = BSportType.BIKE, source = RouteSource.LOCAL_GPX)
        val points = listOf(PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 500.0))

        coEvery { mockImporter.importRouteFromGpx(uriValid) } returns Result.success(RouteImportResult(summary, points))
        coEvery { mockImporter.importRouteFromGpx(uriCorrupted) } returns Result.failure(Exception("Bad XML"))
        coEvery { mockRepository.insertRoute(any(), any(), any()) } returns 1L

        viewModel.handleBatchUris(listOf(uriValid, uriCorrupted))
        advanceUntilIdle()

        coVerify(exactly = 1) { mockRepository.insertRoute(summary, points, emptyList()) }
        assertTrue(viewModel.uiState is GpxImportViewModel.ImportState.BatchSuccess)
        val state = viewModel.uiState as GpxImportViewModel.ImportState.BatchSuccess
        assertEquals(1, state.importedCount)
        assertEquals(1, state.failedCount)
    }

    /**
     * Verifies that [GpxImportViewModel.handleBatchUris] applies the specified [sportType]
     * to all imported routes (REQ-MAP-053.5, TST-MAP-056.2).
     */
    @Test
    fun testHandleBatchUris_withSportTypeOverride_TST_MAP_056_2() = runTest {
        val uri1 = mockk<Uri>()
        val uri2 = mockk<Uri>()
        val summary1 = RouteSummary(
            id = 0,
            externalId = "1.gpx",
            name = "Route 1",
            description = "Desc 1",
            isSelected = false,
            distance = 1000.0,
            elevationGain = 10.0,
            bSportType = BSportType.UNKNOWN,
            source = RouteSource.LOCAL_GPX
        )
        val summary2 = RouteSummary(
            id = 0,
            externalId = "2.gpx",
            name = "Route 2",
            description = "Desc 2",
            isSelected = false,
            distance = 2000.0,
            elevationGain = 20.0,
            bSportType = BSportType.UNKNOWN,
            source = RouteSource.LOCAL_GPX
        )
        val points1 = listOf(PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 500.0))
        val points2 = listOf(PathPoint(distance = 0.0, latLng = LatLng(48.1, 11.1), altitude = 510.0))

        coEvery { mockImporter.importRouteFromGpx(uri1) } returns Result.success(RouteImportResult(summary1, points1))
        coEvery { mockImporter.importRouteFromGpx(uri2) } returns Result.success(RouteImportResult(summary2, points2))
        coEvery { mockRepository.insertRoute(any(), any(), any()) } returns 1L

        viewModel.handleBatchUris(listOf(uri1, uri2), sportType = BSportType.RUN)
        advanceUntilIdle()

        coVerify(exactly = 1) {
            mockRepository.insertRoute(
                match { it.externalId == "1.gpx" && it.bSportType == BSportType.RUN },
                points1,
                emptyList()
            )
        }
        coVerify(exactly = 1) {
            mockRepository.insertRoute(
                match { it.externalId == "2.gpx" && it.bSportType == BSportType.RUN },
                points2,
                emptyList()
            )
        }
        assertTrue(viewModel.uiState is GpxImportViewModel.ImportState.BatchSuccess)
        val state = viewModel.uiState as GpxImportViewModel.ImportState.BatchSuccess
        assertEquals(2, state.importedCount)
        assertEquals(0, state.failedCount)
    }

    /**
     * Verifies that [GpxImportViewModel.startIndividualImport] coordinates sequential
     * interactive editing and advances correctly through save and skip actions (REQ-MAP-053.5, TST-MAP-056.3).
     */
    @Test
    fun testStartIndividualImport_sequentialReviewFlow_TST_MAP_056_3() = runTest {
        val uri1 = mockk<Uri>()
        val uri2 = mockk<Uri>()
        val uri3 = mockk<Uri>()

        val summary1 = RouteSummary(id = 0, externalId = "1.gpx", name = "Route 1", description = "", isSelected = false, distance = 1000.0, elevationGain = 10.0, bSportType = BSportType.UNKNOWN, source = RouteSource.LOCAL_GPX)
        val summary2 = RouteSummary(id = 0, externalId = "2.gpx", name = "Route 2", description = "", isSelected = false, distance = 2000.0, elevationGain = 20.0, bSportType = BSportType.UNKNOWN, source = RouteSource.LOCAL_GPX)
        val summary3 = RouteSummary(id = 0, externalId = "3.gpx", name = "Route 3", description = "", isSelected = false, distance = 3000.0, elevationGain = 30.0, bSportType = BSportType.UNKNOWN, source = RouteSource.LOCAL_GPX)

        val points1 = listOf(PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 500.0))
        val points2 = listOf(PathPoint(distance = 0.0, latLng = LatLng(48.1, 11.1), altitude = 510.0))
        val points3 = listOf(PathPoint(distance = 0.0, latLng = LatLng(48.2, 11.2), altitude = 520.0))

        coEvery { mockImporter.importRouteFromGpx(uri1) } returns Result.success(RouteImportResult(summary1, points1))
        coEvery { mockImporter.importRouteFromGpx(uri2) } returns Result.success(RouteImportResult(summary2, points2))
        coEvery { mockImporter.importRouteFromGpx(uri3) } returns Result.success(RouteImportResult(summary3, points3))
        coEvery { mockRepository.insertRoute(any(), any(), any()) } returns 1L

        // 1. Start sequential flow
        viewModel.startIndividualImport(listOf(uri1, uri2, uri3))
        advanceUntilIdle()

        // Assert route 1 loaded
        assertTrue(viewModel.uiState is GpxImportViewModel.ImportState.EditingIndividual)
        val editing1 = viewModel.uiState as GpxImportViewModel.ImportState.EditingIndividual
        assertEquals("Route 1", editing1.summary.name)
        assertEquals(1, editing1.current)
        assertEquals(3, editing1.total)

        // 2. Save route 1 with modified sport type
        val updatedSummary1 = editing1.summary.copy(name = "Route 1 Edited", bSportType = BSportType.BIKE)
        viewModel.saveCurrentIndividualRoute(updatedSummary1)
        advanceUntilIdle()

        // Assert route 2 loaded
        assertTrue(viewModel.uiState is GpxImportViewModel.ImportState.EditingIndividual)
        val editing2 = viewModel.uiState as GpxImportViewModel.ImportState.EditingIndividual
        assertEquals("Route 2", editing2.summary.name)
        assertEquals(2, editing2.current)
        assertEquals(3, editing2.total)

        // 3. Skip route 2
        viewModel.skipCurrentIndividualRoute()
        advanceUntilIdle()

        // Assert route 3 loaded
        assertTrue(viewModel.uiState is GpxImportViewModel.ImportState.EditingIndividual)
        val editing3 = viewModel.uiState as GpxImportViewModel.ImportState.EditingIndividual
        assertEquals("Route 3", editing3.summary.name)
        assertEquals(3, editing3.current)
        assertEquals(3, editing3.total)

        // 4. Save route 3
        val updatedSummary3 = editing3.summary.copy(bSportType = BSportType.RUN)
        viewModel.saveCurrentIndividualRoute(updatedSummary3)
        advanceUntilIdle()

        // Assert terminal state is BatchSuccess with skipped separated from failed
        assertTrue(viewModel.uiState is GpxImportViewModel.ImportState.BatchSuccess)
        val terminalState = viewModel.uiState as GpxImportViewModel.ImportState.BatchSuccess
        assertEquals(2, terminalState.importedCount)
        assertEquals(0, terminalState.failedCount)
        assertEquals(1, terminalState.skippedCount)

        // Verify repository invocations: Route 1 and Route 3 inserted; Route 2 NOT inserted
        coVerify(exactly = 1) { mockRepository.insertRoute(updatedSummary1, points1, emptyList()) }
        coVerify(exactly = 0) { mockRepository.insertRoute(match { it.externalId == "2.gpx" }, any(), any()) }
        coVerify(exactly = 1) { mockRepository.insertRoute(updatedSummary3, points3, emptyList()) }
    }

    @Tst("TST-MAP-088.3")
    @Test
    fun testSaveRouteFailureAndDoubleSubmitAndCancellationAndSkipSeparation_tstMap088_3() = runTest(testDispatcher) {
        val summary = RouteSummary(
            id = 0, externalId = "save.gpx", name = "Save Route", description = "",
            isSelected = false, distance = 1000.0, elevationGain = 10.0,
            bSportType = BSportType.BIKE, source = RouteSource.LOCAL_GPX
        )
        val points = listOf(PathPoint(0.0, LatLng(48.0, 11.0), 500.0))

        // 1. DB exception transitions to localized Error (never stuck in Saving)
        coEvery { mockRepository.insertRoute(summary, points, emptyList()) } throws IllegalStateException("Disk full")
        viewModel.saveRoute(summary, points)
        advanceUntilIdle()
        val dbError = viewModel.uiState as GpxImportViewModel.ImportState.Error
        assertEquals(R.string.route_saved_failed, dbError.messageResId)
        assertEquals("Disk full", dbError.detailMessage)

        // 2. insertRoute returning -1L transitions to localized Error
        coEvery { mockRepository.insertRoute(summary, points, emptyList()) } returns -1L
        viewModel.saveRoute(summary, points)
        advanceUntilIdle()
        val minusOneError = viewModel.uiState as GpxImportViewModel.ImportState.Error
        assertEquals(R.string.route_saved_failed, minusOneError.messageResId)

        // 3. Double-submit guard on saveRoute ignores second tap while Saving
        val saveGate = CompletableDeferred<Long>()
        coEvery { mockRepository.insertRoute(summary, points, emptyList()) } coAnswers { saveGate.await() }
        viewModel.saveRoute(summary, points)
        viewModel.saveRoute(summary, points)
        saveGate.complete(99L)
        advanceUntilIdle()
        assertTrue(viewModel.uiState is GpxImportViewModel.ImportState.Success)
        coVerify(exactly = 3) { mockRepository.insertRoute(summary, points, emptyList()) }

        // 4. handleBatchUris counts -1L as failed and guards double-submit
        val uri1 = mockk<Uri>()
        val uri2 = mockk<Uri>()
        val batchGate = CompletableDeferred<Result<RouteImportResult>>()
        coEvery { mockImporter.importRouteFromGpx(uri1) } coAnswers { batchGate.await() }
        coEvery { mockImporter.importRouteFromGpx(uri2) } returns Result.success(RouteImportResult(summary, points))
        coEvery { mockRepository.insertRoute(any(), any(), any()) } returns -1L
        viewModel.handleBatchUris(listOf(uri1, uri2))
        viewModel.handleBatchUris(listOf(uri1, uri2))
        batchGate.complete(Result.success(RouteImportResult(summary, points)))
        advanceUntilIdle()
        val batchState = viewModel.uiState as GpxImportViewModel.ImportState.BatchSuccess
        assertEquals(0, batchState.importedCount)
        assertEquals(2, batchState.failedCount)
        assertEquals(0, batchState.skippedCount)
        coVerify(exactly = 1) { mockImporter.importRouteFromGpx(uri1) }
    }

    @Tst("TST-MAP-088.3")
    @Test
    fun testCancellationExceptionPropagation_andIndividualMinusOneAndDoubleSubmit_tstMap088_3() = runTest(testDispatcher) {
        val uri1 = mockk<Uri>()
        val uri2 = mockk<Uri>()
        val summary1 = RouteSummary(
            id = 0, externalId = "1.gpx", name = "Route 1", description = "",
            isSelected = false, distance = 1000.0, elevationGain = 10.0,
            bSportType = BSportType.BIKE, source = RouteSource.LOCAL_GPX
        )
        val summary2 = summary1.copy(externalId = "2.gpx", name = "Route 2")
        val points = listOf(PathPoint(0.0, LatLng(48.0, 11.0), 500.0))

        // 1. Result.failure(CancellationException) in handleIntent does NOT transition to Error
        coEvery { mockImporter.importRouteFromGpx(uri1) } returns Result.failure(CancellationException("cancelled"))
        viewModel.handleIntent(uri1)
        advanceUntilIdle()
        assertTrue(viewModel.uiState is GpxImportViewModel.ImportState.Loading)

        // 2. Result.failure(CancellationException) in handleBatchUris does NOT emit BatchSuccess
        coEvery { mockImporter.importRouteFromGpx(uri1) } returns Result.failure(CancellationException("batch cancelled"))
        viewModel.handleBatchUris(listOf(uri1, uri2))
        advanceUntilIdle()
        assertTrue(viewModel.uiState is GpxImportViewModel.ImportState.BatchProgress)

        // 3. Individual flow: -1L insert increments failedCount, double-submit ignored, CancellationException does NOT advance index
        coEvery { mockImporter.importRouteFromGpx(uri1) } returns Result.success(RouteImportResult(summary1, points))
        coEvery { mockImporter.importRouteFromGpx(uri2) } returns Result.success(RouteImportResult(summary2, points))
        val firstSaveGate = CompletableDeferred<Long>()
        coEvery { mockRepository.insertRoute(summary1, points, emptyList()) } coAnswers { firstSaveGate.await() }
        coEvery { mockRepository.insertRoute(summary2, points, emptyList()) } throws CancellationException("save cancelled")

        viewModel.startIndividualImport(listOf(uri1, uri2))
        advanceUntilIdle()
        assertTrue(viewModel.uiState is GpxImportViewModel.ImportState.EditingIndividual)

        // Double-tap save + skip while saving are ignored
        viewModel.saveCurrentIndividualRoute(summary1)
        viewModel.saveCurrentIndividualRoute(summary1)
        viewModel.skipCurrentIndividualRoute()
        firstSaveGate.complete(-1L) // DB returns -1L -> failedCount = 1, advances to route 2
        advanceUntilIdle()

        coVerify(exactly = 1) { mockRepository.insertRoute(summary1, points, emptyList()) }
        val editing2 = viewModel.uiState as GpxImportViewModel.ImportState.EditingIndividual
        assertEquals(2, editing2.current)

        // CancellationException during route 2 save must NOT advance index or emit BatchSuccess
        viewModel.saveCurrentIndividualRoute(summary2)
        advanceUntilIdle()
        assertTrue(viewModel.uiState is GpxImportViewModel.ImportState.Saving)
    }
}

