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

package com.atrainingtracker.trainingtracker.ui.map

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.segments.LiveSegment
import com.atrainingtracker.trainingtracker.segments.LiveSegmentsRepository
import com.atrainingtracker.trainingtracker.segments.SegmentSummary
import com.atrainingtracker.trainingtracker.segments.SegmentWithPath
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.routes.findOverlappingRouteBackgroundSegmentIds
import com.atrainingtracker.trainingtracker.ui.routes.resolveRouteVisibleBackgroundPaths
import com.atrainingtracker.trainingtracker.ui.segments.findOverlappingSegmentOnMapIds
import com.atrainingtracker.trainingtracker.ui.segments.resolveSegmentOnMapPaths
import com.atrainingtracker.trainingtracker.ui.tracking.TrackingViewInfo
import com.atrainingtracker.trainingtracker.ui.tracking.tracking.TrackingMapState
import com.atrainingtracker.trainingtracker.ui.tracking.tracking.TrackingMapStateFlowBuilder
import com.atrainingtracker.trainingtracker.ui.tracking.tracking.TrackingMapStateSources
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Behavioral unit test suite for overlap-aware Strava segment dashing (`REQ-UI-319`, `TST-UI-279`,
 * `ATT-10019`):
 * - [SegmentOverlapMatcher] spatial overlap geometry, reverse/partial overlap, crossing rejection,
 *   Null-Island safety, and reference-stable list mapping.
 * - [IncrementalLiveTrackSegmentOverlapTracker] & [SegmentDashingCache] 1-Hz incremental updates
 *   and zero-churn reference stability.
 * - `RouteOnMapScreen` background segment resolution (solid off-route, dashed overlapping).
 * - `SegmentOnMapScreen` standalone solid rendering vs route-overlapping dashing.
 * - `TrackingMapStateFlowBuilder` live cockpit route + incremental live-track dashing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
// Linked test specs: TST-UI-279
class SegmentOverlapMatcherTest {

    // Base latitude ~48.137 (Munich). At 48.137° N:
    // 1° lat ≈ 111,195 m (0.001° ≈ 111 m); 1° lng ≈ 74,200 m (0.001° ≈ 74.2 m).
    private fun eastWestLine(
        lat: Double,
        startLng: Double,
        endLng: Double,
        steps: Int = 10
    ): List<LatLng> = (0..steps).map { i ->
        val frac = i.toDouble() / steps.toDouble()
        LatLng(lat, startLng + frac * (endLng - startLng))
    }

    private fun northSouthLine(
        lng: Double,
        startLat: Double,
        endLat: Double,
        steps: Int = 10
    ): List<LatLng> = (0..steps).map { i ->
        val frac = i.toDouble() / steps.toDouble()
        LatLng(startLat + frac * (endLat - startLat), lng)
    }

    private fun toPathPoints(points: List<LatLng>): List<PathPoint> =
        points.mapIndexed { idx, pt -> PathPoint(distance = idx * 25.0, latLng = pt, altitude = 500.0) }

    private fun makeSegment(
        id: Long,
        points: List<LatLng>,
        isDashed: Boolean = false
    ): MapSegment = MapSegment(
        stravaId = id,
        name = "Segment $id",
        bSportType = BSportType.BIKE,
        path = toPathPoints(points),
        isDashed = isDashed,
        latLngs = points
    )

    private fun makeSegmentWithPath(id: Long, points: List<LatLng>): SegmentWithPath {
        val bounds = computeViewportBoundsFromPoints(points)
        return SegmentWithPath(
            summary = SegmentSummary(
                stravaId = id,
                name = "Segment $id",
                bSportType = BSportType.BIKE,
                climbCategory_raw = 0,
                climbCategory = "",
                prTime_raw = 60,
                prTime = "1:00",
                city = "Munich",
                distance = "0.5 km",
                distance_raw = 500.0,
                averageGrade_raw = 2.0,
                averageGrade = "2.0%",
                maxGrade = "4.0%",
                elevationGain_raw = 10.0,
                elevationGain = "10 m",
                elevationMin = "500 m",
                elevationMax = "510 m",
                map_polyline = "",
                minLat = bounds?.south,
                minLng = bounds?.west,
                maxLat = bounds?.north,
                maxLng = bounds?.east
            ),
            path = toPathPoints(points),
            latLngs = points
        )
    }

    private fun makeRoute(id: Long, points: List<LatLng>): MapRoute = MapRoute(
        id = id,
        name = "Route $id",
        isSelected = true,
        bSportType = BSportType.BIKE,
        path = toPathPoints(points),
        latLngs = points
    )

    private fun makeRouteWithPath(id: Long, points: List<LatLng>): RouteWithPath = RouteWithPath(
        summary = RouteSummary(
            id = id,
            externalId = "r_$id",
            name = "Route $id",
            description = "",
            isSelected = true,
            distance = 2000.0,
            elevationGain = 50.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX
        ),
        path = toPathPoints(points),
        latLngs = points
    )

    @Tst("TST-UI-279")
    @Test
    fun findOverlappingSegmentIds_detectsForwardReverseAndPartialOverlap_andRejectsDistantParallelAndCrossing() {
        // Primary route running East-West for ~740m along lat 48.1370
        val route = eastWestLine(lat = 48.1370, startLng = 11.5700, endLng = 11.5800, steps = 20)

        // 1. Forward aligned segment (~220m, ~11m north offset within 30m corridor) -> OVERLAP
        val segForward = makeSegment(1L, eastWestLine(lat = 48.1371, startLng = 11.5720, endLng = 11.5750, steps = 8))

        // 2. Reverse-direction segment along same road -> OVERLAP
        val segReverse = makeSegment(2L, eastWestLine(lat = 48.1370, startLng = 11.5780, endLng = 11.5750, steps = 8))

        // 3. Partial overlap: shares ~150m along route then turns north away from route -> OVERLAP
        val segPartialPoints = eastWestLine(lat = 48.1370, startLng = 11.5710, endLng = 11.5730, steps = 6) +
            northSouthLine(lng = 11.5730, startLat = 48.1372, endLat = 48.1410, steps = 6)
        val segPartial = makeSegment(3L, segPartialPoints)

        // 4. Distant off-route segment (~5 km away, rejected in O(1) bbox pre-filter) -> SOLID
        val segDistant = makeSegment(4L, eastWestLine(lat = 48.1800, startLng = 11.6200, endLng = 11.6250, steps = 6))

        // 5. Parallel road ~55m north (0.0005° lat ≈ 55.6m > 30m tolerance) -> SOLID
        val segParallel = makeSegment(5L, eastWestLine(lat = 48.1375, startLng = 11.5720, endLng = 11.5760, steps = 8))

        // 6. Perpendicular 90-degree crossing (~440m North-South crossing at lng 11.5750) -> SOLID
        val segCrossing = makeSegment(6L, northSouthLine(lng = 11.5750, startLat = 48.1350, endLat = 48.1390, steps = 16))

        val result = SegmentOverlapMatcher.findOverlappingSegmentIds(
            segments = listOf(segForward, segReverse, segPartial, segDistant, segParallel, segCrossing),
            underlyingPolylines = listOf(route)
        )

        assertEquals(setOf(1L, 2L, 3L), result)
    }

    @Tst("TST-UI-279")
    @Test
    fun findOverlappingSegmentIds_rejectsDoublePerpendicularCrossingAndHandlesNullIslandSafely() {
        val route = eastWestLine(lat = 48.1370, startLng = 11.5700, endLng = 11.5800, steps = 20)

        // U-shaped segment crossing route twice at 90 degrees separated by ~370m
        val uShape = northSouthLine(lng = 11.5720, startLat = 48.1350, endLat = 48.1390, steps = 10) +
            eastWestLine(lat = 48.1390, startLng = 11.5725, endLng = 11.5770, steps = 8) +
            northSouthLine(lng = 11.5770, startLat = 48.1388, endLat = 48.1350, steps = 10)
        val segDoubleCross = makeSegment(10L, uShape)

        // Null-Island and degenerate segments must never crash or match
        val segNullIsland = makeSegment(11L, listOf(LatLng(0.0, 0.0), LatLng(0.0, 0.0)))
        val segSinglePoint = makeSegment(12L, listOf(LatLng(48.1370, 11.5720)))

        val result = SegmentOverlapMatcher.findOverlappingSegmentIds(
            segments = listOf(segDoubleCross, segNullIsland, segSinglePoint),
            underlyingPolylines = listOf(route)
        )

        assertTrue("Double 90-degree crossings and degenerate segments must not dash", result.isEmpty())
    }

    @Tst("TST-UI-279")
    @Test
    fun applySegmentOverlapDashing_preservesListReferenceWhenUnchanged_andUpdatesChangedFlagsOnly() {
        val seg1 = makeSegment(1L, eastWestLine(48.1370, 11.5700, 11.5720), isDashed = false)
        val seg2 = makeSegment(2L, eastWestLine(48.1400, 11.5700, 11.5720), isDashed = false)
        val input = listOf(seg1, seg2)

        val unchanged = SegmentOverlapMatcher.applySegmentOverlapDashing(input, emptySet())
        assertSame("Unchanged dashing state must preserve input list reference", input, unchanged)

        val updated = SegmentOverlapMatcher.applySegmentOverlapDashing(input, setOf(1L))
        assertTrue(updated[0].isDashed)
        assertFalse(updated[1].isDashed)
        assertSame("Unchanged element instance must be reused", seg2, updated[1])
    }

    @Tst("TST-UI-279")
    @Test
    fun incrementalLiveTrackTracker_detectsOverlapIncrementally_rejectsCrossingDwell_andResetsOnNewSession() {
        val segAlong = makeSegment(100L, eastWestLine(48.1370, 11.5720, 11.5760, steps = 12))
        val segCross = makeSegment(200L, northSouthLine(11.5710, 48.1350, 48.1390, steps = 12))
        val segOffTrack = makeSegment(300L, eastWestLine(48.1500, 11.5900, 11.5940, steps = 6))
        val segments = listOf(segAlong, segCross, segOffTrack)

        val tracker = IncrementalLiveTrackSegmentOverlapTracker()
        val cache = SegmentDashingCache()

        // Step 1: Athlete crosses segCross perpendicularly and pauses at intersection for 6 ticks
        val track = mutableListOf(
            LatLng(48.1370, 11.5700),
            LatLng(48.1370, 11.5706),
            LatLng(48.1370, 11.5710),
            LatLng(48.1370, 11.5710),
            LatLng(48.1370, 11.5710),
            LatLng(48.1370, 11.5710),
            LatLng(48.1370, 11.5716)
        )
        val afterCrossing = tracker.updateAndGetOverlappingIds(segments, track)
        assertTrue("Perpendicular crossing + dwell must not dash segCross", afterCrossing.isEmpty())
        val firstResolved = cache.resolve(segments, afterCrossing)

        // Step 2: 1-Hz tick still off-segment preserves exact resolved list reference
        track.add(LatLng(48.1370, 11.5718))
        val stillClear = tracker.updateAndGetOverlappingIds(segments, track)
        val secondResolved = cache.resolve(segments, stillClear)
        assertSame("Unchanged 1-Hz tick must reuse identical segment list reference", firstResolved, secondResolved)

        // Step 3: Athlete rides ~150m along segAlong (11.5720 -> 11.5740, ~148m >= 75m)
        val alongSteps = eastWestLine(48.1370, 11.5720, 11.5740, steps = 10)
        var overlapping = stillClear
        for (pt in alongSteps) {
            track.add(pt)
            overlapping = tracker.updateAndGetOverlappingIds(segments, track)
        }
        assertEquals(setOf(100L), overlapping)
        val dashedResolved = cache.resolve(segments, overlapping)
        assertTrue(dashedResolved.first { it.stravaId == 100L }.isDashed)
        assertFalse(dashedResolved.first { it.stravaId == 200L }.isDashed)
        assertFalse(dashedResolved.first { it.stravaId == 300L }.isDashed)

        // Step 4: New session starts elsewhere -> tracker resets and clears previous overlap
        val newSessionTrack = listOf(LatLng(48.1600, 11.6000), LatLng(48.1600, 11.6010))
        val afterReset = tracker.updateAndGetOverlappingIds(segments, newSessionTrack)
        assertTrue("New session track elsewhere must reset previous overlap", afterReset.isEmpty())
    }

    @Tst("TST-UI-279")
    @Test
    fun routeOnMapScreenBackgroundResolution_keepsOffRouteSolidAndDashesOverlappingBackgroundSegments() {
        val routePts = eastWestLine(48.1370, 11.5700, 11.5800, steps = 20)
        val route = makeRoute(1L, routePts)
        val climb = Climb(
            id = 50L,
            name = "Hill",
            startLat = 48.1370,
            startLng = 11.5720,
            endLat = 48.1370,
            endLng = 11.5760,
            distanceMeters = 300.0,
            elevationGainMeters = 25.0,
            avgGradePercent = 8.0,
            maxGradePercent = 10.0,
            category = ClimbCategory.CAT_4,
            pathPoints = toPathPoints(eastWestLine(48.1370, 11.5720, 11.5760, steps = 6))
        )

        // Matched segment (excluded from backgroundPaths)
        val segMatched = makeSegment(10L, eastWestLine(48.1370, 11.5710, 11.5740), isDashed = true)
        // Unmatched reverse segment overlapping the route -> must be dashed
        val segReverseOnRoute = makeSegment(11L, eastWestLine(48.1370, 11.5780, 11.5750), isDashed = false)
        // Unmatched off-route background segment -> must be SOLID (even if incoming isDashed was true)
        val segOffRoute = makeSegment(12L, eastWestLine(48.1450, 11.5700, 11.5740), isDashed = true)

        val bgPaths: List<MappablePath> = listOf(segMatched, segReverseOnRoute, segOffRoute)
        val matchedIds = setOf(10L)

        val overlappingBgIds = findOverlappingRouteBackgroundSegmentIds(
            route = route,
            visibleClimbs = listOf(climb),
            backgroundPaths = bgPaths,
            matchedSegmentIds = matchedIds
        )
        assertEquals(setOf(11L), overlappingBgIds)

        val resolvedBg = resolveRouteVisibleBackgroundPaths(
            backgroundPaths = bgPaths,
            isSegmentsLayerEnabled = true,
            hiddenSegmentIds = emptySet(),
            matchedSegmentIds = matchedIds,
            overlappingSegmentIds = overlappingBgIds
        ).filterIsInstance<MapSegment>()

        assertEquals(2, resolvedBg.size)
        assertTrue("Reverse overlapping background segment must be dashed", resolvedBg.first { it.stravaId == 11L }.isDashed)
        assertFalse("Off-route background segment must be SOLID (REQ-UI-319 / ATT-10019)", resolvedBg.first { it.stravaId == 12L }.isDashed)
    }

    @Tst("TST-UI-279")
    @Test
    fun segmentOnMapScreenResolution_forcesStandaloneSolid_andDashesOnlyWhenOverlappingBackgroundRoute() {
        val segPts = eastWestLine(48.1370, 11.5720, 11.5760, steps = 8)
        // Incoming segment marked dashed from MapScreenWithTrack peek sheet
        val incomingDashedSeg = makeSegment(10L, segPts, isDashed = true)

        // 1. Standalone (empty backgroundPaths) -> MUST resolve to SOLID
        val standaloneIds = findOverlappingSegmentOnMapIds(incomingDashedSeg, emptyList())
        val (standalonePrimary, _) = resolveSegmentOnMapPaths(incomingDashedSeg, emptyList(), standaloneIds)
        assertFalse("Standalone segment on SegmentOnMapScreen must render solid", standalonePrimary!!.isDashed)

        // 2. With overlapping route & off-route contextual segment in backgroundPaths
        val overlappingRoute = makeRoute(99L, eastWestLine(48.1370, 11.5700, 11.5800, steps = 20))
        val offRouteBgSeg = makeSegment(20L, eastWestLine(48.1450, 11.5700, 11.5740, steps = 8), isDashed = false)
        val bgPaths: List<MappablePath> = listOf(overlappingRoute, offRouteBgSeg)

        val overlapIds = findOverlappingSegmentOnMapIds(incomingDashedSeg, bgPaths)
        assertEquals(setOf(10L), overlapIds)
        val (primaryWithRoute, resolvedBg) = resolveSegmentOnMapPaths(incomingDashedSeg, bgPaths, overlapIds)
        assertTrue("Primary segment overlapping displayed route must be dashed", primaryWithRoute!!.isDashed)
        val resolvedOffRoute = resolvedBg.filterIsInstance<MapSegment>().first { it.stravaId == 20L }
        assertFalse("Off-route background segment must remain solid", resolvedOffRoute.isDashed)
    }

    @Tst("TST-UI-279")
    @Test
    fun trackingMapStateFlowBuilder_resolvesRouteAndLiveTrackOverlapWithZeroChurnOn1HzTicks() = runTest {
        val testDispatcher = UnconfinedTestDispatcher(testScheduler)

        val segOnRoutePts = eastWestLine(48.1370, 11.5720, 11.5760, steps = 8)
        val segOnLiveTrackPts = eastWestLine(48.1420, 11.5720, 11.5760, steps = 8)
        val segStandalonePts = eastWestLine(48.1500, 11.5900, 11.5940, steps = 8)

        val liveSeg1 = LiveSegment(makeSegmentWithPath(1L, segOnRoutePts), mockk(relaxed = true), mockk(relaxed = true))
        val liveSeg2 = LiveSegment(makeSegmentWithPath(2L, segOnLiveTrackPts), mockk(relaxed = true), mockk(relaxed = true))
        val liveSeg3 = LiveSegment(makeSegmentWithPath(3L, segStandalonePts), mockk(relaxed = true), mockk(relaxed = true))

        val viewInfo = TrackingViewInfo(
            tabViewId = 1L,
            name = "Map",
            showMap = true,
            showLapButton = false,
            showLiveSegments = true,
            showElevationProfile = false
        )
        val viewInfoFlow = MutableStateFlow<TrackingViewInfo?>(viewInfo)
        val isUiActiveFlow = MutableStateFlow(true)
        val liveSegmentsFlow = MutableStateFlow(listOf(liveSeg1, liveSeg2, liveSeg3))
        val activeLiveSegmentsFlow = MutableStateFlow<List<LiveSegment>>(emptyList())
        val routesFlow = MutableStateFlow<List<RouteWithPath>>(emptyList())
        val activeRouteIdFlow = MutableStateFlow<Long?>(null)
        val currentTrackFlow = MutableStateFlow<List<LatLng>>(emptyList())
        val sportTypeFlow = MutableStateFlow(BSportType.BIKE)
        val speedFlow = MutableStateFlow<Double?>(6.0)
        val bearingFlow = MutableStateFlow<Double?>(90.0)

        val mockLiveSegmentsRepo = mockk<LiveSegmentsRepository>(relaxed = true) {
            every { liveSegments } returns liveSegmentsFlow
        }
        val mockRoutesRepo = mockk<RoutesRepository>(relaxed = true) {
            every { allRoutes } returns routesFlow
            every { activeNavigatedRouteId } returns activeRouteIdFlow
        }
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true) {
            every { currentTrack } returns currentTrackFlow
            every { bSportType } returns sportTypeFlow
            every { currentSpeed } returns speedFlow
            every { currentBearing } returns bearingFlow
        }

        var latest = TrackingMapState()
        val flow = TrackingMapStateFlowBuilder.buildMapStateFlow(
            TrackingMapStateSources(
                viewInfoFlow = viewInfoFlow,
                isUiActiveFlow = isUiActiveFlow,
                liveSegmentsRepository = mockLiveSegmentsRepo,
                activeLiveSegmentsFlow = activeLiveSegmentsFlow,
                routesRepository = mockRoutesRepo,
                banalServiceRepository = mockBanalRepo,
                startMarkerTitleProvider = { "Start" },
                currentStateProvider = { latest },
                defaultDispatcher = testDispatcher
            )
        )

        val collectJob = backgroundScope.launch(testDispatcher) {
            flow.collect { latest = it }
        }
        testScheduler.advanceUntilIdle()

        // 1. No routes, no live track -> all 3 segments must be SOLID
        assertTrue("Expected showMap=true in latest=$latest", latest.showMap)
        assertEquals(3, latest.mapSegments.size)
        assertTrue("All standalone live cockpit segments must be solid", latest.mapSegments.none { it.isDashed })

        // 2. Add a route overlapping seg 1 -> only seg 1 dashed
        routesFlow.value = listOf(makeRouteWithPath(10L, eastWestLine(48.1370, 11.5700, 11.5800, steps = 20)))
        testScheduler.advanceUntilIdle()
        assertTrue(latest.mapSegments.first { it.stravaId == 1L }.isDashed)
        assertFalse(latest.mapSegments.first { it.stravaId == 2L }.isDashed)
        assertFalse(latest.mapSegments.first { it.stravaId == 3L }.isDashed)

        // 3. 1-Hz live track tick away from segments preserves exact mapSegments list reference
        val refBeforeTick = latest.mapSegments
        currentTrackFlow.value = listOf(LatLng(48.1300, 11.5600), LatLng(48.1301, 11.5601))
        testScheduler.advanceUntilIdle()
        assertSame("1-Hz off-segment live tick must not allocate new mapSegments list", refBeforeTick, latest.mapSegments)

        // 4. Live track rides along seg 2 -> seg 1 (route) and seg 2 (live track) dashed, seg 3 solid
        currentTrackFlow.value = eastWestLine(48.1420, 11.5720, 11.5760, steps = 10)
        testScheduler.advanceUntilIdle()
        assertTrue(latest.mapSegments.first { it.stravaId == 1L }.isDashed)
        assertTrue(latest.mapSegments.first { it.stravaId == 2L }.isDashed)
        assertFalse(latest.mapSegments.first { it.stravaId == 3L }.isDashed)

        collectJob.cancel()
    }
}
