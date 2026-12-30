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

package com.atrainingtracker.trainingtracker.ui.knownlocations

import android.app.Application
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.google.android.gms.maps.model.LatLng
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import io.mockk.clearAllMocks
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit test suite for streamlined [KnownLocationsViewModel].
 *
 * Traceability:
 * - TST-UI-117.3: updateLocation atomically persists name, altitude, source=MANUAL_USER, is_locked=1.
 * - TST-UI-131.3: updateLocation with radius propagates radius to repository and dismisses edit dialog.
 * - TST-UI-132.4: Streamlined ViewModel retains list sorting, search filtering, and editing.
 * - TST-DAT-011.3: Reactive starts count synchronization and dynamic sorting by actual workout starts.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class KnownLocationsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var mockApplication: Application
    private lateinit var mockRepository: KnownLocationsRepository
    private lateinit var mockClusterRepository: WorkoutClusterRepository
    private lateinit var mockWorkoutRepository: WorkoutRepository
    private val fakeLocationsFlow = MutableStateFlow<List<KnownLocationItem>>(emptyList())
    private val fakeClustersFlow = MutableStateFlow<List<WorkoutCluster>>(emptyList())
    private val fakeWorkoutsFlow = MutableStateFlow<List<WorkoutData>>(emptyList())

    private lateinit var viewModel: KnownLocationsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockApplication = mockk(relaxed = true)
        mockRepository = mockk(relaxed = true)
        mockClusterRepository = mockk(relaxed = true)
        mockWorkoutRepository = mockk(relaxed = true)

        every { mockRepository.locationsFlow } returns fakeLocationsFlow
        every { mockClusterRepository.allClusters } returns fakeClustersFlow
        every { mockWorkoutRepository.allWorkouts } returns fakeWorkoutsFlow

        viewModel = KnownLocationsViewModel(
            application = mockApplication,
            repository = mockRepository,
            initialIsMetric = true,
            clusterRepository = mockClusterRepository,
            workoutRepository = mockWorkoutRepository,
            defaultDispatcher = testDispatcher
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        clearAllMocks()
    }

    @Test
    fun testInitialUiState() = runTest {
        testDispatcher.scheduler.advanceUntilIdle()
        val state = viewModel.uiState.value
        assertTrue(state.isMetric)
        assertEquals("", state.searchQuery)
        assertEquals(5, state.filterCriteria.minStarts)
        assertTrue(state.isFilterActive)
        assertEquals(1, state.activeFilterCount)
        assertTrue(state.locations.isEmpty())
        assertNull(state.selectedLocationForEdit)
    }

    @Test
    fun testFlowCollection_updatesUiStateLocations() = runTest {
        val testLocations = listOf(
            KnownLocationItem(1L, "Olympiazentrum", 515.0, 200, LatLng(48.175, 11.554), 10, true, ElevationSource.MANUAL_USER),
            KnownLocationItem(2L, "Englischer Garten", 505.0, 200, LatLng(48.155, 11.590), 5, false, ElevationSource.INTERNET_DEM)
        )
        fakeLocationsFlow.value = testLocations
        testDispatcher.scheduler.advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(2, state.locations.size)
        assertEquals(2, state.filteredLocations.size)
        assertFalse(state.isLoading)
    }

    @Test
    fun testSearchFiltering_filtersByNameAndCoordinates() = runTest {
        val testLocations = listOf(
            KnownLocationItem(1L, "Olympiazentrum", 515.0, 200, LatLng(48.175, 11.554), 10, true, ElevationSource.MANUAL_USER),
            KnownLocationItem(2L, "Englischer Garten", 505.0, 200, LatLng(48.155, 11.590), 5, false, ElevationSource.INTERNET_DEM)
        )
        fakeLocationsFlow.value = testLocations
        testDispatcher.scheduler.advanceUntilIdle()

        // Filter by name
        viewModel.setSearchQuery("Olymp")
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.filteredLocations.size)
        assertEquals("Olympiazentrum", viewModel.uiState.value.filteredLocations[0].name)

        // Filter by latitude substring
        viewModel.setSearchQuery("48.155")
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.filteredLocations.size)
        assertEquals("Englischer Garten", viewModel.uiState.value.filteredLocations[0].name)

        // Clear filter
        viewModel.setSearchQuery("")
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.filteredLocations.size)
    }

    /**
     * TST-UI-117.3: updateLocation atomically persists name, altitude, source=MANUAL_USER.
     */
    @Test
    fun testUpdateLocation_callsRepositoryAndDismissesDialog() = runTest {
        viewModel.updateLocation(
            id = 1L,
            name = "Updated Base",
            altitude = 530.0,
            source = ElevationSource.MANUAL_USER
        )
        testDispatcher.scheduler.advanceUntilIdle()

        coVerify(exactly = 1) {
            mockRepository.updateLocation(1L, "Updated Base", 530.0, ElevationSource.MANUAL_USER)
        }
        assertNull(viewModel.uiState.value.selectedLocationForEdit)
    }

    /**
     * TST-UI-131.3: updateLocation with radius propagates radius to repository and dismisses edit dialog.
     */
    @Test
    fun testUpdateLocation_withRadius_propagatesRadiusAndDismissesDialog() = runTest {
        val sampleItem = KnownLocationItem(1L, "Home Spot", 520.0, 200, LatLng(48.1, 11.5), 5, false, ElevationSource.INTERNET_DEM)
        viewModel.openEditDialog(sampleItem)
        assertNotNull(viewModel.uiState.value.selectedLocationForEdit)

        viewModel.updateLocation(
            id = 1L,
            name = "Home Spot",
            altitude = 520.0,
            radius = 75,
            source = ElevationSource.MANUAL_USER
        )
        testDispatcher.scheduler.advanceUntilIdle()

        coVerify(exactly = 1) {
            mockRepository.updateLocation(1L, "Home Spot", 520.0, 75, ElevationSource.MANUAL_USER)
        }
        assertNull(viewModel.uiState.value.selectedLocationForEdit)
    }

    @Test
    fun testDeleteLocation_callsRepository() = runTest {
        viewModel.deleteLocation(42L)
        testDispatcher.scheduler.advanceUntilIdle()

        coVerify(exactly = 1) {
            mockRepository.deleteLocation(42L)
        }
    }

    @Test
    fun testEditDialogTransitions() = runTest {
        val item = KnownLocationItem(1L, "Test", 500.0, 200, LatLng(48.0, 11.0), 1, false, ElevationSource.INTERNET_DEM)

        viewModel.openEditDialog(item)
        assertNotNull(viewModel.uiState.value.selectedLocationForEdit)
        assertEquals(1L, viewModel.uiState.value.selectedLocationForEdit?.id)

        viewModel.dismissEditDialog()
        assertNull(viewModel.uiState.value.selectedLocationForEdit)
    }

    /**
     * TST-DAT-011.3: Verifies that startsByLocationId dynamically computes start occurrences
     * by evaluating workout start coordinates against location radius.
     */
    @Test
    fun testStartsByLocationId_computesExactCountsFromWorkoutsFlow() = runTest {
        val loc1 = KnownLocationItem(1L, "Olympiazentrum", 515.0, 200, LatLng(48.175, 11.554), 0, true, ElevationSource.MANUAL_USER)
        val loc2 = KnownLocationItem(2L, "Englischer Garten", 505.0, 200, LatLng(48.155, 11.590), 0, false, ElevationSource.INTERNET_DEM)

        val w1 = mockk<WorkoutData>(relaxed = true) { every { id } returns 1L; every { finished } returns true; every { startLatLng } returns LatLng(48.1751, 11.5541) } // Inside loc1 (<20m)
        val w2 = mockk<WorkoutData>(relaxed = true) { every { id } returns 2L; every { finished } returns true; every { startLatLng } returns LatLng(48.1752, 11.5542) } // Inside loc1 (<30m)
        val w3 = mockk<WorkoutData>(relaxed = true) { every { id } returns 3L; every { finished } returns true; every { startLatLng } returns LatLng(48.1551, 11.5901) } // Inside loc2 (<20m)
        val w4 = mockk<WorkoutData>(relaxed = true) { every { id } returns 4L; every { finished } returns true; every { startLatLng } returns LatLng(48.2000, 11.6000) } // Far away
        val w5 = mockk<WorkoutData>(relaxed = true) { every { id } returns 5L; every { finished } returns true; every { startLatLng } returns null } // No GPS

        fakeLocationsFlow.value = listOf(loc1, loc2)
        fakeWorkoutsFlow.value = listOf(w1, w2, w3, w4, w5)
        testDispatcher.scheduler.advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(2, state.startsByLocationId[1L])
        assertEquals(1, state.startsByLocationId[2L])
        assertNull(state.startsByLocationId[999L])
    }

    /**
     * TST-UI-470.7a / REQ-UI-470.6: Verifies that groupSportStartsByLocation and sportStartsByLocationId
     * partition workout starts into Bike, Run, and Other athletic sport types.
     */
    @Test
    fun testSportStartsByLocationId_partitionsByBSportTypeInCanonicalOrder() = runTest {
        val loc = KnownLocationItem(1L, "Home Base", 515.0, 200, LatLng(48.175, 11.554), 0, true, ElevationSource.MANUAL_USER)

        val bikeWorkout1 = mockk<WorkoutData>(relaxed = true) {
            every { id } returns 11L
            every { finished } returns true
            every { startLatLng } returns LatLng(48.1751, 11.5541)
            every { bSportType } returns BSportType.BIKE
        }
        val bikeWorkout2 = mockk<WorkoutData>(relaxed = true) {
            every { id } returns 12L
            every { finished } returns true
            every { startLatLng } returns LatLng(48.1752, 11.5542)
            every { bSportType } returns BSportType.BIKE
        }
        val runWorkout = mockk<WorkoutData>(relaxed = true) {
            every { id } returns 13L
            every { finished } returns true
            every { startLatLng } returns LatLng(48.1753, 11.5543)
            every { bSportType } returns BSportType.RUN
        }
        val otherWorkout = mockk<WorkoutData>(relaxed = true) {
            every { id } returns 14L
            every { finished } returns true
            every { startLatLng } returns LatLng(48.1754, 11.5544)
            every { bSportType } returns BSportType.UNKNOWN
        }

        fakeLocationsFlow.value = listOf(loc)
        fakeWorkoutsFlow.value = listOf(bikeWorkout1, bikeWorkout2, runWorkout, otherWorkout)
        testDispatcher.scheduler.advanceUntilIdle()

        val state = viewModel.uiState.value
        val sportStarts = state.sportStartsByLocationId[1L]
        assertNotNull(sportStarts)
        assertEquals(2, sportStarts?.bike)
        assertEquals(1, sportStarts?.run)
        assertEquals(1, sportStarts?.other)
        assertEquals(4, sportStarts?.total)
        assertEquals(4, state.startsByLocationId[1L])
    }

    /**
     * TST-DAT-011.3: Verifies that applySort with STARTS orders by dynamic startsByLocationId
     * rather than obsolete/bloated hitCount.
     */
    @Test
    fun testSortByStarts_ordersByDynamicStartsCountRatherThanBloatedHitCount() = runTest {
        // Bloated spot has hitCount=999 in DB, but only 1 real workout
        val bloatedSpot = KnownLocationItem(10L, "Bloated Spot", 520.0, 200, LatLng(48.175, 11.554), 999, false, ElevationSource.INTERNET_DEM)
        // Active spot has hitCount=1 in DB, but 5 real workouts
        val activeSpot = KnownLocationItem(20L, "Active Spot", 510.0, 200, LatLng(48.155, 11.590), 1, false, ElevationSource.INTERNET_DEM)

        val workouts = listOf(
            mockk<WorkoutData>(relaxed = true) { every { id } returns 21L; every { finished } returns true; every { startLatLng } returns LatLng(48.1751, 11.5541) }, // 1 near bloatedSpot
            mockk<WorkoutData>(relaxed = true) { every { id } returns 22L; every { finished } returns true; every { startLatLng } returns LatLng(48.1551, 11.5901) }, // 5 near activeSpot
            mockk<WorkoutData>(relaxed = true) { every { id } returns 23L; every { finished } returns true; every { startLatLng } returns LatLng(48.1552, 11.5902) },
            mockk<WorkoutData>(relaxed = true) { every { id } returns 24L; every { finished } returns true; every { startLatLng } returns LatLng(48.1553, 11.5903) },
            mockk<WorkoutData>(relaxed = true) { every { id } returns 25L; every { finished } returns true; every { startLatLng } returns LatLng(48.1554, 11.5904) },
            mockk<WorkoutData>(relaxed = true) { every { id } returns 26L; every { finished } returns true; every { startLatLng } returns LatLng(48.1550, 11.5900) }
        )

        fakeLocationsFlow.value = listOf(bloatedSpot, activeSpot)
        fakeWorkoutsFlow.value = workouts
        viewModel.setSortOrder(KnownLocationSortOrder.STARTS)
        viewModel.setMinStarts(null)
        testDispatcher.scheduler.advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(2, state.filteredLocations.size)
        // Active Spot should be first because startsCount is 5 > 1
        assertEquals(20L, state.filteredLocations[0].id)
        assertEquals("Active Spot", state.filteredLocations[0].name)
        assertEquals(10L, state.filteredLocations[1].id)
        assertEquals("Bloated Spot", state.filteredLocations[1].name)
    }

    /**
     * TST-UI-466.1: Verifies that default minStarts=5 filter excludes locations with < 5 starts.
     */
    @Test
    fun testDefaultStartsFilter_excludesLocationsWithLessThanFiveStarts() = runTest {
        val locLow1 = KnownLocationItem(1L, "Vacation Spot", 500.0, 200, LatLng(48.1, 11.1), 1, false, ElevationSource.INTERNET_DEM)
        val locLow4 = KnownLocationItem(2L, "Single Tour", 510.0, 200, LatLng(48.2, 11.2), 4, false, ElevationSource.INTERNET_DEM)
        val locMin5 = KnownLocationItem(3L, "Local Loop", 520.0, 200, LatLng(48.3, 11.3), 5, false, ElevationSource.INTERNET_DEM)
        val locHigh12 = KnownLocationItem(4L, "Home Base", 530.0, 200, LatLng(48.4, 11.4), 12, true, ElevationSource.MANUAL_USER)

        fakeLocationsFlow.value = listOf(locLow1, locLow4, locMin5, locHigh12)
        testDispatcher.scheduler.advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(4, state.locations.size)
        // Default filter minStarts = 5
        assertEquals(5, state.filterCriteria.minStarts)
        assertTrue(state.isFilterActive)
        assertEquals(1, state.activeFilterCount)
        assertEquals(2, state.filteredLocations.size)
        assertEquals(listOf(4L, 3L), state.filteredLocations.map { it.id })
    }

    /**
     * TST-UI-466.1: Verifies that clearing filter sets minStarts = null and reveals all locations.
     */
    @Test
    fun testClearFilter_revealsAllLocations() = runTest {
        val locLow1 = KnownLocationItem(1L, "Vacation Spot", 500.0, 200, LatLng(48.1, 11.1), 1, false, ElevationSource.INTERNET_DEM)
        val locMin5 = KnownLocationItem(2L, "Local Loop", 520.0, 200, LatLng(48.3, 11.3), 5, false, ElevationSource.INTERNET_DEM)

        fakeLocationsFlow.value = listOf(locLow1, locMin5)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.filteredLocations.size)

        // Clear all filters
        viewModel.clearFilters()
        testDispatcher.scheduler.advanceUntilIdle()

        val clearedState = viewModel.uiState.value
        assertNull(clearedState.filterCriteria.minStarts)
        assertEquals("", clearedState.filterCriteria.query)
        assertFalse(clearedState.isFilterActive)
        assertEquals(0, clearedState.activeFilterCount)
        assertEquals(2, clearedState.filteredLocations.size)
    }

    /**
     * TST-UI-466.1: Verifies that setting custom minStarts thresholds (e.g. 3, 10, 25) filters correctly.
     */
    @Test
    fun testSetMinStarts_filtersByCustomThreshold() = runTest {
        val loc1 = KnownLocationItem(1L, "Spot 1", 500.0, 200, LatLng(48.1, 11.1), 1, false, ElevationSource.INTERNET_DEM)
        val loc3 = KnownLocationItem(2L, "Spot 3", 510.0, 200, LatLng(48.2, 11.2), 3, false, ElevationSource.INTERNET_DEM)
        val loc5 = KnownLocationItem(3L, "Spot 5", 520.0, 200, LatLng(48.3, 11.3), 5, false, ElevationSource.INTERNET_DEM)
        val loc10 = KnownLocationItem(4L, "Spot 10", 530.0, 200, LatLng(48.4, 11.4), 10, false, ElevationSource.INTERNET_DEM)
        val loc25 = KnownLocationItem(5L, "Spot 25", 540.0, 200, LatLng(48.5, 11.5), 25, false, ElevationSource.INTERNET_DEM)

        fakeLocationsFlow.value = listOf(loc1, loc3, loc5, loc10, loc25)
        testDispatcher.scheduler.advanceUntilIdle()

        // Threshold >= 3
        viewModel.setMinStarts(3)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(4, viewModel.uiState.value.filteredLocations.size)

        // Threshold >= 10
        viewModel.setMinStarts(10)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.filteredLocations.size)
        assertEquals(listOf(5L, 4L), viewModel.uiState.value.filteredLocations.map { it.id })

        // Threshold >= 25
        viewModel.setMinStarts(25)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.filteredLocations.size)
        assertEquals(5L, viewModel.uiState.value.filteredLocations[0].id)
    }

    /**
     * TST-UI-466.1: Verifies multi-dimensional combination of search query and minStarts threshold.
     */
    @Test
    fun testSearchQueryCombinedWithMinStarts() = runTest {
        val locOlympia10 = KnownLocationItem(1L, "Olympiazentrum", 515.0, 200, LatLng(48.175, 11.554), 10, true, ElevationSource.MANUAL_USER)
        val locOlympia3 = KnownLocationItem(2L, "Olympiapark Trail", 515.0, 200, LatLng(48.176, 11.555), 3, false, ElevationSource.INTERNET_DEM)
        val locGarten15 = KnownLocationItem(3L, "Englischer Garten", 505.0, 200, LatLng(48.155, 11.590), 15, false, ElevationSource.INTERNET_DEM)

        fakeLocationsFlow.value = listOf(locOlympia10, locOlympia3, locGarten15)
        testDispatcher.scheduler.advanceUntilIdle()

        // Set criteria: query = "Olymp", minStarts = 5
        viewModel.setFilterCriteria(KnownLocationsFilterCriteria(query = "Olymp", minStarts = 5))
        testDispatcher.scheduler.advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(2, state.activeFilterCount)
        assertTrue(state.isFilterActive)
        assertEquals(1, state.filteredLocations.size)
        assertEquals("Olympiazentrum", state.filteredLocations[0].name)
    }

    @Test
    fun testConstructor_supportsSingleApplicationArgumentForAndroidViewModelFactory() {
        val constructor = KnownLocationsViewModel::class.java.getConstructor(Application::class.java)
        assertNotNull(constructor)
    }

    /**
     * TST-SET-095.3: Verifies candidate locations for merge are filtered to <= 2,000m
     * and sorted ascending by raw numeric distance primitive (ATT-3324).
     */
    @Test
    fun testGetCandidateLocationsForMerge_filtersTo2000mAndSortsAscending() = runTest {
        val source = KnownLocationItem(1L, "Home Base", 500.0, 200, LatLng(48.0, 11.0), 10, true, ElevationSource.MANUAL_USER, isHome = true)
        val candidateNear = KnownLocationItem(2L, "Driveway", 500.0, 200, LatLng(48.001, 11.0), 5, false, ElevationSource.AUTO_LEARNED)
        val candidateMid = KnownLocationItem(3L, "Park Entrance", 502.0, 200, LatLng(48.010, 11.0), 8, false, ElevationSource.AUTO_LEARNED)
        val candidateFar = KnownLocationItem(4L, "Distant Peak", 650.0, 200, LatLng(48.030, 11.0), 2, false, ElevationSource.AUTO_LEARNED)

        fakeLocationsFlow.value = listOf(source, candidateNear, candidateMid, candidateFar)
        testDispatcher.scheduler.advanceUntilIdle()

        val candidates = viewModel.getCandidateLocationsForMerge(source)
        assertEquals(2, candidates.size)
        assertFalse(candidates.any { it.first.id == source.id })
        assertFalse(candidates.any { it.first.id == candidateFar.id })
        assertEquals(candidateNear.id, candidates[0].first.id)
        assertEquals(candidateMid.id, candidates[1].first.id)
        assertTrue(candidates[0].second < candidates[1].second)
    }

    /**
     * TST-SET-095.3: Verifies getCandidateLocationsForMerge returns empty list when no locations are within 2,000m.
     */
    @Test
    fun testGetCandidateLocationsForMerge_noNearbyCandidates_returnsEmptyList() = runTest {
        val source = KnownLocationItem(1L, "Isolated Cabin", 1200.0, 200, LatLng(47.5, 11.0), 1, false, ElevationSource.AUTO_LEARNED)
        val farLocation = KnownLocationItem(2L, "Valley Town", 600.0, 200, LatLng(47.7, 11.0), 5, false, ElevationSource.AUTO_LEARNED)

        fakeLocationsFlow.value = listOf(source, farLocation)
        testDispatcher.scheduler.advanceUntilIdle()

        val candidates = viewModel.getCandidateLocationsForMerge(source)
        assertTrue(candidates.isEmpty())
    }

    /**
     * TST-SET-095.5: Verifies mergeLocations calls repository.mergeLocations and refreshes clusters.
     */
    @Test
    fun testMergeLocations_delegatesToRepositoryAndRefreshesClusters() = runTest {
        val source = KnownLocationItem(1L, "Source", 500.0, 200, LatLng(48.0, 11.0), 3, false, ElevationSource.AUTO_LEARNED)
        val target = KnownLocationItem(2L, "Target", 500.0, 200, LatLng(48.001, 11.0), 10, true, ElevationSource.MANUAL_USER)

        viewModel.mergeLocations(source, target)
        testDispatcher.scheduler.advanceUntilIdle()

        coVerify { mockRepository.mergeLocations(source, target) }
        coVerify { mockClusterRepository.refreshClusters() }
    }

    /**
     * TST-STB-020.3 / REQ-STB-020.4: Verifies unfinished active workouts inside a location radius
     * are excluded from start counts and ignored across 1-Hz churn until finished = true.
     */
    @Test
    fun testUnfinishedWorkoutChurn_excludedFromStartsAndDeduplicated_TST_STB_020_3() = runTest {
        var defaultDispatches = 0
        val countingDefaultDispatcher = object : kotlinx.coroutines.CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
                defaultDispatches++
                testDispatcher.dispatch(context, block)
            }
        }
        val countedVm = KnownLocationsViewModel(
            application = mockApplication,
            repository = mockRepository,
            initialIsMetric = true,
            clusterRepository = mockClusterRepository,
            workoutRepository = mockWorkoutRepository,
            defaultDispatcher = countingDefaultDispatcher
        )

        val loc1 = KnownLocationItem(1L, "Olympiazentrum", 515.0, 200, LatLng(48.175, 11.554), 0, true, ElevationSource.MANUAL_USER)
        val finishedBase = mockk<WorkoutData>(relaxed = true) {
            every { id } returns 1L
            every { finished } returns true
            every { startLatLng } returns LatLng(48.1751, 11.5541)
            every { bSportType } returns BSportType.BIKE
        }
        fakeLocationsFlow.value = listOf(loc1)
        fakeWorkoutsFlow.value = listOf(finishedBase)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, countedVm.uiState.value.startsByLocationId[1L])

        // 120 unfinished live emissions inside loc1 must keep count at 1 and trigger 0 default-dispatcher re-scans.
        defaultDispatches = 0
        for (sec in 1..120) {
            val active = mockk<WorkoutData>(relaxed = true) {
                every { id } returns 99L
                every { finished } returns false
                every { startLatLng } returns LatLng(48.1752, 11.5542)
                every { bSportType } returns BSportType.BIKE
                every { activeTimeSec } returns sec.toLong()
            }
            fakeWorkoutsFlow.value = listOf(active, finishedBase)
            testDispatcher.scheduler.advanceUntilIdle()
        }
        assertEquals(0, defaultDispatches)
        assertEquals(1, countedVm.uiState.value.startsByLocationId[1L])

        // Transitioning active workout to finished = true executes exactly 1 grouping scan and updates count to 2.
        val finishedNew = mockk<WorkoutData>(relaxed = true) {
            every { id } returns 99L
            every { finished } returns true
            every { startLatLng } returns LatLng(48.1752, 11.5542)
            every { bSportType } returns BSportType.BIKE
        }
        fakeWorkoutsFlow.value = listOf(finishedNew, finishedBase)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, defaultDispatches)
        assertEquals(2, countedVm.uiState.value.startsByLocationId[1L])
    }

    @Test
    fun testBaseMappableListViewModelAndDeclarativeCombine_withoutStaleCrossFlowReads_TST_PRO_137_2() = runTest {
        assertTrue(
            com.atrainingtracker.trainingtracker.ui.util.BaseMappableListViewModel::class.java
                .isAssignableFrom(KnownLocationsViewModel::class.java)
        )
        assertTrue(
            com.atrainingtracker.trainingtracker.ui.util.MappableSortOrder::class.java
                .isAssignableFrom(KnownLocationSortOrder::class.java)
        )

        val locFar = KnownLocationItem(1L, "Alps", 1000.0, 200, LatLng(47.49, 11.09), 5, true, ElevationSource.MANUAL_USER)
        val locNear = KnownLocationItem(2L, "Munich", 520.0, 200, LatLng(48.137, 11.576), 5, true, ElevationSource.MANUAL_USER)
        val workoutAtMunich = mockk<WorkoutData>(relaxed = true) {
            every { id } returns 501L
            every { finished } returns true
            every { startLatLng } returns LatLng(48.1371, 11.5761)
            every { bSportType } returns BSportType.BIKE
        }

        // Emit workouts BEFORE locations to verify declarative combine has no stale .value cross-read
        fakeWorkoutsFlow.value = listOf(workoutAtMunich)
        testDispatcher.scheduler.advanceUntilIdle()

        fakeLocationsFlow.value = listOf(locFar, locNear)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.startsByLocationId[2L])

        // Verify inherited BaseMappableListViewModel sortOrder + DISTANCE_TO_USER sorting via calculateDistance
        val locFlow = MutableStateFlow<LatLng?>(LatLng(48.137, 11.576))
        val mockBanal = mockk<com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository>(relaxed = true)
        every { mockBanal.currentLocation } returns locFlow
        val locVm = KnownLocationsViewModel(
            application = mockApplication,
            repository = mockRepository,
            initialIsMetric = true,
            banalServiceRepository = mockBanal,
            clusterRepository = mockClusterRepository,
            workoutRepository = mockWorkoutRepository,
            defaultDispatcher = testDispatcher
        )
        locVm.setSortOrder(KnownLocationSortOrder.DISTANCE_TO_USER)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(KnownLocationSortOrder.DISTANCE_TO_USER, locVm.sortOrder.value)
        assertTrue(locVm.uiState.value.isLocationAvailable)
        assertEquals(2L, locVm.uiState.value.locations.first().id)
    }

    @Tst("TST-UI-466")
    @Test
    fun testMinStartsThreshold_initializesAndResyncsReliablyOnExpertSettingsChange() = runTest {
        val loc10 = KnownLocationItem(1L, "Home", 510.0, 200, LatLng(48.10, 11.50), 10, false, ElevationSource.INTERNET_DEM)
        val loc6 = KnownLocationItem(2L, "Park", 505.0, 200, LatLng(48.11, 11.51), 6, false, ElevationSource.INTERNET_DEM)
        val loc2 = KnownLocationItem(3L, "Cafe", 500.0, 200, LatLng(48.12, 11.52), 2, false, ElevationSource.GPS_FALLBACK)
        val manualLow = KnownLocationItem(4L, "Manual Hut", 530.0, 200, LatLng(48.13, 11.53), 1, true, ElevationSource.MANUAL_USER)
        fakeLocationsFlow.value = listOf(loc10, loc6, loc2, manualLow)

        val configuredMinStarts = MutableStateFlow(8)
        val vm = KnownLocationsViewModel(
            application = mockApplication,
            repository = mockRepository,
            initialIsMetric = true,
            clusterRepository = mockClusterRepository,
            workoutRepository = mockWorkoutRepository,
            defaultDispatcher = testDispatcher,
            knownLocationsMinStartsFlow = configuredMinStarts
        )
        testDispatcher.scheduler.advanceUntilIdle()

        // Fresh open uses configured threshold 8 with strict starts >= N default (manualLow hidden)
        assertEquals(8, vm.uiState.value.configuredMinStarts)
        assertEquals(8, vm.uiState.value.filterCriteria.minStarts)
        assertFalse(vm.uiState.value.filterCriteria.alwaysShowManualLocations)
        assertEquals(listOf(1L), vm.uiState.value.filteredLocations.map { it.id })

        // Reactive update while untouched (e.g. Expert Settings changed to 1)
        configuredMinStarts.value = 1
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, vm.uiState.value.configuredMinStarts)
        assertEquals(1, vm.uiState.value.filterCriteria.minStarts)
        assertEquals(setOf(1L, 2L, 3L, 4L), vm.uiState.value.filteredLocations.map { it.id }.toSet())

        // User clears filter -> minStarts becomes null temporarily
        vm.clearFilters()
        testDispatcher.scheduler.advanceUntilIdle()
        assertNull(vm.uiState.value.filterCriteria.minStarts)
        assertEquals(1, vm.uiState.value.configuredMinStarts)
        assertEquals(setOf(1L, 2L, 3L, 4L), vm.uiState.value.filteredLocations.map { it.id }.toSet())

        // ATT-10333: Subsequent explicit Expert Settings change (1 -> 10) MUST re-sync minStarts even after clearFilters()
        vm.setSearchQuery("")
        vm.setAlwaysShowManualLocations(true)
        configuredMinStarts.value = 10
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(10, vm.uiState.value.configuredMinStarts)
        assertEquals(10, vm.uiState.value.filterCriteria.minStarts)
        assertTrue(
            "Expert Settings re-sync must preserve user's alwaysShowManualLocations toggle",
            vm.uiState.value.filterCriteria.alwaysShowManualLocations
        )
        assertEquals(setOf(1L, 4L), vm.uiState.value.filteredLocations.map { it.id }.toSet())

        // User temporarily overrides minStarts to 3 in the filter sheet; duplicate 10 emission is suppressed
        vm.setMinStarts(3)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(3, vm.uiState.value.filterCriteria.minStarts)
        configuredMinStarts.value = 10
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(3, vm.uiState.value.filterCriteria.minStarts)

        // Changing Expert Settings again (10 -> 5) re-syncs minStarts to 5
        configuredMinStarts.value = 5
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(5, vm.uiState.value.configuredMinStarts)
        assertEquals(5, vm.uiState.value.filterCriteria.minStarts)
        assertEquals(setOf(1L, 2L, 4L), vm.uiState.value.filteredLocations.map { it.id }.toSet())
    }

    @Tst("TST-UI-466")
    @Test
    fun testAlwaysShowManualLocationsToggle_exemptsStrictlyManualUserWhileHidingNonManualZeroStarts() = runTest {
        val frequentAuto = KnownLocationItem(1L, "City Park", 510.0, 200, LatLng(48.10, 11.50), 8, false, ElevationSource.INTERNET_DEM)
        val infrequentAuto = KnownLocationItem(2L, "One-Off Cafe", 505.0, 200, LatLng(48.11, 11.51), 2, false, ElevationSource.AUTO_LEARNED)
        val manualUser = KnownLocationItem(3L, "Manual Summit", 920.0, 200, LatLng(48.12, 11.52), 2, true, ElevationSource.MANUAL_USER)
        val manualZeroUser = KnownLocationItem(4L, "Manual Camp", 600.0, 200, LatLng(48.13, 11.53), 0, true, ElevationSource.MANUAL_USER)
        val nonManualZeroDem = KnownLocationItem(5L, "L1185, Boeblingen", 451.0, 200, LatLng(48.14, 11.54), 0, false, ElevationSource.INTERNET_DEM)
        fakeLocationsFlow.value = listOf(frequentAuto, infrequentAuto, manualUser, manualZeroUser, nonManualZeroDem)

        val vm = KnownLocationsViewModel(
            application = mockApplication,
            repository = mockRepository,
            initialIsMetric = true,
            clusterRepository = mockClusterRepository,
            workoutRepository = mockWorkoutRepository,
            defaultDispatcher = testDispatcher,
            knownLocationsMinStartsFlow = MutableStateFlow(5)
        )
        testDispatcher.scheduler.advanceUntilIdle()

        // Strict starts >= 5 default hides manual locations, infrequentAuto, and nonManualZeroDem
        assertEquals(listOf(1L), vm.uiState.value.filteredLocations.map { it.id })
        assertEquals(1, vm.uiState.value.activeFilterCount)

        // Enable toggle -> includes MANUAL_USER (2-start and 0-start), keeps infrequentAuto & nonManualZeroDem hidden
        vm.setAlwaysShowManualLocations(true)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(setOf(1L, 3L, 4L), vm.uiState.value.filteredLocations.map { it.id }.toSet())
        assertEquals(2, vm.uiState.value.activeFilterCount)

        // Query search still applies on top of alwaysShowManualLocations
        vm.setSearchQuery("Summit")
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf(3L), vm.uiState.value.filteredLocations.map { it.id })
        assertEquals(3, vm.uiState.value.activeFilterCount)

        // Turning toggle back off removes manualUser (< 5 starts)
        vm.setAlwaysShowManualLocations(false)
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue(vm.uiState.value.filteredLocations.isEmpty())
        assertEquals(2, vm.uiState.value.activeFilterCount)

        // Clear all resets query, minStarts, and alwaysShowManualLocations
        vm.setAlwaysShowManualLocations(true)
        vm.clearFilters()
        testDispatcher.scheduler.advanceUntilIdle()
        assertFalse(vm.uiState.value.filterCriteria.alwaysShowManualLocations)
        assertNull(vm.uiState.value.filterCriteria.minStarts)
        assertEquals("", vm.uiState.value.filterCriteria.query)
        assertEquals(0, vm.uiState.value.activeFilterCount)
        assertEquals(setOf(1L, 2L, 3L, 4L, 5L), vm.uiState.value.filteredLocations.map { it.id }.toSet())
    }

    @Tst("TST-STB-058.2")
    @Test
    fun testCreateLocationNullIslandGuard_reactiveUnits_linearizableState_andAsyncMerge() = runTest {
        var defaultDispatches = 0
        val countingDefaultDispatcher = object : kotlinx.coroutines.CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
                defaultDispatches++
                testDispatcher.dispatch(context, block)
            }
        }
        val isMetricFlow = MutableStateFlow(true)
        val minStartsFlow = MutableStateFlow(5)
        val vm = KnownLocationsViewModel(
            application = mockApplication,
            repository = mockRepository,
            initialIsMetric = null,
            clusterRepository = mockClusterRepository,
            workoutRepository = mockWorkoutRepository,
            defaultDispatcher = countingDefaultDispatcher,
            knownLocationsMinStartsFlow = minStartsFlow,
            isMetricFlow = isMetricFlow
        )

        // Frame 0 starts in isLoading = true until first spatial emission completes
        assertTrue(vm.uiState.value.isLoading)

        // Open create dialog with empty locations -> showMap = true, sentinel (0, 0), altitude = 0.0
        vm.openCreateDialog()
        assertTrue(vm.uiState.value.showMapInEditDialog)
        assertEquals(0.0, vm.uiState.value.selectedLocationForEdit!!.altitude, 0.001)

        // Null-Island and NaN coordinates must be rejected by createLocation, updateLocation(0L), and updateEditingCoordinates
        vm.createLocation("Null Spot", 500.0, 200, LatLng(0.0, 0.0))
        vm.createLocation("NaN Spot", 500.0, 200, LatLng(Double.NaN, 11.5))
        vm.updateLocation(0L, "Null Template", 500.0, 200, ElevationSource.MANUAL_USER, false)
        vm.updateEditingCoordinates(LatLng(0.0, 0.0))
        testDispatcher.scheduler.advanceUntilIdle()
        coVerify(exactly = 0) { mockRepository.addLocation(any(), any(), any(), any(), any(), any()) }

        // Selecting a valid map coordinate updates editing template and permits creation
        val picked = LatLng(48.1371, 11.5761)
        vm.updateEditingCoordinates(picked)
        assertEquals(picked, vm.uiState.value.selectedLocationForEdit?.latLng)
        vm.updateLocation(0L, "Picked Spot", 520.0, 200, ElevationSource.MANUAL_USER, true)
        testDispatcher.scheduler.advanceUntilIdle()
        coVerify(exactly = 1) {
            mockRepository.addLocation("Picked Spot", 520.0, 200, picked, ElevationSource.MANUAL_USER, true)
        }

        // Reactive unit updates flow into uiState.isMetric
        assertTrue(vm.uiState.value.isMetric)
        isMetricFlow.value = false
        testDispatcher.scheduler.advanceUntilIdle()
        assertFalse(vm.uiState.value.isMetric)

        // Concurrent spatial emission + dialog + search + minStarts change must not clobber each other
        val loc1 = KnownLocationItem(1L, "Munich", Double.NaN, 200, LatLng(48.137, 11.576), 10, true, ElevationSource.MANUAL_USER)
        val loc2 = KnownLocationItem(2L, "Near Munich", 515.0, 200, LatLng(48.138, 11.577), 10, false, ElevationSource.AUTO_LEARNED)
        fakeLocationsFlow.value = listOf(loc1, loc2)
        vm.openEditDialog(loc1, showMap = true)
        vm.setSearchQuery("Mun")
        minStartsFlow.value = 3
        testDispatcher.scheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertEquals(1L, state.selectedLocationForEdit?.id)
        assertEquals("Mun", state.searchQuery)
        assertEquals(3, state.configuredMinStarts)
        assertEquals(3, state.filterCriteria.minStarts)

        // openCreateDialog guards non-finite defaultAltitude from loc1 (NaN -> 0.0)
        vm.openCreateDialog()
        assertEquals(0.0, vm.uiState.value.selectedLocationForEdit!!.altitude, 0.001)

        // loadCandidateLocationsForMerge executes on injected defaultDispatcher
        val dispatchesBefore = defaultDispatches
        val candidates = vm.loadCandidateLocationsForMerge(loc1)
        assertTrue(defaultDispatches > dispatchesBefore)
        assertEquals(1, candidates.size)
        assertEquals(2L, candidates[0].first.id)
    }
}
