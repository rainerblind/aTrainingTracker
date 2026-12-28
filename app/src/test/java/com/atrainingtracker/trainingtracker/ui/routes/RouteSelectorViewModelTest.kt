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

import android.location.Location
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.routes.RouteAutoDetector
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * Unit tests verifying RouteSelectorViewModel behavior (REQ-MAP-024 / TST-MAP-026 / ATT-1835).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RouteSelectorViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var mockRepository: RoutesRepository
    private lateinit var autoDetector: RouteAutoDetector
    private lateinit var mockTuningDataStore: TuningPreferencesDataStore
    private val allRoutesFlow = MutableStateFlow<List<RouteWithPath>>(emptyList())
    private val activeNavigatedRouteIdFlow = MutableStateFlow<Long?>(null)
    private val tuningConfigFlow = MutableStateFlow(TuningConfig())

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0

        mockRepository = mockk(relaxed = true)
        every { mockRepository.allRoutes } returns allRoutesFlow
        every { mockRepository.activeNavigatedRouteId } returns activeNavigatedRouteIdFlow

        mockTuningDataStore = mockk(relaxed = true)
        every { mockTuningDataStore.tuningConfigFlow } returns tuningConfigFlow

        autoDetector = RouteAutoDetector()
    }

    @After
    fun tearDown() {
        unmockkAll()
        Dispatchers.resetMain()
    }

    private fun sampleRoutes(): List<RouteWithPath> {
        return listOf(
            RouteWithPath(
                summary = RouteSummary(
                    id = 1L,
                    externalId = "ext_1",
                    name = "Short Trail",
                    description = "Nice short trail",
                    isSelected = false,
                    distance = 2000.0,
                    elevationGain = 20.0,
                    bSportType = BSportType.RUN,
                    source = RouteSource.LOCAL_GPX,
                    syncedAt = 1000L
                ),
                path = listOf(
                    PathPoint(0.0, LatLng(48.137, 11.576), 500.0),
                    PathPoint(100.0, LatLng(48.138, 11.577), 505.0)
                )
            ),
            RouteWithPath(
                summary = RouteSummary(
                    id = 2L,
                    externalId = "ext_2",
                    name = "Long Mountain Pass",
                    description = "Hard mountain pass",
                    isSelected = false,
                    distance = 25000.0,
                    elevationGain = 800.0,
                    bSportType = BSportType.BIKE,
                    source = RouteSource.STRAVA,
                    syncedAt = 5000L
                ),
                path = listOf(
                    PathPoint(0.0, LatLng(48.200, 11.600), 600.0),
                    PathPoint(500.0, LatLng(48.300, 11.700), 750.0)
                )
            )
        )
    }

    @Test
    fun testInitialStateLoadsRoutesAndObservesActiveRoute() = runTest {
        allRoutesFlow.value = sampleRoutes()
        val viewModel = RouteSelectorViewModel(mockRepository, autoDetector, mockTuningDataStore, SharingStarted.Eagerly, testDispatcher)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("Initial routes should be empty when location is null", 0, state.routes.size)
        assertEquals("Total route count should reflect all imported routes", 2, state.totalRouteCount)
        assertNull(state.activeRoute)
        assertNull(state.autoDetectedCandidate)
    }

    @Test
    fun testSelectRouteDelegatesToRepository() = runTest {
        allRoutesFlow.value = sampleRoutes()
        val viewModel = RouteSelectorViewModel(mockRepository, autoDetector, mockTuningDataStore, SharingStarted.Eagerly, testDispatcher)
        advanceUntilIdle()

        viewModel.selectRoute(1L)
        verify { mockRepository.setActiveNavigatedRoute(1L) }
    }

    @Test
    fun testStopRouteClearsActiveNavigation() = runTest {
        allRoutesFlow.value = sampleRoutes()
        val viewModel = RouteSelectorViewModel(mockRepository, autoDetector, mockTuningDataStore, SharingStarted.Eagerly, testDispatcher)
        advanceUntilIdle()

        viewModel.stopRoute()
        verify { mockRepository.setActiveNavigatedRoute(null) }
    }

    @Test
    fun testClearRouteClearsActiveNavigation() = runTest {
        allRoutesFlow.value = sampleRoutes()
        val viewModel = RouteSelectorViewModel(mockRepository, autoDetector, mockTuningDataStore, SharingStarted.Eagerly, testDispatcher)
        advanceUntilIdle()

        viewModel.clearRoute()
        verify { mockRepository.setActiveNavigatedRoute(null) }
    }

    @Test
    fun testInitialStateHasEmptyFilteredRoutesWhenLocationIsNull() = runTest {
        allRoutesFlow.value = sampleRoutes()
        val viewModel = RouteSelectorViewModel(mockRepository, autoDetector, mockTuningDataStore, SharingStarted.Eagerly, testDispatcher)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(0, state.routes.size)
        assertEquals(2, state.totalRouteCount)
    }

    @Test
    fun testLocationChangeTriggersProximityFiltering() = runTest {
        allRoutesFlow.value = sampleRoutes()
        val viewModel = RouteSelectorViewModel(mockRepository, autoDetector, mockTuningDataStore, SharingStarted.Eagerly, testDispatcher)
        advanceUntilIdle()

        // Athlete near Route 1 start point (48.137, 11.576)
        val loc = mockk<Location>(relaxed = true)
        every { loc.latitude } returns 48.13705
        every { loc.longitude } returns 11.57605
        every { loc.bearing } returns 38f
        every { loc.hasBearing() } returns true
        every { loc.speed } returns 4f

        viewModel.onLocationChanged(loc)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        // Route 1 is ~7m away (<= default 1.0 km radius). Route 2 is ~7.2 km away (> 1.0 km radius).
        assertEquals(1, state.routes.size)
        assertEquals(1L, state.routes[0].summary.id)
    }

    @Test
    fun testMultipleRoutesInRadiusSortedByRecencyDescending() = runTest {
        val routeOlder = RouteWithPath(
            summary = RouteSummary(
                id = 10L, externalId = "ext_10", name = "Older", description = "", isSelected = false,
                distance = 5000.0, elevationGain = 50.0, bSportType = BSportType.BIKE,
                source = RouteSource.LOCAL_GPX, syncedAt = 1000L
            ),
            path = listOf(PathPoint(0.0, LatLng(48.1372, 11.5762), 500.0))
        )
        val routeNewer = RouteWithPath(
            summary = RouteSummary(
                id = 20L, externalId = "ext_20", name = "Newer", description = "", isSelected = false,
                distance = 6000.0, elevationGain = 60.0, bSportType = BSportType.BIKE,
                source = RouteSource.LOCAL_GPX, syncedAt = 9000L
            ),
            path = listOf(PathPoint(0.0, LatLng(48.1375, 11.5765), 500.0))
        )
        allRoutesFlow.value = listOf(routeOlder, routeNewer)
        val viewModel = RouteSelectorViewModel(mockRepository, autoDetector, mockTuningDataStore, SharingStarted.Eagerly, testDispatcher)
        advanceUntilIdle()

        val loc = mockk<Location>(relaxed = true)
        every { loc.latitude } returns 48.137
        every { loc.longitude } returns 11.576
        viewModel.onLocationChanged(loc)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(2, state.routes.size)
        assertEquals("Most recently ridden route (syncedAt 9000L) must rank first", 20L, state.routes[0].summary.id)
        assertEquals(10L, state.routes[1].summary.id)
    }

    @Test
    fun testDynamicRadiusPreferenceChangeReFiltersRoutes() = runTest {
        allRoutesFlow.value = sampleRoutes()
        val viewModel = RouteSelectorViewModel(mockRepository, autoDetector, mockTuningDataStore, SharingStarted.Eagerly, testDispatcher)
        advanceUntilIdle()

        val loc = mockk<Location>(relaxed = true)
        every { loc.latitude } returns 48.13705
        every { loc.longitude } returns 11.57605
        viewModel.onLocationChanged(loc)
        advanceUntilIdle()

        // Default radius 1.0 km -> only Route 1
        assertEquals(1, viewModel.uiState.value.routes.size)

        // Expand radius to 10.0 km
        tuningConfigFlow.value = TuningConfig(routeSelectionRadiusKm = 10.0f)
        advanceUntilIdle()

        // Now both Route 1 and Route 2 (~7.2 km away) qualify!
        val expandedState = viewModel.uiState.value
        assertEquals(2, expandedState.routes.size)
        // Sorted by recency: Route 2 (5000L) > Route 1 (1000L)
        assertEquals(2L, expandedState.routes[0].summary.id)
        assertEquals(1L, expandedState.routes[1].summary.id)
    }

    @Test
    fun testLocationUpdateTriggersAutoDetection() = runTest {
        val routes = sampleRoutes()
        allRoutesFlow.value = routes
        val viewModel = RouteSelectorViewModel(mockRepository, autoDetector, mockTuningDataStore, SharingStarted.Eagerly, testDispatcher)
        advanceUntilIdle()

        val loc = mockk<Location>(relaxed = true)
        every { loc.latitude } returns 48.13705
        every { loc.longitude } returns 11.57605
        every { loc.bearing } returns 38f
        every { loc.hasBearing() } returns true
        every { loc.speed } returns 4f

        viewModel.onLocationChanged(loc)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertNotNull("Should detect candidate near start", state.autoDetectedCandidate)
        assertEquals(1L, state.autoDetectedCandidate?.summary?.id)
    }

    @Test
    fun testDismissAutoDetectedCandidateClearsState() = runTest {
        val routes = sampleRoutes()
        allRoutesFlow.value = routes
        val viewModel = RouteSelectorViewModel(mockRepository, autoDetector, mockTuningDataStore, SharingStarted.Eagerly, testDispatcher)
        advanceUntilIdle()

        val loc = mockk<Location>(relaxed = true)
        every { loc.latitude } returns 48.13705
        every { loc.longitude } returns 11.57605
        every { loc.bearing } returns 38f
        every { loc.hasBearing() } returns true
        every { loc.speed } returns 4f

        viewModel.onLocationChanged(loc)
        advanceUntilIdle()

        viewModel.dismissCandidate(1L)
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.autoDetectedCandidate)
    }

    @Test
    fun testActivateAutoDetectedCandidateSetsRoute() = runTest {
        val routes = sampleRoutes()
        allRoutesFlow.value = routes
        val viewModel = RouteSelectorViewModel(mockRepository, autoDetector, mockTuningDataStore, SharingStarted.Eagerly, testDispatcher)
        advanceUntilIdle()

        val loc = mockk<Location>(relaxed = true)
        every { loc.latitude } returns 48.13705
        every { loc.longitude } returns 11.57605
        every { loc.bearing } returns 38f
        every { loc.hasBearing() } returns true
        every { loc.speed } returns 4f

        viewModel.onLocationChanged(loc)
        advanceUntilIdle()

        viewModel.selectRoute(1L)
        advanceUntilIdle()

        verify { mockRepository.setActiveNavigatedRoute(1L) }
        assertNull(viewModel.uiState.value.autoDetectedCandidate)
    }

    @Test
    fun testUiStateExposesTotalRouteCountWithoutFilterTabs() = runTest {
        val fiveRoutes = (1..5).map { id ->
            RouteWithPath(
                summary = RouteSummary(
                    id = id.toLong(),
                    externalId = "ext_$id",
                    name = "Route $id",
                    description = "Description $id",
                    isSelected = false,
                    distance = (id * 1000).toDouble(),
                    elevationGain = 50.0,
                    bSportType = BSportType.BIKE,
                    source = RouteSource.LOCAL_GPX
                ),
                path = emptyList()
            )
        }
        allRoutesFlow.value = fiveRoutes
        val viewModel = RouteSelectorViewModel(mockRepository, autoDetector, mockTuningDataStore, SharingStarted.Eagerly, testDispatcher)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(5, state.totalRouteCount)
        assertEquals(0, state.routes.size)
    }

    @Test
    fun testPreTracking_ranksByStartProximity_andSetsContextEmptyHintRes() = runTest {
        allRoutesFlow.value = sampleRoutes()
        val viewModel = RouteSelectorViewModel(mockRepository, autoDetector, mockTuningDataStore, SharingStarted.Eagerly, testDispatcher)
        advanceUntilIdle()

        // By default, isTrackingActive is false
        assertEquals(false, viewModel.uiState.value.isTrackingActive)
        assertEquals(com.atrainingtracker.R.string.route_no_routes_nearby, viewModel.uiState.value.contextEmptyHintRes)

        // Set location near Route 1 start (48.137154, 11.576124)
        val loc = mockk<Location>(relaxed = true)
        every { loc.latitude } returns 48.137154
        every { loc.longitude } returns 11.576124
        viewModel.onLocationChanged(loc)
        advanceUntilIdle()

        // Within 1km, Route 1 qualifies
        val routes = viewModel.uiState.value.routes
        assertEquals(1, routes.size)
        assertEquals(1L, routes[0].summary.id)
    }

    @Test
    fun testInRide_evaluatesMatchingCorridorRoutes_andSetsContextEmptyHintRes() = runTest {
        allRoutesFlow.value = sampleRoutes()
        val viewModel = RouteSelectorViewModel(mockRepository, autoDetector, mockTuningDataStore, SharingStarted.Eagerly, testDispatcher)
        advanceUntilIdle()

        // Switch to in-ride
        viewModel.setTrackingActive(true)
        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.value.isTrackingActive)
        assertEquals(com.atrainingtracker.R.string.route_no_matching_route_detected, viewModel.uiState.value.contextEmptyHintRes)

        // Location along Route 1 segment (48.138000, 11.577000)
        val loc = mockk<Location>(relaxed = true)
        every { loc.latitude } returns 48.138000
        every { loc.longitude } returns 11.577000
        every { loc.bearing } returns 38f
        every { loc.hasBearing() } returns true
        every { loc.speed } returns 5f
        viewModel.onLocationChanged(loc)
        advanceUntilIdle()

        val routes = viewModel.uiState.value.routes
        assertEquals(1, routes.size)
        assertEquals(1L, routes[0].summary.id)
    }

    @Test
    fun testActiveSportFiltering_preTracking_filtersBikeAndRunRoutes() = runTest {
        val routeRun = RouteWithPath(
            summary = RouteSummary(
                id = 10L, externalId = "r1", name = "Run 1", description = "", isSelected = false,
                distance = 5000.0, elevationGain = 50.0, bSportType = BSportType.RUN,
                source = RouteSource.LOCAL_GPX, syncedAt = 1000L
            ),
            path = listOf(PathPoint(0.0, LatLng(48.137, 11.576), 500.0))
        )
        val routeBike = RouteWithPath(
            summary = RouteSummary(
                id = 20L, externalId = "r2", name = "Bike 1", description = "", isSelected = false,
                distance = 15000.0, elevationGain = 150.0, bSportType = BSportType.BIKE,
                source = RouteSource.LOCAL_GPX, syncedAt = 2000L
            ),
            path = listOf(PathPoint(0.0, LatLng(48.1372, 11.5762), 500.0))
        )
        val routeUnknown = RouteWithPath(
            summary = RouteSummary(
                id = 30L, externalId = "r3", name = "Generic 1", description = "", isSelected = false,
                distance = 8000.0, elevationGain = 80.0, bSportType = BSportType.UNKNOWN,
                source = RouteSource.LOCAL_GPX, syncedAt = 3000L
            ),
            path = listOf(PathPoint(0.0, LatLng(48.1371, 11.5761), 500.0))
        )

        allRoutesFlow.value = listOf(routeRun, routeBike, routeUnknown)
        val viewModel = RouteSelectorViewModel(mockRepository, autoDetector, mockTuningDataStore, SharingStarted.Eagerly, testDispatcher)
        advanceUntilIdle()

        val loc = mockk<Location>(relaxed = true)
        every { loc.latitude } returns 48.137
        every { loc.longitude } returns 11.576
        viewModel.onLocationChanged(loc)
        advanceUntilIdle()

        // 1. Default (UNKNOWN active sport) -> all 3 routes returned
        assertEquals(3, viewModel.uiState.value.routes.size)

        // 2. Select BIKE -> only Bike and Unknown
        viewModel.setActiveSport(BSportType.BIKE)
        advanceUntilIdle()
        val bikeCandidates = viewModel.uiState.value.routes
        assertEquals(2, bikeCandidates.size)
        assertTrue(bikeCandidates.any { it.summary.id == 20L })
        assertTrue(bikeCandidates.any { it.summary.id == 30L })
        assertTrue(bikeCandidates.none { it.summary.id == 10L })

        // 3. Select RUN -> only Run and Unknown
        viewModel.setActiveSport(BSportType.RUN)
        advanceUntilIdle()
        val runCandidates = viewModel.uiState.value.routes
        assertEquals(2, runCandidates.size)
        assertTrue(runCandidates.any { it.summary.id == 10L })
        assertTrue(runCandidates.any { it.summary.id == 30L })
        assertTrue(runCandidates.none { it.summary.id == 20L })

        // 4. Return to UNKNOWN -> all 3
        viewModel.setActiveSport(BSportType.UNKNOWN)
        advanceUntilIdle()
        assertEquals(3, viewModel.uiState.value.routes.size)
    }

    @Test
    fun testActiveSportFiltering_inTracking_evaluatesMatchingRoutesFilteredBySport() = runTest {
        allRoutesFlow.value = sampleRoutes() // Route 1 is RUN, Route 2 is BIKE
        val viewModel = RouteSelectorViewModel(mockRepository, autoDetector, mockTuningDataStore, SharingStarted.Eagerly, testDispatcher)
        advanceUntilIdle()

        viewModel.setTrackingActive(true)
        advanceUntilIdle()

        // Location along Route 1 segment
        val loc = mockk<Location>(relaxed = true)
        every { loc.latitude } returns 48.138000
        every { loc.longitude } returns 11.577000
        every { loc.bearing } returns 38f
        every { loc.hasBearing() } returns true
        every { loc.speed } returns 5f
        viewModel.onLocationChanged(loc)
        advanceUntilIdle()

        // When active sport is BIKE, Route 1 (RUN) is excluded even if geographically matching
        viewModel.setActiveSport(BSportType.BIKE)
        advanceUntilIdle()
        assertEquals(0, viewModel.uiState.value.routes.size)

        // When active sport is RUN, Route 1 (RUN) is included
        viewModel.setActiveSport(BSportType.RUN)
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.routes.size)
        assertEquals(1L, viewModel.uiState.value.routes[0].summary.id)
    }

    @Test
    fun testSelectRoute_bikeRoute_automaticallySynchronizesSportTypeToBike() = runTest {
        allRoutesFlow.value = sampleRoutes() // Route 2 is BIKE
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
        val viewModel = RouteSelectorViewModel(
            routesRepository = mockRepository,
            autoDetector = autoDetector,
            tuningPreferencesDataStore = mockTuningDataStore,
            banalServiceRepository = mockBanalRepo,
            sharingStarted = SharingStarted.Eagerly,
            defaultDispatcher = testDispatcher
        )
        advanceUntilIdle()

        viewModel.selectRoute(2L)

        verify(exactly = 1) { mockRepository.setActiveNavigatedRoute(2L) }
        verify(exactly = 1) { mockBanalRepo.setUserSelectedSportType(BSportType.BIKE) }
    }

    @Test
    fun testSelectRoute_runRoute_automaticallySynchronizesSportTypeToRun() = runTest {
        allRoutesFlow.value = sampleRoutes() // Route 1 is RUN
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
        val viewModel = RouteSelectorViewModel(
            routesRepository = mockRepository,
            autoDetector = autoDetector,
            tuningPreferencesDataStore = mockTuningDataStore,
            banalServiceRepository = mockBanalRepo,
            sharingStarted = SharingStarted.Eagerly,
            defaultDispatcher = testDispatcher
        )
        advanceUntilIdle()

        viewModel.selectRoute(1L)

        verify(exactly = 1) { mockRepository.setActiveNavigatedRoute(1L) }
        verify(exactly = 1) { mockBanalRepo.setUserSelectedSportType(BSportType.RUN) }
    }

    @Test
    fun testSelectRoute_unknownOrConflictRoute_doesNotAlterSportType() = runTest {
        val unknownRoute = RouteWithPath(
            summary = RouteSummary(
                id = 3L,
                externalId = "ext_3",
                name = "Unknown Sport Route",
                description = "Generic route",
                isSelected = false,
                distance = 1000.0,
                elevationGain = 10.0,
                bSportType = BSportType.UNKNOWN,
                source = RouteSource.LOCAL_GPX,
                syncedAt = 2000L
            ),
            path = emptyList()
        )
        val conflictRoute = RouteWithPath(
            summary = RouteSummary(
                id = 4L,
                externalId = "ext_4",
                name = "Conflict Sport Route",
                description = "Mixed sport route",
                isSelected = false,
                distance = 1000.0,
                elevationGain = 10.0,
                bSportType = BSportType.CONFLICT,
                source = RouteSource.LOCAL_GPX,
                syncedAt = 2000L
            ),
            path = emptyList()
        )
        allRoutesFlow.value = sampleRoutes() + listOf(unknownRoute, conflictRoute)
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
        val viewModel = RouteSelectorViewModel(
            routesRepository = mockRepository,
            autoDetector = autoDetector,
            tuningPreferencesDataStore = mockTuningDataStore,
            banalServiceRepository = mockBanalRepo,
            sharingStarted = SharingStarted.Eagerly,
            defaultDispatcher = testDispatcher
        )
        advanceUntilIdle()

        viewModel.selectRoute(3L)
        verify(exactly = 1) { mockRepository.setActiveNavigatedRoute(3L) }
        verify(exactly = 0) { mockBanalRepo.setUserSelectedSportType(any()) }

        viewModel.selectRoute(4L)
        verify(exactly = 1) { mockRepository.setActiveNavigatedRoute(4L) }
        verify(exactly = 0) { mockBanalRepo.setUserSelectedSportType(any()) }
    }

    @Test
    fun testStopRoute_and_clearRoute_doesNotAlterSportType() = runTest {
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
        val viewModel = RouteSelectorViewModel(
            routesRepository = mockRepository,
            autoDetector = autoDetector,
            tuningPreferencesDataStore = mockTuningDataStore,
            banalServiceRepository = mockBanalRepo,
            sharingStarted = SharingStarted.Eagerly,
            defaultDispatcher = testDispatcher
        )

        viewModel.stopRoute()
        verify(exactly = 1) { mockRepository.setActiveNavigatedRoute(null) }
        verify(exactly = 0) { mockBanalRepo.setUserSelectedSportType(any()) }

        viewModel.clearRoute()
        verify(exactly = 2) { mockRepository.setActiveNavigatedRoute(null) }
        verify(exactly = 0) { mockBanalRepo.setUserSelectedSportType(any()) }
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-TRK-104.4")
    fun selectRoute_preservesExplicitDetailedSportAndAllowsBaseRefinement_tstTrk104_4() = runTest {
        allRoutesFlow.value = sampleRoutes() // Route 1 is RUN, Route 2 is BIKE
        val bSportFlow = MutableStateFlow(BSportType.BIKE)
        val explicitFlow = MutableStateFlow<Long?>(5L) // Explicit MTB under BIKE
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
        every { mockBanalRepo.bSportType } returns bSportFlow
        every { mockBanalRepo.explicitUserSportTypeId } returns explicitFlow

        val viewModel = RouteSelectorViewModel(
            routesRepository = mockRepository,
            autoDetector = autoDetector,
            tuningPreferencesDataStore = mockTuningDataStore,
            banalServiceRepository = mockBanalRepo,
            sharingStarted = SharingStarted.Eagerly,
            defaultDispatcher = testDispatcher
        )
        advanceUntilIdle()

        // Selecting a BIKE route while explicit MTB (BIKE) is locked preserves MTB without clobbering to base-only
        viewModel.selectRoute(2L)
        verify(exactly = 1) { mockRepository.setActiveNavigatedRoute(2L) }
        verify(exactly = 0) { mockBanalRepo.setUserSelectedSportType(any()) }

        // Selecting a RUN route switches base sport to RUN
        viewModel.selectRoute(1L)
        verify(exactly = 1) { mockRepository.setActiveNavigatedRoute(1L) }
        verify(exactly = 1) { mockBanalRepo.setUserSelectedSportType(BSportType.RUN) }
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-MAP-088.1")
    fun uiStateAndOnLocationChanged_executeAutoDetectionOnDefaultDispatcher_tstMap088_1() = runTest(testDispatcher) {
        val evaluateThread = AtomicReference<String?>()
        val evaluateMatchingThread = AtomicReference<String?>()
        val bgExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "att-selector-bg-worker")
        }
        val bgDispatcher = bgExecutor.asCoroutineDispatcher()
        var viewModel: RouteSelectorViewModel? = null
        try {
            allRoutesFlow.value = sampleRoutes()
            val spyDetector = spyk(RouteAutoDetector())
            every { spyDetector.evaluate(any(), any(), any(), any()) } answers {
                evaluateThread.set(Thread.currentThread().name)
                sampleRoutes().first()
            }
            every { spyDetector.evaluateMatchingRoutes(any(), any(), any(), any()) } answers {
                evaluateMatchingThread.set(Thread.currentThread().name)
                listOf(sampleRoutes().first())
            }

            viewModel = RouteSelectorViewModel(
                routesRepository = mockRepository,
                autoDetector = spyDetector,
                tuningPreferencesDataStore = mockTuningDataStore,
                sharingStarted = SharingStarted.Eagerly,
                defaultDispatcher = bgDispatcher
            )
            viewModel.setTrackingActive(true)

            val loc = mockk<Location>(relaxed = true)
            every { loc.latitude } returns 48.13705
            every { loc.longitude } returns 11.57605
            viewModel.onLocationChanged(loc)

            val state = viewModel.uiState.first { it.isTrackingActive && it.routes.isNotEmpty() && it.autoDetectedCandidate != null }
            assertEquals(1L, state.routes.first().summary.id)
            assertEquals(1L, state.autoDetectedCandidate?.summary?.id)
            assertTrue(
                "Expected att-selector-bg-worker thread, was ${evaluateThread.get()}",
                evaluateThread.get()?.startsWith("att-selector-bg-worker") == true
            )
            assertTrue(
                "Expected att-selector-bg-worker thread, was ${evaluateMatchingThread.get()}",
                evaluateMatchingThread.get()?.startsWith("att-selector-bg-worker") == true
            )
        } finally {
            viewModel?.viewModelScope?.cancel()
            bgDispatcher.close()
            bgExecutor.shutdownNow()
        }
    }
}

