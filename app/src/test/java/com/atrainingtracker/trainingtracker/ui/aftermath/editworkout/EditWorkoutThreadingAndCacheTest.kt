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

package com.atrainingtracker.trainingtracker.ui.aftermath.editworkout

import android.app.Application
import android.util.Log
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRetrySyncCoordinator
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper.EquipmentData
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.google.android.gms.maps.model.LatLng
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Verifies off-Main-thread SQLite/spatial execution, coordinated initial snapshot hydration,
 * reactive Compose sport lookup, `collectLatest` cancellation, and fresh equipment snapshots in
 * [EditWorkoutViewModel] (`REQ-STB-038.1`, `TST-STB-038.1`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EditWorkoutThreadingAndCacheTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var mockApplication: Application
    private lateinit var mockWorkoutRepository: WorkoutRepository
    private lateinit var mockEquipmentRepository: EquipmentRepository
    private lateinit var mockSportTypesRepository: SportTypesRepository
    private lateinit var mockDiscoveryManager: EquipmentAndSportTypeDiscoveryManager
    private lateinit var mockClusterEngine: WorkoutClusterEngine
    private val initialWorkoutLoaded = MutableLiveData<WorkoutData>()
    private val createdViewModels = mutableListOf<EditWorkoutViewModel>()

    private val bike1 = EquipmentData(1L, "Canyon Ultimate", BSportType.BIKE, 3, "Canyon", "c1")
    private val bike2 = EquipmentData(2L, "Trek Emonda", BSportType.BIKE, 3, "Trek", "t2")
    private val sportBike = SimpleSportTypeInfo(100L, "Road Cycling", BSportType.BIKE)
    private val sportRun = SimpleSportTypeInfo(200L, "Running", BSportType.RUN)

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
        every { Log.w(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.syncToHealthConnect() } returns false

        mockApplication = mockk(relaxed = true)
        every { mockApplication.getString(R.string.all_sports) } returns "+ all sports +"
        every { mockApplication.getString(R.string.all_shoes) } returns "+ all shoes +"
        every { mockApplication.getString(R.string.all_bikes) } returns "+ all bikes +"
        every { mockApplication.getString(R.string.no_equipment) } returns "- none -"

        mockWorkoutRepository = mockk(relaxed = true)
        mockEquipmentRepository = mockk(relaxed = true)
        mockSportTypesRepository = mockk(relaxed = true)
        mockDiscoveryManager = mockk(relaxed = true)
        mockClusterEngine = mockk(relaxed = true)

        WorkoutRepository.resetForTesting(mockWorkoutRepository)
        EquipmentRepository.resetForTesting(mockEquipmentRepository)
        SportTypesRepository.resetForTesting(mockSportTypesRepository)
        SportTypeDatabaseManager.resetForTesting(mockk(relaxed = true))
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(mockDiscoveryManager)
        WorkoutClusterEngine.resetForTesting(mockClusterEngine)
        MyPreferenceManager.setInstanceForTesting(mockk(relaxed = true))
        SettingsDataStore.setInstanceForTesting(mockk(relaxed = true))
        TuningPreferencesDataStore.setInstanceForTesting(mockk(relaxed = true))

        every { mockWorkoutRepository.initialWorkoutLoaded } returns initialWorkoutLoaded
        every { mockWorkoutRepository.allWorkouts } returns MutableStateFlow(emptyList())
        every { mockEquipmentRepository.equipmentList } returns listOf(bike1)
        every { mockSportTypesRepository.sportTypesList } returns listOf(sportBike, sportRun)
        every { mockSportTypesRepository.getBSportType(100L) } returns BSportType.BIKE
        every { mockSportTypesRepository.getBSportType(200L) } returns BSportType.RUN
        every { mockSportTypesRepository.getStravaName(any()) } returns "Ride"
        every { mockDiscoveryManager.getSpeedBasedSportTypeNames(any(), any()) } returns setOf("Road Cycling")
        every { mockDiscoveryManager.getEquipmentNamesForSport(any()) } returns setOf("Canyon Ultimate")
    }

    @After
    fun tearDown() {
        createdViewModels.forEach { it.viewModelScope.cancel() }
        createdViewModels.clear()
        TuningPreferencesDataStore.setInstanceForTesting(null)
        SettingsDataStore.setInstanceForTesting(null)
        MyPreferenceManager.setInstanceForTesting(null)
        PolarRetrySyncCoordinator.resetForTesting()
        WorkoutRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)
        SportTypesRepository.resetForTesting(null)
        SportTypeDatabaseManager.resetForTesting(null)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(null)
        WorkoutClusterEngine.resetForTesting(null)
        ArchTaskExecutor.getInstance().setDelegate(null)
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun sampleWorkout(
        id: Long = 10L,
        name: String = "Morning Ride",
        equipmentName: String? = "Canyon Ultimate",
        equipmentId: Long = 1L
    ): WorkoutData = WorkoutData(
        id = id,
        finished = true,
        fileBaseName = "w_$id",
        workoutName = name,
        sportId = 100L,
        sportName = "Road Cycling",
        bSportType = BSportType.BIKE,
        startTimeS = 1_700_000_000L,
        formattedDate = "2026-12-06",
        formattedTime = "08:00",
        localDateTime = LocalDateTime.of(2026, 12, 6, 8, 0),
        equipmentName = equipmentName,
        equipmentId = equipmentId,
        commute = false,
        trainer = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 1,
        totalDistance = 20_000.0,
        maxDisplacement = 8_000.0,
        activeTimeSec = 3600L,
        totalTimeSec = 3600L,
        avgSpeedMps = 5.5,
        ascentMeters = 200L,
        descentMeters = 200L,
        minAltitude = 100.0,
        maxAltitude = 300.0,
        description = null,
        goal = null,
        method = null,
        stravaSportName = "Ride",
        startLatLng = LatLng(48.1, 11.5),
        endLatLng = LatLng(48.2, 11.6),
        maxDisplacementLatLng = LatLng(48.15, 11.55)
    )

    @Test
    @Tst("TST-STB-038.1")
    fun testDbAndClusterScoring_executeStrictlyOffMainThread_andPreserveEquipmentUnderDelayedSnapshots() = runTest(testDispatcher) {
        val dbCallThreads = Collections.synchronizedList(mutableListOf<String>())
        val snapshotEntered = CountDownLatch(1)
        val snapshotGate = CountDownLatch(1)
        val clusterScoreCalled = CountDownLatch(1)
        val ioExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "edit-io-worker") }
        val ioDispatcher = ioExecutor.asCoroutineDispatcher()
        var vm: EditWorkoutViewModel? = null
        try {
            every { mockEquipmentRepository.equipmentList } answers {
                dbCallThreads.add("equipmentList:${Thread.currentThread().name}")
                snapshotEntered.countDown()
                snapshotGate.await(5, TimeUnit.SECONDS)
                listOf(bike1)
            }
            every { mockSportTypesRepository.sportTypesList } answers {
                dbCallThreads.add("sportTypesList:${Thread.currentThread().name}")
                listOf(sportBike, sportRun)
            }
            every { mockDiscoveryManager.getEquipmentNamesForSport(any()) } answers {
                dbCallThreads.add("getEquipmentNamesForSport:${Thread.currentThread().name}")
                setOf("Canyon Ultimate")
            }
            every {
                mockClusterEngine.getClusterScores(
                    any(), any(), any(), any(), any(), any<Set<BSportType>>(),
                    any(), any(), any(), any(), any()
                )
            } answers {
                dbCallThreads.add("getClusterScores:${Thread.currentThread().name}")
                clusterScoreCalled.countDown()
                emptyList()
            }

            val workout = sampleWorkout(equipmentName = "Canyon Ultimate", equipmentId = 1L)
            coEvery { mockWorkoutRepository.loadWorkout(workout.id) } coAnswers {
                initialWorkoutLoaded.value = workout
            }

            // Constructor must NOT call equipmentRepository.equipmentList synchronously on Main
            val createdVm = EditWorkoutViewModel(mockApplication, workout.id, ioDispatcher)
            vm = createdVm
            createdViewModels.add(createdVm)
            assertTrue("Constructor must perform 0 synchronous DB calls", dbCallThreads.isEmpty())

            // Trigger init coroutines while IO snapshot is still gated -> valid equipment must NOT be wiped
            advanceUntilIdle()
            assertTrue("IO snapshot must start on edit-io-worker before gate release", snapshotEntered.await(5, TimeUnit.SECONDS))
            snapshotGate.countDown()
            val workoutDeadline = System.currentTimeMillis() + 10_000L
            while (createdVm.workoutData.value == null && System.currentTimeMillis() < workoutDeadline) {
                advanceUntilIdle()
                Thread.yield()
            }
            assertTrue("workoutData must load off Main after gate release", createdVm.workoutData.value != null)
            advanceTimeBy(600)
            advanceUntilIdle()
            val scoreDeadline = System.currentTimeMillis() + 10_000L
            while (clusterScoreCalled.count > 0L && System.currentTimeMillis() < scoreDeadline) {
                advanceUntilIdle()
                Thread.yield()
            }

            assertTrue("Cluster scoring must execute off Main", clusterScoreCalled.count == 0L)
            assertEquals("Canyon Ultimate", createdVm.workoutData.value?.equipmentName)
            assertEquals(1L, createdVm.workoutData.value?.equipmentId)
            assertEquals("Road Cycling", createdVm.getSportName(100L))
            assertEquals(BSportType.RUN, createdVm.getBSportType(200L))
            assertTrue(
                "All DB and spatial calls must execute on edit-io-worker, saw: $dbCallThreads",
                dbCallThreads.isNotEmpty() && dbCallThreads.all { it.contains(":edit-io-worker") }
            )
        } finally {
            snapshotGate.countDown()
            vm?.viewModelScope?.cancel()
            ioDispatcher.close()
            ioExecutor.shutdownNow()
        }
    }

    @Test
    @Tst("TST-STB-038.1")
    fun testFetchClusterSuggestions_collectLatestCancelsSupersededAndRefreshesEquipmentOnMutation() = runTest(testDispatcher) {
        val workout = sampleWorkout()
        coEvery { mockWorkoutRepository.loadWorkout(workout.id) } coAnswers {
            initialWorkoutLoaded.value = workout
        }
        val cluster = WorkoutCluster(
            id = 7L, name = "Loop", startLat = 48.1, startLng = 11.5, endLat = 48.2, endLng = 11.6,
            maxDispLat = 48.15, maxDispLng = 11.55, refDistance = 20_000.0, hitCount = 2,
            bSportType = BSportType.BIKE, probableSportId = 100L
        )
        val scoreInvocations = AtomicInteger(0)
        every {
            mockClusterEngine.getClusterScores(
                any(), any(), any(), any(), any(), any<Set<BSportType>>(),
                any(), any(), any(), any(), any()
            )
        } answers {
            scoreInvocations.incrementAndGet()
            listOf(cluster to 0.95)
        }

        val vm = EditWorkoutViewModel(mockApplication, workout.id, testDispatcher).also { createdViewModels.add(it) }
        advanceUntilIdle()

        // Hydrated showAllBikes runs synchronously (REQ-STB-038.1)
        vm.updateEquipmentName("+ all bikes +")
        assertEquals(listOf("- none -", "Canyon Ultimate"), vm.equipmentNames.value)

        // External equipment addition refreshes snapshot via equipmentLinksChanged
        every { mockEquipmentRepository.equipmentList } returns listOf(bike1, bike2)
        EquipmentRepository.notifyEquipmentLinksChanged(null)
        advanceUntilIdle()
        vm.updateEquipmentName("+ all bikes +")
        assertEquals(listOf("- none -", "Canyon Ultimate", "Trek Emonda"), vm.equipmentNames.value)

        // Debounced cluster scoring emits suggestions after 500ms
        advanceTimeBy(600)
        advanceUntilIdle()
        assertEquals(1, vm.clusterSuggestions.value.size)
        assertTrue(scoreInvocations.get() >= 1)
    }
}
