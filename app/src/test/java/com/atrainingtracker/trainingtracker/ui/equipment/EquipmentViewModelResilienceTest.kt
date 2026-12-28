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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.ui.equipment

import android.app.Application
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.FootPodCalibrationRecord
import com.atrainingtracker.trainingtracker.database.FootPodCalibrationSource
import com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.monetization.GarageLeagueDetector
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutStatsSummary
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Concurrency, off-main-thread query, dispatcher injection, cancellation propagation, and name
 * validation tests for [EquipmentViewModel] (`REQ-UI-2817.1`, `REQ-UI-2817.2`, `REQ-UI-2817.4`,
 * `TST-UI-2817.1`, `TST-UI-2817.2`, `ATT-10268`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EquipmentViewModelResilienceTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var mockApplication: Application
    private lateinit var mockEquipmentRepo: EquipmentRepository
    private lateinit var mockSportRepo: SportTypesRepository
    private lateinit var mockDeviceRepo: DeviceDataRepository
    private lateinit var mockWorkoutRepo: WorkoutRepository
    private lateinit var mockGarageDetector: GarageLeagueDetector
    private lateinit var mockPrefs: android.content.SharedPreferences

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)

        mockkStatic(android.util.Log::class)
        every { android.util.Log.d(any<String>(), any<String>()) } returns 0
        every { android.util.Log.i(any<String>(), any<String>()) } returns 0
        every { android.util.Log.w(any<String>(), any<String>()) } returns 0
        every { android.util.Log.w(any<String>(), any<String>(), any()) } returns 0
        every { android.util.Log.e(any<String>(), any<String>()) } returns 0
        every { android.util.Log.e(any<String>(), any<String>(), any()) } returns 0

        mockPrefs = mockk(relaxed = true)
        every { mockPrefs.getString(any(), any()) } returns "METRIC"
        setStaticField(TrainingApplication::class.java, "cSharedPreferences", mockPrefs)

        mockApplication = mockk(relaxed = true)
        every { mockApplication.getString(R.string.stats_this_week) } returns "This Week"
        every { mockApplication.getString(R.string.stats_last_week) } returns "Last Week"
        every { mockApplication.getString(R.string.stats_this_month) } returns "This Month"
        every { mockApplication.getString(R.string.stats_last_month) } returns "Last Month"
        every { mockApplication.getString(R.string.stats_this_year) } returns "This Year"
        every { mockApplication.getString(R.string.stats_total) } returns "Total"

        mockEquipmentRepo = mockk(relaxed = true)
        mockSportRepo = mockk(relaxed = true)
        mockDeviceRepo = mockk(relaxed = true)
        mockWorkoutRepo = mockk(relaxed = true)
        mockGarageDetector = mockk(relaxed = true)

        every { mockEquipmentRepo.getEquipmentItems(any<BSportType>()) } returns emptyList()
        every { mockWorkoutRepo.workoutMutationEvents } returns MutableSharedFlow()
        every { mockWorkoutRepo.getEquipmentStats(any()) } returns WorkoutStatsSummary()
        every { mockWorkoutRepo.getEquipmentStatsForPeriod(any(), any(), any()) } returns WorkoutStatsSummary()
        coEvery { mockGarageDetector.evaluateNudge() } returns null
    }

    @After
    fun tearDown() {
        setStaticField(TrainingApplication::class.java, "cSharedPreferences", null)
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun setStaticField(clazz: Class<*>, fieldName: String, value: Any?) {
        val field = clazz.getDeclaredField(fieldName)
        field.isAccessible = true
        field.set(null, value)
    }

    private fun createViewModel(dispatcher: CoroutineDispatcher = testDispatcher): EquipmentViewModel =
        EquipmentViewModel(
            application = mockApplication,
            ioDispatcher = dispatcher,
            equipmentRepository = mockEquipmentRepo,
            sportTypesRepository = mockSportRepo,
            deviceDataRepository = mockDeviceRepo,
            workoutRepository = mockWorkoutRepo,
            syncStatusFlow = MutableStateFlow(false),
            garageLeagueDetector = mockGarageDetector
        )

    private fun sampleItem(id: Long, name: String): EquipmentItem = EquipmentItem(
        id = id,
        name = name,
        linkedDeviceIds = emptyList(),
        linkedDeviceNames = "",
        linkedSportTypeIds = emptyList(),
        linkedSportTypeNames = "",
        frameType = 3,
        stravaName = null,
        stravaId = null,
        firstUsed = "2026-01-10",
        lastUsed = "2026-12-01",
        statsData = StatsData(
            primaryTitle = name,
            secondaryTitle = "Total",
            totalWorkouts = 12,
            totalDistanceWithUnits = "420 km",
            timeWithUnits = "15:00",
            totalAscentWithUnits = "3200 m",
            filterEquipmentId = id
        )
    )

    @Test
    @Tst("TST-UI-2817.1")
    fun loadDetailedStats_offloadsToIoCancelsSupersededAndClearsOnDismiss_tstUi2817_1() {
        val bikeA = sampleItem(10L, "Gravel A")
        val bikeB = sampleItem(20L, "Road B")
        every {
            mockWorkoutRepo.getEquipmentStatsForPeriod(20L, any(), any())
        } returns WorkoutStatsSummary(
            totalDistanceM = 120_000.0,
            totalActiveTimeS = 14_400L,
            totalAscentM = 1_100,
            count = 3
        )

        val viewModel = createViewModel()
        testDispatcher.scheduler.advanceUntilIdle()

        // Tapping stats MUST NOT execute synchronous SQLite queries on caller thread
        viewModel.loadDetailedStats(bikeA)
        verify(exactly = 0) { mockWorkoutRepo.getEquipmentStatsForPeriod(any(), any(), any()) }
        assertNull(viewModel.detailedStatsSheet.value)

        // Rapid second tap cancels Bike A and loads Bike B
        viewModel.loadDetailedStats(bikeB)
        testDispatcher.scheduler.advanceUntilIdle()

        verify(exactly = 0) { mockWorkoutRepo.getEquipmentStatsForPeriod(10L, any(), any()) }
        val sheet = viewModel.detailedStatsSheet.value
        assertEquals("Road B", sheet?.first)
        assertEquals(bikeB.statsData, sheet?.second?.firstOrNull())
        assertTrue("Expected total + period stats entries", (sheet?.second?.size ?: 0) >= 2)

        // Dismiss clears sheet and cancels subsequent in-flight loads
        viewModel.dismissDetailedStats()
        assertNull(viewModel.detailedStatsSheet.value)

        viewModel.loadDetailedStats(bikeA)
        viewModel.dismissDetailedStats()
        testDispatcher.scheduler.advanceUntilIdle()
        assertNull("Dismissed load must never reopen detailedStatsSheet", viewModel.detailedStatsSheet.value)
        verify(exactly = 0) { mockWorkoutRepo.getEquipmentStatsForPeriod(10L, any(), any()) }
    }

    @Test
    @Tst("TST-UI-2817.1")
    fun sportTypesStateFlows_hydrateOnIoAndStayCachedAcrossReads_tstUi2817_1() {
        val roadBike = SimpleSportTypeInfo(1L, "Road", BSportType.BIKE)
        val gravelBike = SimpleSportTypeInfo(2L, "Gravel", BSportType.BIKE)
        val trailRun = SimpleSportTypeInfo(3L, "Trail", BSportType.RUN)
        every { mockSportRepo.getSportTypes(BSportType.BIKE) } returns listOf(roadBike)
        every { mockSportRepo.getSportTypes(BSportType.RUN) } returns listOf(trailRun)

        val viewModel = createViewModel()

        // Before ioDispatcher runs, cached StateFlows are empty and zero SQLite reads have occurred
        assertTrue(viewModel.bikeSportTypes.value.isEmpty())
        assertTrue(viewModel.runSportTypes.value.isEmpty())
        assertTrue(viewModel.bikeSensors.value.isEmpty())
        assertTrue(viewModel.shoeSensors.value.isEmpty())
        verify(exactly = 0) { mockSportRepo.getSportTypes(any()) }
        verify(exactly = 0) { mockDeviceRepo.getSensorsForSportType(any()) }

        // Hydrate on ioDispatcher
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf(roadBike), viewModel.bikeSportTypes.value)
        assertEquals(listOf(trailRun), viewModel.runSportTypes.value)
        verify(exactly = 1) { mockSportRepo.getSportTypes(BSportType.BIKE) }
        verify(exactly = 1) { mockSportRepo.getSportTypes(BSportType.RUN) }

        // Repeated UI reads during recomposition hit StateFlow cache with ZERO extra SQLite queries
        repeat(5) {
            assertEquals(listOf(roadBike), viewModel.bikeSportTypes.value)
            assertEquals(listOf(trailRun), viewModel.runSportTypes.value)
        }
        verify(exactly = 1) { mockSportRepo.getSportTypes(BSportType.BIKE) }
        verify(exactly = 1) { mockSportRepo.getSportTypes(BSportType.RUN) }

        // External sport-type mutation re-hydrates StateFlows asynchronously
        every { mockSportRepo.getSportTypes(BSportType.BIKE) } returns listOf(roadBike, gravelBike)
        SportTypesRepository.notifySportTypesChanged()
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf(roadBike, gravelBike), viewModel.bikeSportTypes.value)
        verify(exactly = 2) { mockSportRepo.getSportTypes(BSportType.BIKE) }
    }

    @Test
    @Tst("TST-UI-2817.2")
    fun historyObservers_synchronizeSwitchAndLateRefreshWithoutStaleOverwrite_tstUi2817_2() {
        val executor = Executors.newFixedThreadPool(2)
        val poolDispatcher = executor.asCoroutineDispatcher()
        try {
            val bikeAEntered = CountDownLatch(1)
            val releaseBikeA = CountDownLatch(1)
            val bikeAExited = CountDownLatch(1)
            val bikeBDone = CountDownLatch(1)
            val shoeAEntered = CountDownLatch(1)
            val releaseShoeA = CountDownLatch(1)
            val shoeAExited = CountDownLatch(1)
            val shoeBDone = CountDownLatch(1)

            val bikeARecord = WheelCircumferenceRecord(1L, 101L, 1_000L, WheelPosition.FRONT, 2110)
            val bikeBRecord = WheelCircumferenceRecord(2L, 202L, 2_000L, WheelPosition.REAR, 2140)
            val shoeARecord = FootPodCalibrationRecord(1L, 91L, 301L, 1_000L, 1.01, FootPodCalibrationSource.ONLINE_GNSS)
            val shoeBRecord = FootPodCalibrationRecord(2L, 92L, 402L, 2_000L, 0.99, FootPodCalibrationSource.ONLINE_GNSS)

            every { mockEquipmentRepo.getCircumferenceHistory(101L) } answers {
                try {
                    bikeAEntered.countDown()
                    releaseBikeA.await(2, TimeUnit.SECONDS)
                    listOf(bikeARecord)
                } finally {
                    bikeAExited.countDown()
                }
            }
            every { mockEquipmentRepo.getCircumferenceHistory(202L) } answers {
                bikeBDone.countDown()
                listOf(bikeBRecord)
            }
            every { mockEquipmentRepo.getFootPodCalibrationHistoryForEquipment(301L) } answers {
                try {
                    shoeAEntered.countDown()
                    releaseShoeA.await(2, TimeUnit.SECONDS)
                    listOf(shoeARecord)
                } finally {
                    shoeAExited.countDown()
                }
            }
            every { mockEquipmentRepo.getFootPodCalibrationHistoryForEquipment(402L) } answers {
                shoeBDone.countDown()
                listOf(shoeBRecord)
            }

            val viewModel = createViewModel(dispatcher = poolDispatcher)

            // Start slow Bike A load, switch to Bike B while Bike A is blocked in SQLite, then release Bike A
            viewModel.observeCircumferenceHistory(101L)
            assertTrue("Bike A query should start", bikeAEntered.await(2, TimeUnit.SECONDS))
            viewModel.observeCircumferenceHistory(202L)
            assertTrue("Bike B query should execute", bikeBDone.await(2, TimeUnit.SECONDS))
            releaseBikeA.countDown()

            awaitCondition { viewModel.selectedCircumferenceHistory.value == listOf(bikeBRecord) }
            assertTrue("Bike A query should finish", bikeAExited.await(2, TimeUnit.SECONDS))
            testDispatcher.scheduler.advanceUntilIdle()
            assertEquals(
                "Late Bike A load must never overwrite Bike B circumference history",
                listOf(bikeBRecord),
                viewModel.selectedCircumferenceHistory.value
            )

            // Same race check for foot-pod calibration observer
            viewModel.observeFootPodCalibrationHistory(301L)
            assertTrue("Shoe A query should start", shoeAEntered.await(2, TimeUnit.SECONDS))
            viewModel.observeFootPodCalibrationHistory(402L)
            assertTrue("Shoe B query should execute", shoeBDone.await(2, TimeUnit.SECONDS))
            releaseShoeA.countDown()

            awaitCondition { viewModel.selectedFootPodCalibrationHistory.value == listOf(shoeBRecord) }
            assertTrue("Shoe A query should finish", shoeAExited.await(2, TimeUnit.SECONDS))
            testDispatcher.scheduler.advanceUntilIdle()
            assertEquals(
                "Late Shoe A load must never overwrite Shoe B foot-pod history",
                listOf(shoeBRecord),
                viewModel.selectedFootPodCalibrationHistory.value
            )

            viewModel.observeCircumferenceHistory(null)
            viewModel.observeFootPodCalibrationHistory(null)
            assertTrue(viewModel.selectedCircumferenceHistory.value.isEmpty())
            assertTrue(viewModel.selectedFootPodCalibrationHistory.value.isEmpty())
        } finally {
            poolDispatcher.close()
            executor.shutdownNow()
        }
    }

    @Test
    @Tst("TST-UI-2817.2")
    fun deleteEquipment_usesInjectedIoDispatcherAndCheckGarageNudgeRethrowsCancellation_tstUi2817_2() {
        val viewModel = createViewModel()
        testDispatcher.scheduler.advanceUntilIdle()

        val bike = sampleItem(77L, "Old Bike")
        viewModel.deleteEquipment(bike)
        // Must NOT run eagerly on Dispatchers.IO before testDispatcher advances
        verify(exactly = 0) { mockEquipmentRepo.deleteEquipment(any()) }

        testDispatcher.scheduler.advanceUntilIdle()
        verify(exactly = 1) { mockEquipmentRepo.deleteEquipment(77L) }

        // Blank names are rejected defensively at ViewModel layer and valid names are trimmed
        every { mockEquipmentRepo.addEquipment(any(), any(), any()) } returns -1L
        viewModel.addEquipment("   \t ", 3, emptyList(), emptyList())
        viewModel.updateEquipment(bike.copy(name = "   "))
        viewModel.addEquipment("  Canyon Grail  ", 2, emptyList(), emptyList())
        viewModel.updateEquipment(bike.copy(name = "  Old Bike Renamed  "))
        testDispatcher.scheduler.advanceUntilIdle()

        verify(exactly = 1) { mockEquipmentRepo.addEquipment("Canyon Grail", 2, emptyList()) }
        verify(exactly = 1) { mockEquipmentRepo.updateEquipment(77L, "Old Bike Renamed", 3, emptyList(), false) }

        // checkGarageNudge rethrows CancellationException (does NOT log or swallow it)
        coEvery { mockGarageDetector.evaluateNudge() } throws CancellationException("test cancel")
        viewModel.checkGarageNudge()
        testDispatcher.scheduler.advanceUntilIdle()
        verify(exactly = 0) { android.util.Log.w("EquipmentViewModel", any<String>(), any()) }
        assertNull(viewModel.garageNudgeEvent.value)

        // Non-cancellation RuntimeException is safely caught and logged without crashing
        coEvery { mockGarageDetector.evaluateNudge() } throws IllegalStateException("unmocked android")
        viewModel.checkGarageNudge()
        testDispatcher.scheduler.advanceUntilIdle()
        coVerify(exactly = 2) { mockGarageDetector.evaluateNudge() }
        verify(exactly = 1) { android.util.Log.w("EquipmentViewModel", any<String>(), any()) }
        assertNull(viewModel.garageNudgeEvent.value)
    }

    private fun awaitCondition(timeoutMs: Long = 2_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            testDispatcher.scheduler.advanceUntilIdle()
            Thread.yield()
        }
        assertTrue("Condition not met within ${timeoutMs}ms", predicate())
    }
}
