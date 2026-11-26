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
import android.util.Log
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.filters.FilterData
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.ui.tracking.MmpSensorFilterHelper
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap

/**
 * Behavioral unit tests for [BANALServiceRepository.createFilter] pending-filter buffering,
 * late-binding flush, deduplication, connected-state direct dispatch, and [BANALServiceRepository.resetForTesting]
 * cleanup (REQ-TRK-058.7, TST-TRK-058.7, ATT-9719).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BANALServiceRepositoryPendingFiltersTest {

    private lateinit var mockContext: Context

    @Before
    fun setUp() {
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread(): Boolean = true
        })

        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        mockContext = mockk(relaxed = true)
        every { mockContext.applicationContext } returns mockContext

        BANALServiceRepository.resetForTesting(null)
    }

    @After
    fun tearDown() {
        BANALServiceRepository.resetForTesting(null)
        ArchTaskExecutor.getInstance().setDelegate(null)
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Suppress("UNCHECKED_CAST")
    private fun binderFlow(repo: BANALServiceRepository): MutableStateFlow<BANALService.BANALServiceComm?> {
        val field = BANALServiceRepository::class.java.getDeclaredField("_serviceBinder")
        field.isAccessible = true
        return field.get(repo) as MutableStateFlow<BANALService.BANALServiceComm?>
    }

    @Suppress("UNCHECKED_CAST")
    private fun pendingFiltersMap(repo: BANALServiceRepository): ConcurrentHashMap<String, FilterData> {
        val field = BANALServiceRepository::class.java.getDeclaredField("pendingFilters")
        field.isAccessible = true
        return field.get(repo) as ConcurrentHashMap<String, FilterData>
    }

    @Test
    fun createFilter_buffersBeforeBindAndFlushesAll8MmpFiltersAtomicallyOnConnect() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        BANALServiceRepository.setDispatcherForTesting(testDispatcher)

        val repo = BANALServiceRepository.getInstance(mockContext)
        assertFalse(repo.isServiceConnected.value)

        // Register all 8 MMP filters twice before service binds (verifies buffering + hashKey deduplication)
        MmpSensorFilterHelper.registerMmpFilters(repo)
        MmpSensorFilterHelper.registerMmpFilters(repo)
        assertEquals(8, pendingFiltersMap(repo).size)

        val flushed = mutableListOf<FilterData>()
        val mockBinder = mockk<BANALService.BANALServiceComm>(relaxed = true)
        every { mockBinder.activityType } returns ActivityType.BIKE_POWER
        every { mockBinder.bSportType } returns BSportType.BIKE
        every { mockBinder.allFilteredSensorData } returns emptyList()
        every { mockBinder.availableSensorTypeSet } returns emptySet()
        every { mockBinder.activeDevicesIncludingSpeedAndLocationDevices } returns emptyList()
        every { mockBinder.createFilter(capture(flushed)) } returns Unit

        try {
            // Late service bind triggers atomic per-key drain
            binderFlow(repo).value = mockBinder
            runCurrent()

            assertTrue(repo.isServiceConnected.value)
            assertTrue("Pending map must be empty after flush", pendingFiltersMap(repo).isEmpty())
            assertEquals(8, flushed.size)
            assertEquals(MmpSensorFilterHelper.MMP_SENSOR_TYPES.toSet(), flushed.map { it.sensorType }.toSet())

            // Subsequent createFilter while connected dispatches directly without buffering
            val extra = FilterData(null, SensorType.HR, FilterType.INSTANTANEOUS, 1.0)
            repo.createFilter(extra)
            verify(exactly = 1) { mockBinder.createFilter(extra) }
            assertTrue(pendingFiltersMap(repo).isEmpty())
        } finally {
            // Detach binder before runTest finishes so the while(true) polling coroutine terminates cleanly
            binderFlow(repo).value = null
            runCurrent()
        }
    }

    @Test
    fun resetForTesting_clearsQueuedPendingFilters() {
        val repo = BANALServiceRepository.getInstance(mockContext)
        MmpSensorFilterHelper.registerMmpFilters(repo)
        assertEquals(8, pendingFiltersMap(repo).size)

        BANALServiceRepository.resetForTesting(null)
        assertTrue("resetForTesting must clear pendingFilters", pendingFiltersMap(repo).isEmpty())
    }
}
