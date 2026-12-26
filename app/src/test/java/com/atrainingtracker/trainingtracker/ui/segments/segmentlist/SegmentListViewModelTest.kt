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

package com.atrainingtracker.trainingtracker.ui.segments.segmentlist

import com.atrainingtracker.trainingtracker.testing.Tst

import android.app.Application
import android.content.SharedPreferences
import android.util.Log
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import androidx.lifecycle.viewModelScope
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.security.AuthCredentialsStore
import com.atrainingtracker.trainingtracker.segments.SegmentSummary
import com.atrainingtracker.trainingtracker.segments.SegmentWithPath
import com.atrainingtracker.trainingtracker.segments.SegmentsRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * Unit tests verifying exception containment and coroutine lifecycle contracts
 * in [SegmentListViewModel] (REQ-MAP-061.2, TST-MAP-063, ATT-6165).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SegmentListViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val mockApplication = mockk<Application>(relaxed = true)
    private val mockSegmentsRepo = mockk<SegmentsRepository>(relaxed = true)
    private val mockRoutesRepo = mockk<RoutesRepository>(relaxed = true)
    private val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread(): Boolean = true
        })

        mockkStatic(Log::class)
        every { Log.v(any<String>(), any<String>()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0

        mockkObject(SegmentsRepository.Companion)
        mockkObject(RoutesRepository.Companion)
        mockkObject(BANALServiceRepository.Companion)

        every { SegmentsRepository.getInstance(any()) } returns mockSegmentsRepo
        every { RoutesRepository.getInstance(any()) } returns mockRoutesRepo
        every { BANALServiceRepository.getInstance(any()) } returns mockBanalRepo

        every { mockSegmentsRepo.connectedToStrava } returns false
        every { mockSegmentsRepo.allSegmentsWithPath } returns MutableStateFlow(emptyList())
        every { mockSegmentsRepo.refreshingSports } returns MutableStateFlow(emptySet())
        every { mockRoutesRepo.allRoutes } returns MutableStateFlow(emptyList())
        every { mockBanalRepo.currentLocation } returns MutableStateFlow(null)
        val mockPrefManager = mockk<MyPreferenceManager>(relaxed = true)
        every { mockPrefManager.segmentFilterCriteriaFlow } returns MutableStateFlow(SegmentFilterCriteria())
        MyPreferenceManager.setInstanceForTesting(mockPrefManager)
    }

    @After
    fun tearDown() {
        MyPreferenceManager.setInstanceForTesting(null)
        Dispatchers.resetMain()
        ArchTaskExecutor.getInstance().setDelegate(null)
        unmockkAll()
    }

    private fun createViewModel(): SegmentListViewModel {
        return SegmentListViewModel(
            application = mockApplication,
            segmentsRepository = mockSegmentsRepo,
            routesRepository = mockRoutesRepo,
            banalServiceRepository = mockBanalRepo,
            defaultDispatcher = testDispatcher
        )
    }

    @Tst("TST-MAP-063")
    @Test
    fun testInitializationWithoutCrash() {
        val viewModel = createViewModel()
        assertNotNull(viewModel)
    }

    @Test
    fun testOnRefreshCatchesIOExceptionAndLogsError() = runTest(testDispatcher) {
        coEvery { mockSegmentsRepo.syncStarredSegments(any()) } throws IOException("Strava API network timeout")

        val viewModel = createViewModel()
        viewModel.onRefresh(BSportType.BIKE)
        advanceUntilIdle()

        coVerify(exactly = 1) { mockSegmentsRepo.syncStarredSegments(BSportType.BIKE) }
        verify(atLeast = 1) {
            Log.e(eq("SegmentListViewModel"), match { it.contains("Failed to refresh segments") }, any<IOException>())
        }
    }

    @Test
    fun testOnRefreshSuccess() = runTest(testDispatcher) {
        coEvery { mockSegmentsRepo.syncStarredSegments(any()) } returns true

        val viewModel = createViewModel()
        viewModel.onRefresh(BSportType.RUN)
        advanceUntilIdle()

        coVerify(exactly = 1) { mockSegmentsRepo.syncStarredSegments(BSportType.RUN) }
        verify(exactly = 0) {
            Log.e(eq("SegmentListViewModel"), any<String>(), any())
        }
    }

    @Test
    fun testOnRefreshRethrowsCancellationException() = runTest(testDispatcher) {
        coEvery { mockSegmentsRepo.syncStarredSegments(any()) } throws CancellationException("Coroutine scope cancelled")

        val viewModel = createViewModel()
        viewModel.onRefresh(BSportType.BIKE)
        advanceUntilIdle()

        // CancellationException must NOT be caught and logged as an error
        verify(exactly = 0) {
            Log.e(eq("SegmentListViewModel"), any<String>(), any<CancellationException>())
        }
    }

    @Tst("TST-MAP-088.1")
    @Test
    fun testSegmentsAndRoutesFlows_offloadToDefaultDispatcher_tstMap088_1() = runTest(testDispatcher) {
        val segWorkerThread = AtomicReference<String?>()
        val routeWorkerThread = AtomicReference<String?>()
        val bgExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "att-segments-bg-worker")
        }
        val bgDispatcher = bgExecutor.asCoroutineDispatcher()
        var vm: SegmentListViewModel? = null
        try {
            val segA = SegmentWithPath(
                summary = SegmentSummary(
                    stravaId = 1L, name = "Alpha Climb", bSportType = BSportType.BIKE,
                    climbCategory_raw = 3, climbCategory = "Cat 3", prTime_raw = 0, prTime = "",
                    city = "", distance = "1 km", distance_raw = 1000.0, averageGrade_raw = 5.0,
                    averageGrade = "5%", maxGrade = "8%", elevationGain_raw = 50.0,
                    elevationGain = "50 m", elevationMin = "100 m", elevationMax = "150 m",
                    map_polyline = ""
                ),
                path = emptyList()
            )
            val segB = segA.copy(summary = segA.summary.copy(stravaId = 2L, name = "Zeta Climb"))
            val trackingSegs = object : AbstractList<SegmentWithPath>() {
                private val delegate = listOf(segB, segA)
                override val size: Int get() = delegate.size
                override fun get(index: Int): SegmentWithPath {
                    segWorkerThread.set(Thread.currentThread().name)
                    return delegate[index]
                }
            }
            val route = RouteWithPath(
                summary = RouteSummary(
                    id = 10L, externalId = "r10", name = "Loop", description = "",
                    isSelected = true, distance = 5000.0, elevationGain = 100.0,
                    bSportType = BSportType.BIKE, source = RouteSource.LOCAL_GPX
                ),
                path = emptyList()
            )
            val trackingRoutes = object : AbstractList<RouteWithPath>() {
                private val delegate = listOf(route)
                override val size: Int get() = delegate.size
                override fun get(index: Int): RouteWithPath {
                    routeWorkerThread.set(Thread.currentThread().name)
                    return delegate[index]
                }
            }
            every { mockSegmentsRepo.allSegmentsWithPath } returns MutableStateFlow(trackingSegs)
            every { mockRoutesRepo.allRoutes } returns MutableStateFlow(trackingRoutes)

            vm = SegmentListViewModel(
                application = mockApplication,
                segmentsRepository = mockSegmentsRepo,
                routesRepository = mockRoutesRepo,
                banalServiceRepository = mockBanalRepo,
                defaultDispatcher = bgDispatcher
            )
            vm.setSortOrder(SegmentSortOrder.NAME)

            val sortedSegments = vm.segmentsWithPath.first { it.size == 2 }
            val mappedRoutes = vm.routes.first { it.size == 1 }
            assertEquals(listOf("Alpha Climb", "Zeta Climb"), sortedSegments.map { it.summary.name })
            assertEquals(1, mappedRoutes.size)
            assertTrue(
                "Expected att-segments-bg-worker thread, was ${segWorkerThread.get()}",
                segWorkerThread.get()?.startsWith("att-segments-bg-worker") == true
            )
            assertTrue(
                "Expected att-segments-bg-worker thread, was ${routeWorkerThread.get()}",
                routeWorkerThread.get()?.startsWith("att-segments-bg-worker") == true
            )
        } finally {
            vm?.viewModelScope?.cancel()
            bgDispatcher.close()
            bgExecutor.shutdownNow()
        }
    }

    @Tst("TST-MAP-088.4")
    @Test
    fun testIsStravaConnected_reactsToCredentialPrefChangesIncludingNullClear_tstMap088_4() = runTest(testDispatcher) {
        val mockPrefs = mockk<SharedPreferences>(relaxed = true)
        val listenerSlot = slot<SharedPreferences.OnSharedPreferenceChangeListener>()
        every {
            mockApplication.getSharedPreferences(AuthCredentialsStore.PREFS_NAME, android.content.Context.MODE_PRIVATE)
        } returns mockPrefs
        every { mockPrefs.registerOnSharedPreferenceChangeListener(capture(listenerSlot)) } returns Unit

        var connected = false
        every { mockSegmentsRepo.connectedToStrava } answers { connected }

        val vm = createViewModel()
        assertFalse(vm.isStravaConnected.value)
        assertFalse(vm.connectedToStrava)

        // Connect Strava -> token key changes -> flips true and triggers empty sync once
        connected = true
        listenerSlot.captured.onSharedPreferenceChanged(mockPrefs, AuthCredentialsStore.KEY_STRAVA_TOKEN)
        advanceUntilIdle()
        assertTrue(vm.isStravaConnected.value)
        assertTrue(vm.connectedToStrava)
        verify(exactly = 1) { mockSegmentsRepo.syncSegmentsAsync(BSportType.UNKNOWN) }

        // Clear all credentials (key == null on API 30+ SharedPreferences.Editor.clear()) -> flips false
        connected = false
        listenerSlot.captured.onSharedPreferenceChanged(mockPrefs, null)
        advanceUntilIdle()
        assertFalse(vm.isStravaConnected.value)
        assertFalse(vm.connectedToStrava)
    }
}
