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

package com.atrainingtracker.trainingtracker.ui.tracking.tracking

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.segments.LiveSegment
import com.atrainingtracker.trainingtracker.segments.LiveSegmentData
import com.atrainingtracker.trainingtracker.segments.LiveSegmentMath
import com.atrainingtracker.trainingtracker.segments.LiveSegmentStatus
import com.atrainingtracker.trainingtracker.segments.LiveSegmentsRepository
import com.atrainingtracker.trainingtracker.segments.SegmentSummary
import com.atrainingtracker.trainingtracker.segments.SegmentWithPath
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.tracking.TrackingViewInfo
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Behavioral subscription-lifecycle tests for [TrackingMapStateFlowBuilder] verifying 3-mode
 * `flatMapLatest` gating across `(showMap, showElevationProfile, isUiActive)` and O(1) `MapSegment`
 * bounds population (`REQ-STB-028.2`, `REQ-STB-028.4`, `TST-STB-028.4`, `ATT-9827`).
 */
// Linked test specs: TST-STB-028, TST-STB-028.4
@OptIn(ExperimentalCoroutinesApi::class)
class TrackingViewModelMapLifecycleTest {

    private class Harness {
        val viewInfoFlow = MutableStateFlow(
            TrackingViewInfo(
                tabViewId = 1L,
                name = "Metrics Tab",
                showLapButton = true,
                showMap = false,
                showLiveSegments = false,
                showElevationProfile = false
            )
        )
        val isUiActiveFlow = MutableStateFlow(true)
        val liveSegmentsBacking = MutableStateFlow(listOf(sampleLiveSegment()))
        val allRoutesBacking = MutableStateFlow(
            listOf(sampleRoute(10L, "Active Route"), sampleRoute(20L, "Other Route"))
        )
        val activeRouteIdBacking = MutableStateFlow<Long?>(10L)
        val speedBacking = MutableStateFlow<Double?>(9.5)
        val bearingBacking = MutableStateFlow<Double?>(90.0)
        val trackBacking = MutableStateFlow(listOf(LatLng(48.12, 11.52)))
        val sportBacking = MutableStateFlow(BSportType.BIKE)
        val latestState = MutableStateFlow(TrackingMapState())

        val sources: TrackingMapStateSources

        init {
            val mockSegmentsRepo = mockk<LiveSegmentsRepository>(relaxed = true)
            val mockRoutesRepo = mockk<RoutesRepository>(relaxed = true)
            val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)

            every { mockSegmentsRepo.liveSegments } returns liveSegmentsBacking
            every { mockRoutesRepo.allRoutes } returns allRoutesBacking
            every { mockRoutesRepo.activeNavigatedRouteId } returns activeRouteIdBacking
            every { mockBanalRepo.currentSpeed } returns speedBacking
            every { mockBanalRepo.currentBearing } returns bearingBacking
            every { mockBanalRepo.currentTrack } returns trackBacking
            every { mockBanalRepo.bSportType } returns sportBacking

            sources = TrackingMapStateSources(
                viewInfoFlow = viewInfoFlow,
                isUiActiveFlow = isUiActiveFlow,
                liveSegmentsRepository = mockSegmentsRepo,
                activeLiveSegmentsFlow = MutableStateFlow(emptyList()),
                routesRepository = mockRoutesRepo,
                banalServiceRepository = mockBanalRepo,
                startMarkerTitleProvider = { "Start" },
                currentStateProvider = { latestState.value }
            )
        }
    }

    // Linked test specs: TST-STB-028.4
    @Test
    fun buildMapStateFlow_gatesNonMapAndElevationProfileOnlyModes() = runTest {
        val h = Harness()
        val collectorJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            TrackingMapStateFlowBuilder.buildMapStateFlow(h.sources).collect { h.latestState.value = it }
        }

        // Mode 1: showMap=false, showElevationProfile=false -> 0 upstream subscriptions, empty lists
        assertEquals(1, h.viewInfoFlow.subscriptionCount.value)
        assertFalse(h.latestState.value.showMap)
        assertTrue(h.latestState.value.mapSegments.isEmpty())
        assertTrue(h.latestState.value.mapRoutes.isEmpty())
        assertEquals(0, h.liveSegmentsBacking.subscriptionCount.value)
        assertEquals(0, h.allRoutesBacking.subscriptionCount.value)
        assertEquals(0, h.speedBacking.subscriptionCount.value)

        // Mode 2: showMap=false, showElevationProfile=true -> active route only, 0 segments/telemetry
        h.viewInfoFlow.value = h.viewInfoFlow.value.copy(showElevationProfile = true)
        assertFalse(h.latestState.value.showMap)
        assertTrue(h.latestState.value.mapSegments.isEmpty())
        assertEquals(1, h.latestState.value.mapRoutes.size)
        assertEquals(10L, h.latestState.value.mapRoutes.single().id)
        assertTrue(h.latestState.value.mapRoutes.single().isActiveNavigation)
        assertEquals(0, h.liveSegmentsBacking.subscriptionCount.value)
        assertEquals(1, h.allRoutesBacking.subscriptionCount.value)
        assertEquals(0, h.speedBacking.subscriptionCount.value)

        collectorJob.cancel()
    }

    // Linked test specs: TST-STB-028.4
    @Test
    fun buildMapStateFlow_populatesSegmentBoundsAndUnsubscribesWhenUiInactive() = runTest {
        val h = Harness()
        h.viewInfoFlow.value = h.viewInfoFlow.value.copy(showMap = true)
        val collectorJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            TrackingMapStateFlowBuilder.buildMapStateFlow(h.sources).collect { h.latestState.value = it }
        }

        // Mode 3: showMap=true -> full pipeline active, segment bounds populated from SegmentSummary
        assertTrue(h.latestState.value.showMap)
        assertEquals(1, h.latestState.value.mapSegments.size)
        assertEquals(2, h.latestState.value.mapRoutes.size)
        val seg = h.latestState.value.mapSegments.single()
        assertEquals(48.12, seg.minLat!!, 1e-6)
        assertEquals(11.52, seg.minLng!!, 1e-6)
        assertEquals(48.13, seg.maxLat!!, 1e-6)
        assertEquals(11.53, seg.maxLng!!, 1e-6)
        assertEquals(9.5f, h.latestState.value.userSpeed, 0.01f)
        assertEquals(1, h.liveSegmentsBacking.subscriptionCount.value)
        assertEquals(1, h.allRoutesBacking.subscriptionCount.value)
        assertEquals(1, h.speedBacking.subscriptionCount.value)

        // Mode 4: isUiActive=false -> unsubscribes all upstream flows, drops overlay lists, keeps speed
        h.isUiActiveFlow.value = false
        assertEquals(0, h.liveSegmentsBacking.subscriptionCount.value)
        assertEquals(0, h.allRoutesBacking.subscriptionCount.value)
        assertEquals(0, h.speedBacking.subscriptionCount.value)
        assertTrue(h.latestState.value.mapSegments.isEmpty())
        assertTrue(h.latestState.value.mapRoutes.isEmpty())
        assertEquals(9.5f, h.latestState.value.userSpeed, 0.01f)

        // Reactivate UI -> restores full pipeline immediately
        h.isUiActiveFlow.value = true
        assertEquals(1, h.latestState.value.mapSegments.size)
        assertEquals(2, h.latestState.value.mapRoutes.size)
        assertEquals(1, h.liveSegmentsBacking.subscriptionCount.value)

        collectorJob.cancel()
    }

    companion object {
        private fun sampleRoute(id: Long, name: String): RouteWithPath {
            val pts = listOf(
                PathPoint(0.0, LatLng(48.10, 11.50), 500.0),
                PathPoint(1000.0, LatLng(48.11, 11.51), 540.0)
            )
            return RouteWithPath(
                summary = RouteSummary(
                    id = id,
                    externalId = "r-$id",
                    name = name,
                    description = "",
                    bSportType = BSportType.BIKE,
                    distance = 1000.0,
                    elevationGain = 40.0,
                    minLat = 48.10,
                    minLng = 11.50,
                    maxLat = 48.11,
                    maxLng = 11.51,
                    source = RouteSource.LOCAL_GPX,
                    isSelected = true
                ),
                path = pts
            )
        }

        private fun sampleLiveSegment(): LiveSegment {
            val pts = listOf(
                PathPoint(0.0, LatLng(48.12, 11.52), 510.0),
                PathPoint(500.0, LatLng(48.13, 11.53), 535.0)
            )
            val summary = SegmentSummary(
                stravaId = 501L,
                name = "Hill Sprint",
                bSportType = BSportType.BIKE,
                climbCategory_raw = 4,
                climbCategory = "4",
                prTime_raw = 90,
                prTime = "01:30",
                city = "Munich",
                distance = "500 m",
                distance_raw = 500.0,
                averageGrade_raw = 5.0,
                averageGrade = "5.0%",
                maxGrade = "7.0%",
                elevationGain_raw = 25.0,
                elevationGain = "25 m",
                elevationMin = "510 m",
                elevationMax = "535 m",
                map_polyline = "",
                minLat = 48.12,
                minLng = 11.52,
                maxLat = 48.13,
                maxLng = 11.53
            )
            return LiveSegment(
                staticData = SegmentWithPath(summary = summary, path = pts),
                liveData = LiveSegmentData(segmentStatus = LiveSegmentStatus.APPROACHING),
                math = mockk<LiveSegmentMath>(relaxed = true)
            )
        }
    }
}
