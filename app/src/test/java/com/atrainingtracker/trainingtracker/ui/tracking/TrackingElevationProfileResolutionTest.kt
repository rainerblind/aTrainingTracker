package com.atrainingtracker.trainingtracker.ui.tracking

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.MapRoute
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.tracking.tracking.TrackingElevationProfileResolver
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests validating contextual elevation profile data source resolution,
 * categorized climbs overlay, and orthogonal map-matched progress projection
 * during live tracking (REQ-UI-355 / TST-UI-315 / ATT-3199).
 */
class TrackingElevationProfileResolutionTest {

    private val sampleRecordedPath = listOf(
        PathPoint(distance = 0.0, altitude = 100.0, latLng = LatLng(48.0, 11.0)),
        PathPoint(distance = 500.0, altitude = 110.0, latLng = LatLng(48.005, 11.005)),
        PathPoint(distance = 1000.0, altitude = 125.0, latLng = LatLng(48.010, 11.010))
    )

    private val sampleRouteClimb = Climb(
        id = 1L,
        routeId = 100L,
        name = "Test Climb",
        startLat = 48.002,
        startLng = 11.002,
        endLat = 48.008,
        endLng = 11.008,
        distanceMeters = 600.0,
        elevationGainMeters = 50.0,
        avgGradePercent = 8.3,
        maxGradePercent = 12.0,
        category = ClimbCategory.CAT_3
    )

    private val sampleRoutePath = listOf(
        PathPoint(distance = 0.0, altitude = 100.0, latLng = LatLng(48.0, 11.0)),
        PathPoint(distance = 500.0, altitude = 130.0, latLng = LatLng(48.005, 11.0)),
        PathPoint(distance = 1000.0, altitude = 160.0, latLng = LatLng(48.010, 11.0)),
        PathPoint(distance = 2000.0, altitude = 120.0, latLng = LatLng(48.020, 11.0))
    )

    private fun createMapRoute(
        id: Long = 100L,
        isActiveNavigation: Boolean = true,
        path: List<PathPoint> = sampleRoutePath,
        climbs: List<Climb> = listOf(sampleRouteClimb)
    ): MapRoute {
        return MapRoute(
            id = id,
            name = "Scenic Hill Route",
            isSelected = true,
            bSportType = BSportType.BIKE,
            path = path,
            isActiveNavigation = isActiveNavigation,
            climbs = climbs
        )
    }

    @Test
    fun testResolve_whenActiveRouteWithValidElevation_resolvesRoutePathClimbsAndMapMatchedProgress() {
        val activeRoute = createMapRoute()
        // Midpoint of first segment: LatLng(48.0025, 11.0) -> approx 250m along track
        val currentLocation = LatLng(48.0025, 11.0)

        val result = TrackingElevationProfileResolver.resolve(
            activeNavigatedRoute = activeRoute,
            recordedPathPoints = sampleRecordedPath,
            currentLocation = currentLocation
        )

        assertTrue("Must resolve as active route elevation", result.isRouteElevation)
        assertEquals("Must use full route path points", activeRoute.path, result.pathPoints)
        assertEquals("Must provide active route climbs", activeRoute.climbs, result.climbs)
        // Along track distance should be roughly 250-280m
        assertTrue("Marker distance must be around 250m-300m", (result.markerDistance ?: 0.0) in 200.0..350.0)
    }

    @Test
    fun testResolve_whenActiveRouteWithZeroElevation_fallsBackToRecordedPath() {
        val flatRoutePath = listOf(
            PathPoint(distance = 0.0, altitude = 0.0, latLng = LatLng(48.0, 11.0)),
            PathPoint(distance = 1000.0, altitude = 0.0, latLng = LatLng(48.01, 11.0))
        )
        val activeRoute = createMapRoute(path = flatRoutePath)

        val result = TrackingElevationProfileResolver.resolve(
            activeNavigatedRoute = activeRoute,
            recordedPathPoints = sampleRecordedPath,
            currentLocation = LatLng(48.005, 11.0)
        )

        assertFalse("Must fall back to recorded path when route has zero altitude data", result.isRouteElevation)
        assertEquals("Must use recorded path points", sampleRecordedPath, result.pathPoints)
        assertTrue("Climbs must be empty in fallback mode", result.climbs.isEmpty())
        assertEquals("Marker distance must be leading edge of recorded points", 1000.0, result.markerDistance)
    }

    @Test
    fun testResolve_whenActiveRouteHasFewerThanTwoPoints_fallsBackToRecordedPath() {
        val singlePointRoutePath = listOf(
            PathPoint(distance = 0.0, altitude = 150.0, latLng = LatLng(48.0, 11.0))
        )
        val activeRoute = createMapRoute(path = singlePointRoutePath)

        val result = TrackingElevationProfileResolver.resolve(
            activeNavigatedRoute = activeRoute,
            recordedPathPoints = sampleRecordedPath,
            currentLocation = LatLng(48.0, 11.0)
        )

        assertFalse("Must fall back when route path has fewer than 2 points", result.isRouteElevation)
        assertEquals("Must use recorded path points", sampleRecordedPath, result.pathPoints)
        assertTrue("Climbs must be empty in fallback mode", result.climbs.isEmpty())
        assertEquals(1000.0, result.markerDistance)
    }

    @Test
    fun testResolve_whenNoActiveNavigatedRoute_fallsBackToRecordedPath() {
        // Route is selected but not in active navigation mode
        val unnavigatedRoute = createMapRoute(isActiveNavigation = false)

        val result = TrackingElevationProfileResolver.resolve(
            activeNavigatedRoute = if (unnavigatedRoute.isActiveNavigation) unnavigatedRoute else null,
            recordedPathPoints = sampleRecordedPath,
            currentLocation = LatLng(48.0, 11.0)
        )

        assertFalse("Must fall back when no active navigation route", result.isRouteElevation)
        assertEquals("Must use recorded path points", sampleRecordedPath, result.pathPoints)
        assertTrue("Climbs must be empty", result.climbs.isEmpty())
        assertEquals(1000.0, result.markerDistance)
    }

    @Test
    fun testResolve_whenCurrentLocationIsNull_defaultsMarkerDistanceToZero() {
        val activeRoute = createMapRoute()

        val result = TrackingElevationProfileResolver.resolve(
            activeNavigatedRoute = activeRoute,
            recordedPathPoints = sampleRecordedPath,
            currentLocation = null
        )

        assertTrue(result.isRouteElevation)
        assertEquals(activeRoute.path, result.pathPoints)
        assertEquals(0.0, result.markerDistance ?: -1.0, 0.001)
    }

    @Test
    fun testResolve_whenRecordedPointsEmptyAndNoActiveRoute_returnsEmptyAndNullDistance() {
        val result = TrackingElevationProfileResolver.resolve(
            activeNavigatedRoute = null,
            recordedPathPoints = emptyList(),
            currentLocation = LatLng(48.0, 11.0)
        )

        assertFalse(result.isRouteElevation)
        assertTrue(result.pathPoints.isEmpty())
        assertTrue(result.climbs.isEmpty())
        assertNull(result.markerDistance)
    }

    @Test
    fun testResolve_whenRecordedPathHasDoubleOverlappingRuns_sanitizesToSingleMonotonicCurve() {
        // ATT-9816 regression: double-concatenated recorded path [0..9650m, 0..9650m] must resolve
        // to strictly one clean monotonic elevation curve.
        val staleRun = listOf(
            PathPoint(distance = 0.0, altitude = 456.0, latLng = LatLng(48.68, 9.00)),
            PathPoint(distance = 4800.0, altitude = 477.0, latLng = LatLng(48.69, 9.01)),
            PathPoint(distance = 9650.0, altitude = 498.0, latLng = LatLng(48.70, 9.02))
        )
        val activeRun = listOf(
            PathPoint(distance = 0.0, altitude = 535.0, latLng = LatLng(48.68, 9.00)),
            PathPoint(distance = 7000.0, altitude = 563.0, latLng = LatLng(48.695, 9.015)),
            PathPoint(distance = 9650.0, altitude = 498.0, latLng = LatLng(48.70, 9.02))
        )

        val result = TrackingElevationProfileResolver.resolve(
            activeNavigatedRoute = null,
            recordedPathPoints = staleRun + activeRun,
            currentLocation = LatLng(48.70, 9.02)
        )

        assertFalse(result.isRouteElevation)
        assertEquals(3, result.pathPoints.size)
        assertEquals(535.0, result.pathPoints.first().altitude!!, 0.001)
        assertEquals(563.0, result.pathPoints[1].altitude!!, 0.001)
        assertEquals(9650.0, result.markerDistance ?: -1.0, 0.001)
        for (i in 1 until result.pathPoints.size) {
            assertTrue(result.pathPoints[i].distance > result.pathPoints[i - 1].distance)
        }
    }

    @Test
    @Tst("TST-TRK-101.3")
    fun testResolve_whenActiveRouteHasAllNullOrNonFiniteAltitudes_fallsBackToRecordedPath_tstTrk101_3() {
        val cases = listOf(
            "all-null" to listOf(
                PathPoint(distance = 0.0, altitude = null, latLng = LatLng(48.0, 11.0)),
                PathPoint(distance = 1000.0, altitude = null, latLng = LatLng(48.01, 11.0))
            ),
            "mixed-null-and-zero" to listOf(
                PathPoint(distance = 0.0, altitude = null, latLng = LatLng(48.0, 11.0)),
                PathPoint(distance = 1000.0, altitude = 0.0, latLng = LatLng(48.01, 11.0))
            ),
            "nan" to listOf(
                PathPoint(distance = 0.0, altitude = Double.NaN, latLng = LatLng(48.0, 11.0)),
                PathPoint(distance = 1000.0, altitude = Double.NaN, latLng = LatLng(48.01, 11.0))
            ),
            "infinity" to listOf(
                PathPoint(distance = 0.0, altitude = Double.POSITIVE_INFINITY, latLng = LatLng(48.0, 11.0)),
                PathPoint(distance = 1000.0, altitude = Double.NEGATIVE_INFINITY, latLng = LatLng(48.01, 11.0))
            )
        )

        for ((label, path) in cases) {
            val activeRoute = createMapRoute(path = path)
            val result = TrackingElevationProfileResolver.resolve(
                activeNavigatedRoute = activeRoute,
                recordedPathPoints = sampleRecordedPath,
                currentLocation = LatLng(48.005, 11.0)
            )
            assertFalse("$label route must fall back to recorded path", result.isRouteElevation)
            assertEquals("$label route must return recorded path", sampleRecordedPath, result.pathPoints)
            assertTrue("$label route fallback must clear route climbs", result.climbs.isEmpty())
            assertEquals(1000.0, result.markerDistance)
        }
    }

    @Test
    @Tst("TST-TRK-101.3")
    fun testResolve_whenActiveRouteHasValidNegativeAltitude_usesRouteElevation_tstTrk101_3() {
        val belowSeaLevelPath = listOf(
            PathPoint(distance = 0.0, altitude = -20.0, latLng = LatLng(48.0, 11.0)),
            PathPoint(distance = 1000.0, altitude = -10.0, latLng = LatLng(48.01, 11.0))
        )
        val result = TrackingElevationProfileResolver.resolve(
            activeNavigatedRoute = createMapRoute(path = belowSeaLevelPath),
            recordedPathPoints = sampleRecordedPath,
            currentLocation = LatLng(48.005, 11.0)
        )
        assertTrue("Valid finite negative altitudes must still qualify route elevation", result.isRouteElevation)
        assertEquals(belowSeaLevelPath, result.pathPoints)
    }

    @Test
    @Tst("TST-TRK-101.3")
    fun testSlicePath_whenEndpointIsNaNOrInfinity_preSanitizesToFiniteFallback_tstTrk101_3() {
        val mixedPath = listOf(
            PathPoint(distance = 0.0, altitude = Double.NaN, latLng = LatLng(48.0, 11.0), timeSec = 0L),
            PathPoint(distance = 500.0, altitude = 150.0, latLng = LatLng(48.05, 11.05), timeSec = 50L),
            PathPoint(distance = 1000.0, altitude = Double.POSITIVE_INFINITY, latLng = LatLng(48.1, 11.1), timeSec = 100L)
        )
        val sliced = TrackingElevationProfileResolver.slicePath(mixedPath, 250.0, 750.0)
        assertEquals(3, sliced.size)
        assertEquals(150.0, sliced.first().altitude!!, 1e-6)
        assertEquals(150.0, sliced.last().altitude!!, 1e-6)
        assertTrue(sliced.all { it.altitude == null || it.altitude!!.isFinite() })
    }
}
