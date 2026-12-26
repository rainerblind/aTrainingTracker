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

package com.atrainingtracker.trainingtracker.segments

import android.content.Context
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Behavioral contract tests for [LiveSegmentsRepository] verifying reactive flow emission,
 * referential no-op stability, and atomic state reconciliation without source-text reading
 * (REQ-MAP-065.3, TST-MAP-067.3, REQ-GEO-005.4, TST-GEO-005.4, §5.4).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveSegmentsRepositoryContractTest {

    private lateinit var mockContext: Context
    private lateinit var mockSegmentsRepo: SegmentsRepository
    private lateinit var mockBanalRepo: BANALServiceRepository

    private val allSegmentsFlow = MutableStateFlow<List<SegmentWithPath>>(emptyList())
    private val locationFlow = MutableStateFlow<LatLng?>(null)
    private val distanceFlow = MutableStateFlow<Double?>(0.0)
    private val bearingFlow = MutableStateFlow<Double?>(null)

    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher)
    private var fakeClockMs = 1_000L

    private lateinit var repository: LiveSegmentsRepository

    private fun buildSegment(id: Long = 42L): SegmentWithPath = SegmentWithPath(
        summary = SegmentSummary(
            stravaId = id,
            name = "Contract Climb",
            bSportType = BSportType.BIKE,
            climbCategory_raw = 2,
            climbCategory = "Cat 2",
            prTime_raw = 180,
            prTime = "3:00",
            city = "Munich",
            distance = "1.0 km",
            distance_raw = 1000.0,
            averageGrade_raw = 6.0,
            averageGrade = "Ø 6.0%",
            maxGrade = "10.0% Max",
            elevationGain_raw = 60.0,
            elevationGain = "60 m",
            elevationMin = "500 m",
            elevationMax = "560 m",
            map_polyline = ""
        ),
        path = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(47.0, 10.0), altitude = 500.0),
            PathPoint(distance = 200.0, latLng = LatLng(47.0018, 10.0), altitude = 512.0),
            PathPoint(distance = 400.0, latLng = LatLng(47.0036, 10.0), altitude = 524.0),
            PathPoint(distance = 600.0, latLng = LatLng(47.0054, 10.0), altitude = 536.0),
            PathPoint(distance = 800.0, latLng = LatLng(47.0072, 10.0), altitude = 548.0),
            PathPoint(distance = 1000.0, latLng = LatLng(47.009, 10.0), altitude = 560.0)
        )
    )

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.v(any<String>(), any<String>()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0

        TrainingApplication.setUnitForTesting(MyUnits.METRIC)

        mockContext = mockk(relaxed = true)
        mockSegmentsRepo = mockk(relaxed = true)
        mockBanalRepo = mockk(relaxed = true)

        every { mockSegmentsRepo.allSegmentsWithPath } returns allSegmentsFlow
        every { mockBanalRepo.currentLocation } returns locationFlow
        every { mockBanalRepo.currentDistance } returns distanceFlow
        every { mockBanalRepo.currentBearing } returns bearingFlow

        repository = LiveSegmentsRepository(
            context = mockContext,
            segmentsRepository = mockSegmentsRepo,
            banalRepository = mockBanalRepo,
            scope = testScope,
            monotonicClockMs = { fakeClockMs }
        )
    }

    @After
    fun tearDown() {
        repository.cancelScope()
        unmockkStatic(Log::class)
        TrainingApplication.setUnitForTesting(null)
    }

    @Test
    @Tst("TST-GEO-005.4", "TST-MAP-067.3")
    fun reactiveCollection_reconcilesSingleEmissionWithoutChurnAndRetainsState() = runTest(testDispatcher) {
        val segment = buildSegment()
        allSegmentsFlow.value = listOf(segment)
        testScope.testScheduler.advanceUntilIdle()

        val initialList = repository.liveSegments.value
        assertEquals(1, initialList.size)
        assertEquals(LiveSegmentStatus.FAR_FAR_AWAY, initialList.single().liveData.segmentStatus)
        assertNotNull(initialList.single().math.startGate)
        assertNotNull(initialList.single().math.endGate)

        // Identical reconcile preserves list reference (no redundant StateFlow churn)
        repository.reconcileSegments(listOf(segment))
        assertSame(initialList, repository.liveSegments.value)

        // Location fix while stationary/null bearing keeps FAR_FAR_AWAY without mutating state
        locationFlow.value = LatLng(46.999, 10.0)
        testScope.testScheduler.advanceUntilIdle()
        assertSame(initialList, repository.liveSegments.value)

        // Unstarred purge clears live segments cleanly
        allSegmentsFlow.value = emptyList()
        testScope.testScheduler.advanceUntilIdle()
        assertTrue(repository.liveSegments.value.isEmpty())
    }
}
