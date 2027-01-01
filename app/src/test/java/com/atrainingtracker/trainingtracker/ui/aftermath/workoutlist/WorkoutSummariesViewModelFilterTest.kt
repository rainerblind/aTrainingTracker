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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist

import android.app.Application
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.repositories.ClusterMutationEvent
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime

/**
 * Automated unit test suite verifying reactive workout filtering and sorting interplay
 * in [WorkoutSummariesViewModel] (REQ-UI-132, TST-UI-085).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutSummariesViewModelFilterTest {

    private val testDispatcher = StandardTestDispatcher()
    private val mockApplication = mockk<Application>(relaxed = true)
    private val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
    private val mockKnownLocationsRepo = mockk<KnownLocationsRepository>(relaxed = true)
    private val mockClusterRepo = mockk<WorkoutClusterRepository>(relaxed = true)

    private val allWorkoutsFlow = MutableStateFlow<List<WorkoutData>>(emptyList())
    private val allClustersFlow = MutableStateFlow<List<WorkoutCluster>>(emptyList())
    private val clusterMutationEventsFlow = MutableSharedFlow<ClusterMutationEvent>(extraBufferCapacity = 16)

    private fun createWorkout(
        id: Long,
        workoutName: String,
        sportId: Long,
        sportName: String,
        bSportType: BSportType,
        year: Int,
        totalDistance: Double,
        activeTimeSec: Long,
        commute: Boolean = false,
        trainer: Boolean = false,
        source: WorkoutSource = WorkoutSource.TRACKED
    ): WorkoutData {
        return WorkoutData(
            id = id,
            finished = true,
            fileBaseName = "workout_$id",
            workoutName = workoutName,
            sportId = sportId,
            sportName = sportName,
            bSportType = bSportType,
            startTimeS = id * 1000L,
            formattedDate = "$year-01-01",
            formattedTime = "10:00",
            localDateTime = LocalDateTime.of(year, 1, 1, 10, 0),
            equipmentName = "Equipment $id",
            equipmentId = id + 100,
            commute = commute,
            trainer = trainer,
            mapPolyline = if (trainer) "" else "polyline_$id",
            encodedAltitudes = "",
            encodedDistances = "",
            uploadToStrava = 0,
            totalDistance = totalDistance,
            maxDisplacement = null,
            activeTimeSec = activeTimeSec,
            totalTimeSec = activeTimeSec,
            avgSpeedMps = 10.0,
            ascentMeters = 100L,
            descentMeters = 100L,
            minAltitude = 50.0,
            maxAltitude = 150.0,
            description = "Description for $workoutName",
            goal = null,
            method = null,
            stravaSportName = null,
            source = source
        )
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread(): Boolean = true
        })

        val mockPrefManager = mockk<MyPreferenceManager>(relaxed = true)
        every { mockPrefManager.workoutFilterCriteriaFlow } returns flowOf(WorkoutFilterCriteria())
        coEvery { mockPrefManager.setWorkoutFilterCriteria(any()) } just Runs
        every { mockPrefManager.clearWorkoutFilterCriteria() } just Runs
        every { mockPrefManager.isCompactViewFlow } returns flowOf(false)
        MyPreferenceManager.setInstanceForTesting(mockPrefManager)

        every { mockWorkoutRepo.allWorkouts } returns allWorkoutsFlow
        every { mockKnownLocationsRepo.locationsFlow } returns MutableStateFlow(emptyList())
        every { mockClusterRepo.allClusters } returns allClustersFlow
        every { mockClusterRepo.clusterMutationEvents } returns clusterMutationEventsFlow
        val mockTuningDataStore = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockTuningDataStore.enableCardioPowerDynamicsFlow } returns flowOf(false)
        TuningPreferencesDataStore.setInstanceForTesting(mockTuningDataStore)

        WorkoutRepository.resetForTesting(mockWorkoutRepo)
        KnownLocationsRepository.resetForTesting(mockKnownLocationsRepo)
        WorkoutClusterRepository.resetForTesting(mockClusterRepo)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        ArchTaskExecutor.getInstance().setDelegate(null)
        TuningPreferencesDataStore.setInstanceForTesting(null)
        MyPreferenceManager.setInstanceForTesting(null)
        WorkoutRepository.resetForTesting(null)
        KnownLocationsRepository.resetForTesting(null)
        WorkoutClusterRepository.resetForTesting(null)
        unmockkAll()
    }

    @Test
    fun testWorkoutsFlow_UnfilteredCombinesWithSortOrder() = runTest(testDispatcher) {
        val w1 = createWorkout(1L, "Ride A", 10L, "Road Cycling", BSportType.BIKE, 2024, 50000.0, 3600L)
        val w2 = createWorkout(2L, "Ride B", 10L, "Road Cycling", BSportType.BIKE, 2025, 75000.0, 7200L)
        allWorkoutsFlow.value = listOf(w1, w2)

        val viewModel = WorkoutSummariesViewModel(mockApplication, testDispatcher)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.workouts.collect()
        }
        advanceUntilIdle()

        // Default sort is DATE descending (w2 has higher startTimeS than w1)
        val currentWorkouts = viewModel.workouts.value
        assertEquals(2, currentWorkouts.size)
        assertEquals(2L, currentWorkouts[0].id)
        assertEquals(1L, currentWorkouts[1].id)
    }

    @Test
    fun testWorkoutsFlow_FilteredByYear() = runTest(testDispatcher) {
        val w1 = createWorkout(1L, "Ride 2024", 10L, "Road Cycling", BSportType.BIKE, 2024, 50000.0, 3600L)
        val w2 = createWorkout(2L, "Ride 2025", 10L, "Road Cycling", BSportType.BIKE, 2025, 75000.0, 7200L)
        allWorkoutsFlow.value = listOf(w1, w2)

        val viewModel = WorkoutSummariesViewModel(mockApplication, testDispatcher)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.workouts.collect()
        }
        advanceUntilIdle()

        // Apply Year 2024 filter
        viewModel.setFilterCriteria(WorkoutFilterCriteria(year = 2024))
        advanceUntilIdle()

        val filtered = viewModel.workouts.value
        assertEquals(1, filtered.size)
        assertEquals(1L, filtered[0].id)
    }

    @Test
    fun testWorkoutsFlow_FilteredBySearchQuery() = runTest(testDispatcher) {
        val w1 = createWorkout(1L, "Alps Mountain Climb", 10L, "Road Cycling", BSportType.BIKE, 2024, 50000.0, 3600L)
        val w2 = createWorkout(2L, "Flat Lake Loop", 10L, "Road Cycling", BSportType.BIKE, 2025, 75000.0, 7200L)
        allWorkoutsFlow.value = listOf(w1, w2)

        val viewModel = WorkoutSummariesViewModel(mockApplication, testDispatcher)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.workouts.collect()
        }
        advanceUntilIdle()

        // Search for "alps"
        viewModel.setFilterCriteria(WorkoutFilterCriteria(query = "alps"))
        advanceUntilIdle()

        val filtered = viewModel.workouts.value
        assertEquals(1, filtered.size)
        assertEquals("Alps Mountain Climb", filtered[0].workoutName)
    }

    @Test
    fun testWorkoutsFlow_ClearFilterRestoresAllWorkouts() = runTest(testDispatcher) {
        val w1 = createWorkout(1L, "Ride A", 10L, "Road Cycling", BSportType.BIKE, 2024, 50000.0, 3600L)
        val w2 = createWorkout(2L, "Run B", 20L, "Running", BSportType.RUN, 2025, 10000.0, 3000L)
        allWorkoutsFlow.value = listOf(w1, w2)

        val viewModel = WorkoutSummariesViewModel(mockApplication, testDispatcher)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.workouts.collect()
        }
        advanceUntilIdle()

        viewModel.setFilterCriteria(WorkoutFilterCriteria(sportTypeId = 10L))
        advanceUntilIdle()
        assertEquals(1, viewModel.workouts.value.size)

        // Clear all filters
        viewModel.clearFilterCriteria()
        advanceUntilIdle()
        assertEquals(2, viewModel.workouts.value.size)
        assertTrue(viewModel.filterCriteria.value.isEmpty)
    }

    @Test
    fun testWorkoutsFlow_SortOrderInterplayWithFilter() = runTest(testDispatcher) {
        val w1 = createWorkout(1L, "Short Ride", 10L, "Road Cycling", BSportType.BIKE, 2025, 30000.0, 1800L)
        val w2 = createWorkout(2L, "Long Ride", 10L, "Road Cycling", BSportType.BIKE, 2025, 100000.0, 10800L)
        val w3 = createWorkout(3L, "Medium Ride", 10L, "Road Cycling", BSportType.BIKE, 2024, 60000.0, 5400L)
        allWorkoutsFlow.value = listOf(w1, w2, w3)

        val viewModel = WorkoutSummariesViewModel(mockApplication, testDispatcher)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.workouts.collect()
        }
        advanceUntilIdle()

        // Filter for 2025 (w1 and w2)
        viewModel.setFilterCriteria(WorkoutFilterCriteria(year = 2025))
        advanceUntilIdle()

        // Sort by distance descending
        viewModel.setSortOrder(WorkoutSortOrder.WORKOUT_DISTANCE)
        advanceUntilIdle()

        val result = viewModel.workouts.value
        assertEquals(2, result.size)
        assertEquals("Long Ride", result[0].workoutName)
        assertEquals("Short Ride", result[1].workoutName)
    }

    @Test
    fun testWorkoutsFlow_FilteredByOriginSource() = runTest(testDispatcher) {
        val wTracked = createWorkout(1L, "Tracked Ride", 10L, "Road Cycling", BSportType.BIKE, 2025, 50000.0, 3600L, source = WorkoutSource.TRACKED)
        val wTcx = createWorkout(2L, "TCX Import", 10L, "Road Cycling", BSportType.BIKE, 2025, 50000.0, 3600L, source = WorkoutSource.TCX)
        val wGpx = createWorkout(3L, "GPX Trail", 10L, "Road Cycling", BSportType.BIKE, 2025, 50000.0, 3600L, source = WorkoutSource.GPX)
        val wFit = createWorkout(4L, "FIT Workout", 10L, "Road Cycling", BSportType.BIKE, 2025, 50000.0, 3600L, source = WorkoutSource.FIT)
        allWorkoutsFlow.value = listOf(wTracked, wTcx, wGpx, wFit)

        val viewModel = WorkoutSummariesViewModel(mockApplication, testDispatcher)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.workouts.collect()
        }
        advanceUntilIdle()

        // Filter by GPX
        viewModel.setFilterCriteria(WorkoutFilterCriteria(source = WorkoutSource.GPX))
        advanceUntilIdle()
        assertEquals(1, viewModel.workouts.value.size)
        assertEquals("GPX Trail", viewModel.workouts.value[0].workoutName)

        // Filter by FIT
        viewModel.setFilterCriteria(WorkoutFilterCriteria(source = WorkoutSource.FIT))
        advanceUntilIdle()
        assertEquals(1, viewModel.workouts.value.size)
        assertEquals("FIT Workout", viewModel.workouts.value[0].workoutName)

        // Clear filter
        viewModel.clearFilterCriteria()
        advanceUntilIdle()
        assertEquals(4, viewModel.workouts.value.size)
    }

    @Test
    fun testWorkoutsFlow_FilteredByOriginSourceAndSportConjunction() = runTest(testDispatcher) {
        val wTcxBike = createWorkout(1L, "TCX Bike", 10L, "Road Cycling", BSportType.BIKE, 2025, 50000.0, 3600L, source = WorkoutSource.TCX)
        val wTcxRun = createWorkout(2L, "TCX Run", 20L, "Running", BSportType.RUN, 2025, 10000.0, 3600L, source = WorkoutSource.TCX)
        val wTrackedBike = createWorkout(3L, "Tracked Bike", 10L, "Road Cycling", BSportType.BIKE, 2025, 50000.0, 3600L, source = WorkoutSource.TRACKED)
        allWorkoutsFlow.value = listOf(wTcxBike, wTcxRun, wTrackedBike)

        val viewModel = WorkoutSummariesViewModel(mockApplication, testDispatcher)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.workouts.collect()
        }
        advanceUntilIdle()

        // Filter by TCX AND Sport 10L
        viewModel.setFilterCriteria(WorkoutFilterCriteria(source = WorkoutSource.TCX, sportTypeId = 10L))
        advanceUntilIdle()
        assertEquals(1, viewModel.workouts.value.size)
        assertEquals("TCX Bike", viewModel.workouts.value[0].workoutName)
    }

    /**
     * TST-PER-048.5: Active cluster filter chip metadata updates on cluster rename, reassigns on merge,
     * and clears cleanly when the filtered cluster is deleted (REQ-PER-040.3).
     */
    @Test
    fun testClusterFilterCriteria_reconcilesOnRenameMergeAndDelete_TST_PER_048_5() = runTest(testDispatcher) {
        val viewModel = WorkoutSummariesViewModel(mockApplication, testDispatcher)
        advanceUntilIdle()

        viewModel.setFilterCriteria(WorkoutFilterCriteria(clusterId = 10L, clusterName = "Old Route"))
        advanceUntilIdle()

        // 1. Rename updates clusterName while preserving clusterId
        clusterMutationEventsFlow.emit(ClusterMutationEvent.Renamed(10L, "New Route"))
        advanceUntilIdle()
        assertEquals(10L, viewModel.filterCriteria.value.clusterId)
        assertEquals("New Route", viewModel.filterCriteria.value.clusterName)

        // 2. Merge updates clusterId & clusterName to target cluster
        clusterMutationEventsFlow.emit(ClusterMutationEvent.Merged(10L, 20L, "Unified Route"))
        advanceUntilIdle()
        assertEquals(20L, viewModel.filterCriteria.value.clusterId)
        assertEquals("Unified Route", viewModel.filterCriteria.value.clusterName)

        // 3. Delete clears active cluster filter
        clusterMutationEventsFlow.emit(ClusterMutationEvent.Deleted(20L))
        advanceUntilIdle()
        assertNull(viewModel.filterCriteria.value.clusterId)
        assertNull(viewModel.filterCriteria.value.clusterName)
    }

    /**
     * TST-PER-009 (REQ-PER-008): Precise Sport & Period Temporal Bound Filtering.
     * Verifies getFilteredWorkouts(bSportType, startTimeS, endTimeS) excludes both non-matching
     * sports inside the period window AND matching-sport workouts outside [startTimeS, endTimeS].
     */
    @Test
    fun testGetFilteredWorkouts_enforcesTemporalPeriodBoundsAndBSportType_TST_PER_009() = runTest(testDispatcher) {
        val windowStart = 5_000L
        val windowEnd = 10_000L
        // helper sets startTimeS = id * 1000L
        val bikeBeforeWindow = createWorkout(2L, "Bike Early", 10L, "MTB", BSportType.BIKE, 2025, 10_000.0, 1800L)
        val bikeInsideWindow = createWorkout(6L, "Bike In Period", 11L, "MTB", BSportType.BIKE, 2025, 25_000.0, 3600L)
        val runInsideWindow = createWorkout(7L, "Run In Period", 20L, "Trail Run", BSportType.RUN, 2025, 10_000.0, 2400L)
        val bikeAfterWindow = createWorkout(12L, "Bike Late", 10L, "MTB", BSportType.BIKE, 2025, 15_000.0, 2000L)

        allWorkoutsFlow.value = listOf(bikeBeforeWindow, bikeInsideWindow, runInsideWindow, bikeAfterWindow)

        val viewModel = WorkoutSummariesViewModel(mockApplication, testDispatcher)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.workouts.collect()
        }
        advanceUntilIdle()

        val filtered = viewModel.getFilteredWorkouts(
            bSportType = BSportType.BIKE,
            startTimeS = windowStart,
            endTimeS = windowEnd
        ).first { it.isNotEmpty() }

        assertEquals(1, filtered.size)
        assertEquals(6L, filtered.first().id)
        assertEquals(BSportType.BIKE, filtered.first().bSportType)
    }

    /**
     * TST-UNT-012 (REQ-PER-008): Verifies getFilteredWorkouts filters strictly by explicit sportTypeId
     * (Sub-Sport) when provided.
     */
    @Test
    fun testGetFilteredWorkouts_filtersBySubSportId_TST_UNT_012() = runTest(testDispatcher) {
        // TST-UNT-012
        val roadRide = createWorkout(1L, "Road Ride", 10L, "Road Cycling", BSportType.BIKE, 2025, 40_000.0, 3600L)
        val mtbRide = createWorkout(2L, "MTB Ride", 11L, "MTB", BSportType.BIKE, 2025, 25_000.0, 3600L)
        val runWorkout = createWorkout(3L, "Run", 20L, "Running", BSportType.RUN, 2025, 10_000.0, 2400L)
        allWorkoutsFlow.value = listOf(roadRide, mtbRide, runWorkout)

        val viewModel = WorkoutSummariesViewModel(mockApplication, testDispatcher)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.workouts.collect()
        }
        advanceUntilIdle()

        val filtered = viewModel.getFilteredWorkouts(
            bSportType = BSportType.BIKE,
            sportTypeId = 11L
        ).first { it.isNotEmpty() }

        assertEquals(1, filtered.size)
        assertEquals(2L, filtered.first().id)
        assertEquals(11L, filtered.first().sportId)
    }

    /**
     * TST-UNT-013 (REQ-PER-008): Verifies getFilteredWorkouts filters by base BSportType
     * across all sub-sports when sportTypeId is null.
     */
    @Test
    fun testGetFilteredWorkouts_filtersByBSportTypeWhenSportIdNull_TST_UNT_013() = runTest(testDispatcher) {
        // TST-UNT-013
        val roadRide = createWorkout(1L, "Road Ride", 10L, "Road Cycling", BSportType.BIKE, 2025, 40_000.0, 3600L)
        val mtbRide = createWorkout(2L, "MTB Ride", 11L, "MTB", BSportType.BIKE, 2025, 25_000.0, 3600L)
        val runWorkout = createWorkout(3L, "Run", 20L, "Running", BSportType.RUN, 2025, 10_000.0, 2400L)
        allWorkoutsFlow.value = listOf(roadRide, mtbRide, runWorkout)

        val viewModel = WorkoutSummariesViewModel(mockApplication, testDispatcher)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.workouts.collect()
        }
        advanceUntilIdle()

        val filtered = viewModel.getFilteredWorkouts(
            bSportType = BSportType.BIKE,
            sportTypeId = null
        ).first { it.isNotEmpty() }

        assertEquals(listOf(1L, 2L), filtered.map { it.id }.sorted())
    }

    @Test
    @Tst("TST-STB-038.2")
    fun testWorkoutsCombine_runsFilterAndSortOnDefaultDispatcherNotMain() = runTest(testDispatcher) {
        val observedThreads = java.util.Collections.synchronizedList(mutableListOf<String>())
        val workerExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread(r, "test-default-worker")
        }
        val workerDispatcher = workerExecutor.asCoroutineDispatcher()
        try {
            val w1 = createWorkout(1L, "Short", 1L, "Run", BSportType.RUN, 2025, 5_000.0, 1800L)
            val w2 = createWorkout(2L, "Long", 1L, "Run", BSportType.RUN, 2025, 15_000.0, 3600L)
            val spyCriteria = io.mockk.spyk(WorkoutFilterCriteria(sportTypeId = 1L))
            every { spyCriteria.matches(any()) } answers {
                observedThreads.add(Thread.currentThread().name)
                callOriginal()
            }
            allWorkoutsFlow.value = listOf(w1, w2)

            val viewModel = WorkoutSummariesViewModel(mockApplication, workerDispatcher)
            val emitted = kotlinx.coroutines.CompletableDeferred<List<WorkoutData>>()
            val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.workouts.collect { list ->
                    if (list.size == 2 && !emitted.isCompleted) emitted.complete(list)
                }
            }
            viewModel.setFilterCriteria(spyCriteria)
            advanceUntilIdle()
            val result = withContext(Dispatchers.Default.limitedParallelism(1)) {
                withTimeout(3_000L) { emitted.await() }
            }
            assertEquals(listOf(2L, 1L), result.map { it.id })
            assertTrue(
                "Filter/sort must execute on injected defaultDispatcher worker, saw: $observedThreads",
                observedThreads.isNotEmpty() && observedThreads.all { it.startsWith("test-default-worker") }
            )
            job.cancel()
        } finally {
            workerDispatcher.close()
            workerExecutor.shutdownNow()
        }
    }

    @Test
    @Tst("TST-STB-038.2")
    fun testFilterCriteria_dropsStaleInitialRestoreAndSelfEcho_propagatesExternalClearWhenIdle() = runTest(testDispatcher) {
        val dataStoreFlow = MutableSharedFlow<WorkoutFilterCriteria>(extraBufferCapacity = 16)
        val persistedWrites = mutableListOf<WorkoutFilterCriteria>()
        val mockPref = mockk<MyPreferenceManager>(relaxed = true)
        every { mockPref.workoutFilterCriteriaFlow } returns dataStoreFlow
        coEvery { mockPref.setWorkoutFilterCriteria(any()) } coAnswers {
            persistedWrites.add(firstArg())
        }
        every { mockPref.isCompactViewFlow } returns flowOf(false)
        MyPreferenceManager.setInstanceForTesting(mockPref)

        val viewModel = WorkoutSummariesViewModel(mockApplication, testDispatcher)
        val editA = WorkoutFilterCriteria(sportTypeId = 1L)
        val editB = WorkoutFilterCriteria(sportTypeId = 2L)

        // Early local edit before initial DataStore emission arrives
        viewModel.setFilterCriteria(editA)
        viewModel.setFilterCriteria(editB)
        advanceUntilIdle()

        // 1. Delayed initial restore (stale persisted filter) must NOT overwrite editB
        dataStoreFlow.emit(WorkoutFilterCriteria(year = 2020))
        advanceUntilIdle()
        assertEquals(editB, viewModel.filterCriteria.value)

        // 2. Stale self-echo of editA arriving after editB completed must NOT overwrite editB
        dataStoreFlow.emit(editA)
        advanceUntilIdle()
        assertEquals(editB, viewModel.filterCriteria.value)

        // 3. Self-echo of editB drains the unacked queue cleanly
        dataStoreFlow.emit(editB)
        advanceUntilIdle()
        assertEquals(editB, viewModel.filterCriteria.value)

        // 4. External clear (e.g., MainActivityWithNavigation drawer navigation) propagates when idle
        dataStoreFlow.emit(WorkoutFilterCriteria())
        advanceUntilIdle()
        assertEquals(WorkoutFilterCriteria(), viewModel.filterCriteria.value)

        // 5. clearFilterCriteria() persists via suspend setWorkoutFilterCriteria(empty)
        viewModel.clearFilterCriteria()
        advanceUntilIdle()
        assertEquals(WorkoutFilterCriteria(), persistedWrites.last())
    }

    @Test
    @Tst("TST-STB-038.2")
    fun testSaveAsRoute_rethrowsCancellationExceptionWithoutWritingFalseStatus() = runTest(testDispatcher) {
        val workout = createWorkout(9L, "Cancel Route", 1L, "Bike", BSportType.BIKE, 2025, 20_000.0, 3600L)
        coEvery { mockWorkoutRepo.saveAsRoute(workout) } throws kotlinx.coroutines.CancellationException("cancelled")

        val viewModel = WorkoutSummariesViewModel(mockApplication, testDispatcher)
        viewModel.saveAsRoute(workout)
        advanceUntilIdle()

        assertNull("CancellationException must not be swallowed into saveRouteStatus=false", viewModel.saveRouteStatus.value)
    }

    @Test
    @Tst("TST-SPT-009")
    fun testWorkoutsFlow_filteredByPolarRadarWorkoutIdsAndClearedCleanly() = runTest(testDispatcher) {
        val dataStoreFlow = MutableSharedFlow<WorkoutFilterCriteria>(extraBufferCapacity = 16)
        val mockPref = mockk<MyPreferenceManager>(relaxed = true)
        every { mockPref.workoutFilterCriteriaFlow } returns dataStoreFlow
        coEvery { mockPref.setWorkoutFilterCriteria(any()) } coAnswers {
            val written = firstArg<WorkoutFilterCriteria>()
            dataStoreFlow.emit(WorkoutFilterCriteria.fromJson(written.toJson()))
        }
        every { mockPref.isCompactViewFlow } returns flowOf(false)
        MyPreferenceManager.setInstanceForTesting(mockPref)

        val w1 = createWorkout(101L, "Home Commute", 10L, "Road Cycling", BSportType.BIKE, 2025, 18_000.0, 2400L)
        val w2 = createWorkout(202L, "Sella Ronda 1", 10L, "Road Cycling", BSportType.BIKE, 2025, 58_000.0, 10800L)
        val w3 = createWorkout(303L, "Lake Run", 20L, "Running", BSportType.RUN, 2025, 12_000.0, 3200L)
        val w4 = createWorkout(404L, "Sella Ronda 2", 10L, "Road Cycling", BSportType.BIKE, 2026, 61_000.0, 11400L)
        allWorkoutsFlow.value = listOf(w1, w2, w3, w4)

        val viewModel = WorkoutSummariesViewModel(mockApplication, testDispatcher)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.workouts.collect()
        }
        advanceUntilIdle()
        assertEquals(4, viewModel.workouts.value.size)

        val radarCriteria = WorkoutFilterCriteria(
            workoutIds = setOf(202L, 404L),
            workoutIdsLabel = "Sella Ronda Epic"
        )
        viewModel.setFilterCriteria(radarCriteria)
        advanceUntilIdle()

        assertEquals(listOf(404L, 202L), viewModel.workouts.value.map { it.id })
        assertEquals(radarCriteria, viewModel.filterCriteria.value)

        // Removing the Polar Radar chip restores all workouts
        viewModel.updateFilterCriteria { it.copy(workoutIds = null, workoutIdsLabel = null) }
        advanceUntilIdle()
        assertEquals(4, viewModel.workouts.value.size)
        assertTrue(viewModel.filterCriteria.value.isEmpty)
    }
}
