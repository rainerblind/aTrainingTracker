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

package com.atrainingtracker.trainingtracker.ui.aftermath.milestones

import android.app.Application
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime

/**
 * Pure JVM unit tests for [RacesAndEpicsViewModel] off-main-thread batched photo caching,
 * re-entry refresh, and transient IO failure recovery (`REQ-REV-019.6`, `TST-REV-020.5`, `ATT-9843`).
 */
// Linked test specs: TST-REV-020
@OptIn(ExperimentalCoroutinesApi::class)
class RacesAndEpicsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var application: Application
    private lateinit var workoutRepo: WorkoutRepository
    private lateinit var workoutsFlow: MutableStateFlow<List<WorkoutData>>

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        application = mockk(relaxed = true)
        workoutRepo = mockk(relaxed = true)
        workoutsFlow = MutableStateFlow(emptyList())

        mockkObject(WorkoutRepository)
        every { WorkoutRepository.getInstance(application) } returns workoutRepo
        every { workoutRepo.allWorkouts } returns workoutsFlow
        every { workoutRepo.raceResultsVersion } returns MutableStateFlow(0L)
        every { workoutRepo.getAllRaceResults() } returns emptyList()
    }

    @After
    fun tearDown() {
        unmockkAll()
        Dispatchers.resetMain()
    }

    private fun sampleRace(id: Long): WorkoutData = WorkoutData(
        id = id,
        finished = true,
        fileBaseName = "race_$id",
        workoutName = "Race $id",
        sportId = 1L,
        sportName = "Running",
        bSportType = BSportType.RUN,
        startTimeS = 1_760_000_000L + id,
        formattedDate = "12.10.2026",
        formattedTime = "09:00",
        localDateTime = LocalDateTime.of(2026, 10, 12, 9, 0),
        equipmentName = null,
        equipmentId = -1L,
        commute = false,
        trainer = false,
        race = true,
        epic = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = 10_000.0,
        maxDisplacement = null,
        activeTimeSec = 2_400L,
        totalTimeSec = 2_400L,
        avgSpeedMps = 4.16,
        ascentMeters = 50L,
        descentMeters = 50L,
        minAltitude = null,
        maxAltitude = null,
        description = null,
        goal = null,
        method = null,
        stravaSportName = "Run"
    )

    @Test
    fun loadWorkoutsIfNeeded_reloadsPhotosEvenWhenMilestoneIdsUnchanged() = runTest(testDispatcher) {
        val photo1 = WorkoutPhotoEntry(id = 1L, workoutId = 10L, filePath = "/tmp/p1.jpg")
        val photo2 = WorkoutPhotoEntry(id = 2L, workoutId = 10L, filePath = "/tmp/p2.jpg")
        var currentPhotos = mapOf(10L to listOf(photo1))
        every { workoutRepo.getWorkoutPhotosForWorkouts(any(), any()) } answers { currentPhotos }

        workoutsFlow.value = listOf(sampleRace(10L))
        val viewModel = RacesAndEpicsViewModel(application, testDispatcher)
        val collector = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        assertEquals(listOf(photo1), viewModel.uiState.value.workoutPhotos[10L])

        // Simulate adding a new photo externally while the milestone ID set {10L} stays identical
        currentPhotos = mapOf(10L to listOf(photo1, photo2))
        viewModel.loadWorkoutsIfNeeded()
        advanceUntilIdle()

        assertEquals(listOf(photo1, photo2), viewModel.uiState.value.workoutPhotos[10L])
        collector.cancel()
    }

    @Test
    fun transientPhotoLoadFailure_preservesExistingPhotosAndDoesNotPoisonRetry() = runTest(testDispatcher) {
        val photo1 = WorkoutPhotoEntry(id = 1L, workoutId = 10L, filePath = "/tmp/p1.jpg")
        val photo2 = WorkoutPhotoEntry(id = 2L, workoutId = 20L, filePath = "/tmp/p2.jpg")
        var shouldFail = false
        every { workoutRepo.getWorkoutPhotosForWorkouts(any(), any()) } answers {
            if (shouldFail) throw IllegalStateException("Transient SQLITE_BUSY")
            val requested = firstArg<Collection<Long>>()
            buildMap {
                if (10L in requested) put(10L, listOf(photo1))
                if (20L in requested) put(20L, listOf(photo2))
            }
        }

        workoutsFlow.value = listOf(sampleRace(10L))
        val viewModel = RacesAndEpicsViewModel(application, testDispatcher)
        val collector = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        assertEquals(listOf(photo1), viewModel.uiState.value.workoutPhotos[10L])

        // Expand milestone set to {10L, 20L} while DB fails transiently
        shouldFail = true
        workoutsFlow.value = listOf(sampleRace(10L), sampleRace(20L))
        advanceUntilIdle()
        assertEquals(listOf(photo1), viewModel.uiState.value.workoutPhotos[10L])

        // Once DB recovers, a non-forced refresh MUST retry because lastLoadedPhotoWorkoutIds was not poisoned
        shouldFail = false
        viewModel.refreshMilestonePhotos(force = false)
        advanceUntilIdle()
        assertEquals(listOf(photo1), viewModel.uiState.value.workoutPhotos[10L])
        assertEquals(listOf(photo2), viewModel.uiState.value.workoutPhotos[20L])
        collector.cancel()
    }

    @Test
    @Tst("TST-REV-026.2")
    fun selectListSport_updatesSelectedListSportStateFlow() = runTest(testDispatcher) {
        val viewModel = RacesAndEpicsViewModel(application, testDispatcher)
        assertNull(viewModel.selectedListSport.value)

        viewModel.selectListSport(RaceSportType.TRIATHLON)
        assertEquals(RaceSportType.TRIATHLON, viewModel.selectedListSport.value)

        viewModel.selectListSport(RaceSportType.RUN)
        assertEquals(RaceSportType.RUN, viewModel.selectedListSport.value)

        viewModel.selectListSport(null)
        assertNull(viewModel.selectedListSport.value)
    }
}
